package io.github.tebben.kist.core.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import io.github.tebben.kist.core.engine.EmbeddingEngine
import io.github.tebben.kist.core.engine.InboxDefaultSpaceClassifier
import io.github.tebben.kist.core.engine.LlmEnrichmentInput
import io.github.tebben.kist.core.engine.MemoryLlmEnricher
import io.github.tebben.kist.core.engine.MemoryLlmEnrichment
import io.github.tebben.kist.core.engine.MemorySearchSource
import io.github.tebben.kist.core.engine.OcrEngine
import io.github.tebben.kist.core.engine.ReceiptFactExtractor
import io.github.tebben.kist.core.engine.SpaceClassifier
import io.github.tebben.kist.core.engine.SpaceTagging
import io.github.tebben.kist.core.engine.StubOcrEngine
import io.github.tebben.kist.core.model.DateMath
import io.github.tebben.kist.core.model.DefaultSpaces
import io.github.tebben.kist.core.model.DerivedEnrichment
import io.github.tebben.kist.core.model.EnrichmentStatus
import io.github.tebben.kist.core.model.EuropeanFormat
import io.github.tebben.kist.core.model.HybridRanker
import io.github.tebben.kist.core.model.MemoryKind
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.core.model.QueryTokenizer
import io.github.tebben.kist.core.model.RankedHit
import io.github.tebben.kist.core.model.RawMemory
import io.github.tebben.kist.core.model.Space
import io.github.tebben.kist.core.model.VaultStats
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Local SQLite + FTS4 + vector repository preserving strict separation between
 * immutable raw user memories and rebuildable derived enrichments.
 */
class KistRepository(
    private val context: Context,
    private val dbHelper: KistDatabaseHelper,
    private val mediaManager: MediaStoreManager,
    private val embeddingEngine: EmbeddingEngine,
    private val ocrEngine: OcrEngine,
    private val spaceClassifier: SpaceClassifier = InboxDefaultSpaceClassifier(),
    private val llmEnricher: MemoryLlmEnricher? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : MemorySearchSource {

    private val enrichmentMutex = Mutex()

    /** Instant capture (< 100 ms): persists raw data and initial search entry, then queues enrichment. */
    suspend fun captureQuickMemory(
        kind: MemoryKind,
        rawText: String,
        mediaUri: Uri? = null,
        spaceHintId: Long? = null,
        scheduleAsyncEnrichment: Boolean = true
    ): MemoryRecord = withContext(ioDispatcher) {
        val relPath = mediaUri?.let { mediaManager.copyUriToVault(it) }
        val exif = relPath?.let { mediaManager.resolveMediaFile(it) }
            ?.let { ExifContextReader.read(it) }

        val now = LocalDateTime.now()
        val capturedDate = exif?.capturedDate ?: now.toLocalDate().toString()
        val capturedTime = exif?.capturedTime ?: now.format(DateTimeFormatter.ofPattern("HH:mm"))
        val capturedAtIso = "${capturedDate}T${capturedTime}:00"
        val cleanText = rawText.trim().ifEmpty {
            when (kind) {
                MemoryKind.RECEIPT -> "Captured receipt"
                MemoryKind.PHOTO -> "Captured photo"
                MemoryKind.FACT -> "Saved note"
            }
        }

        val spaces = listSpaces()
        val inboxId = resolveInboxId(spaces)
        val assignedSpaceId = spaceHintId ?: inboxId
        val assignedSpace = spaces.firstOrNull { it.id == assignedSpaceId }
        val userLocked = spaceHintId != null
        val nowIso = now.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)

        val db = dbHelper.writableDatabase
        db.beginTransaction()
        val memoryId = try {
            val rawValues = ContentValues().apply {
                put("kind", kind.name)
                put("raw_text", cleanText)
                put("media_rel_path", relPath)
                put("captured_at_iso", capturedAtIso)
                put("captured_date", capturedDate)
                put("captured_time", capturedTime)
                put("exif_location", exif?.locationLabel)
            }
            val insertedId = db.insertOrThrow("raw_memories", null, rawValues)

            val initialTags = SpaceTagging.structuralTags(kind, assignedSpace)
            val derivedValues = ContentValues().apply {
                put("memory_id", insertedId)
                put("space_id", assignedSpaceId)
                put("space_user_locked", if (userLocked) 1 else 0)
                put("ocr_text", null as String?)
                put("summary", null as String?)
                put("structured_facts", null as String?)
                put("tags_json", JSONArray(initialTags).toString())
                put("pipeline_version", KistDatabaseHelper.PIPELINE_VERSION)
                put("model_id", embeddingEngine.modelId)
                put("status", EnrichmentStatus.PENDING.name)
                put("updated_at_iso", nowIso)
            }
            db.insertOrThrow("derived_enrichments", null, derivedValues)

            upsertFtsRow(
                db = db,
                memoryId = insertedId,
                rawText = cleanText,
                ocrText = "",
                summary = "",
                structuredFacts = "",
                tags = initialTags.joinToString(" "),
                exifLocation = exif?.locationLabel.orEmpty()
            )

            db.setTransactionSuccessful()
            insertedId
        } finally {
            db.endTransaction()
        }

        if (scheduleAsyncEnrichment) {
            EnrichmentWorker.enqueue(context)
        }

        getRecordsByIds(listOf(memoryId)).first()
    }

    /** Fast pass: OCR + embeddings + FTS for one memory without touching `raw_memories`. */
    suspend fun enrichMemory(memoryId: Long): Boolean = withContext(ioDispatcher) {
        enrichmentMutex.withLock {
            enrichMemoryLocked(memoryId, runOcr = true, runLlm = false)
        }
    }

    /**
     * Slow pass: local LLM/VLM caption, summary, tags, and Space routing for one already-indexed memory.
     * Returns `false` when no real model is installed/loaded or the model produced nothing usable.
     */
    suspend fun enrichMemoryWithLlm(memoryId: Long): Boolean = withContext(ioDispatcher) {
        if (llmEnricher?.isAvailable != true) return@withContext false
        enrichmentMutex.withLock {
            enrichMemoryLocked(memoryId, runOcr = false, runLlm = true)
        }
    }

    /**
     * Rebuilds derived rows for [memoryId]. Batch callers run an OCR pass over every item before an LLM
     * pass ([runOcr] / [runLlm]) so heavy-tier OCR and multi-gigabyte VLM weights are swapped once per
     * batch instead of once per receipt. A pass with [runOcr] = false reuses the stored `ocr_text`.
     */
    private suspend fun enrichMemoryLocked(memoryId: Long, runOcr: Boolean, runLlm: Boolean): Boolean {
        val current = getRecordsByIds(listOf(memoryId)).firstOrNull() ?: return false
        val llmOnly = runLlm && !runOcr
        // Capture UI and EnrichmentWorker may race; never spend multi-second VLM time twice.
        if (llmOnly && current.derived.status == EnrichmentStatus.LLM_INDEXED) return false
        val raw = current.raw
        val mediaFile = mediaManager.resolveMediaFile(raw.mediaRelPath)

        val freshOcr = if (runOcr && raw.kind == MemoryKind.RECEIPT && mediaFile != null) {
            ocrEngine.recognizeText(mediaFile.absolutePath).takeIf { it.isNotBlank() }
        } else {
            null
        }
        val ocrText = freshOcr ?: current.derived.ocrText
        val ocrModelId = when {
            freshOcr != null && ocrEngine.modelId != StubOcrEngine.DEFAULT_MODEL_ID -> ocrEngine.modelId
            !runOcr -> previousOcrModelId(current.derived.modelId)
            else -> null
        }

        val structuredFacts = if (raw.kind == MemoryKind.RECEIPT && !ocrText.isNullOrBlank()) {
            ReceiptFactExtractor.buildReceiptStructuredFacts(ocrText, raw.capturedDate)
        } else {
            buildStructuredFacts(raw.text, raw.capturedDate, ocrText)
        }

        val spaces = listSpaces()
        val inboxId = resolveInboxId(spaces)
        val isLocked = current.derived.isSpaceUserLocked
        val llm = if (runLlm) {
            llmEnricher?.enrich(
                LlmEnrichmentInput(
                    kind = raw.kind,
                    rawText = raw.text,
                    capturedDate = raw.capturedDate,
                    ocrText = ocrText,
                    structuredFacts = structuredFacts.takeIf { raw.kind == MemoryKind.RECEIPT },
                    exifLocation = raw.exifLocation,
                    imagePath = mediaFile?.absolutePath?.takeIf { raw.kind == MemoryKind.PHOTO },
                    candidateSpaces = if (isLocked) emptyList() else spaces.filter { it.id != inboxId }
                )
            )
        } else {
            null
        }
        // An LLM-only pass that produced nothing would just rewrite identical deterministic rows.
        if (llmOnly && llm == null) return false

        val combinedText = listOfNotNull(raw.text, ocrText, llm?.caption, raw.exifLocation).joinToString(" ")
        val llmSpaceId = llm?.spaceCode?.let { code -> spaces.firstOrNull { it.code == code }?.id }
        val spaceId = when {
            isLocked -> current.derived.spaceId
            llmSpaceId != null -> llmSpaceId
            else -> spaceClassifier.classifySpaceId(combinedText, raw.kind, spaces, inboxId)
        }
        val assignedSpace = spaces.firstOrNull { it.id == spaceId }
        val tags = (SpaceTagging.structuralTags(raw.kind, assignedSpace) + llm?.tags.orEmpty()).distinct()
        val deterministicSummary = if (raw.kind == MemoryKind.RECEIPT && !ocrText.isNullOrBlank()) {
            if (raw.text.equals("Captured receipt", ignoreCase = true)) {
                structuredFacts
            } else {
                "${raw.text} · $structuredFacts"
            }
        } else {
            buildSummary(raw.text, ocrText)
        }
        val summary = llm?.let { aiSummary(it) } ?: deterministicSummary
        val status = when {
            llm != null -> EnrichmentStatus.LLM_INDEXED
            !ocrText.isNullOrBlank() -> EnrichmentStatus.OCR_INDEXED
            else -> EnrichmentStatus.INDEXED
        }
        val derivedModelId = listOfNotNull(embeddingEngine.modelId, ocrModelId, llm?.modelId)
            .joinToString(MODEL_ID_SEPARATOR)

        val vectorInput = listOfNotNull(
            raw.text,
            llm?.caption,
            ocrText,
            summary,
            structuredFacts,
            tags.joinToString(" "),
            raw.exifLocation
        ).joinToString(" ")
        val vector = embeddingEngine.embedDocument(vectorInput)

        val nowIso = LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)
        val db = dbHelper.writableDatabase
        db.beginTransaction()
        try {
            val derivedValues = ContentValues().apply {
                put("memory_id", memoryId)
                put("space_id", spaceId)
                put("space_user_locked", if (current.derived.isSpaceUserLocked) 1 else 0)
                put("ocr_text", ocrText)
                put("summary", summary)
                put("structured_facts", structuredFacts)
                put("tags_json", JSONArray(tags).toString())
                put("pipeline_version", KistDatabaseHelper.PIPELINE_VERSION)
                put("model_id", derivedModelId)
                put("status", status.name)
                put("updated_at_iso", nowIso)
            }
            db.replaceOrThrow("derived_enrichments", null, derivedValues)

            val vectorValues = ContentValues().apply {
                put("memory_id", memoryId)
                put("dimensions", vector.size)
                put("model_id", embeddingEngine.modelId)
                put("vector_blob", VectorCodec.toBytes(vector))
            }
            db.replaceOrThrow("memory_vectors", null, vectorValues)

            upsertFtsRow(
                db = db,
                memoryId = memoryId,
                rawText = raw.text,
                ocrText = ocrText.orEmpty(),
                summary = summary.orEmpty(),
                structuredFacts = structuredFacts.orEmpty(),
                tags = tags.joinToString(" "),
                exifLocation = raw.exifLocation.orEmpty()
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return true
    }

    /** Creates a new user-defined [Space] with an optional semantic description for routing. */
    suspend fun createSpace(
        name: String,
        description: String,
        colorHex: Long
    ): Space = withContext(ioDispatcher) {
        val cleanName = name.trim()
        require(cleanName.isNotEmpty()) { "Space name cannot be empty" }
        val existingCodes = listSpaces().map { it.code }.toSet()
        val code = generateUniqueSpaceCode(cleanName, existingCodes)
        val cleanDesc = description.trim()
        val nowIso = LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)

        val insertedId = dbHelper.writableDatabase.insertOrThrow("spaces", null, ContentValues().apply {
            put("code", code)
            put("name", cleanName)
            put("description", cleanDesc)
            put("color_hex", colorHex)
            put("created_at_iso", nowIso)
        })

        Space(
            id = insertedId,
            code = code,
            name = cleanName,
            description = cleanDesc,
            colorHex = colorHex
        )
    }

    /** Manually assigns [memoryId] to [spaceId] and locks it against automatic re-routing if [lockByUser]. */
    suspend fun assignMemorySpace(
        memoryId: Long,
        spaceId: Long,
        lockByUser: Boolean = true
    ): MemoryRecord? = withContext(ioDispatcher) {
        val current = getRecordsByIds(listOf(memoryId)).firstOrNull() ?: return@withContext null
        val targetSpace = listSpaces().firstOrNull { it.id == spaceId } ?: return@withContext null
        val tags = SpaceTagging.retag(current.derived.tags, current.raw.kind, current.space, targetSpace)
        val nowIso = LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)

        val db = dbHelper.writableDatabase
        db.beginTransaction()
        try {
            db.update(
                "derived_enrichments",
                ContentValues().apply {
                    put("space_id", spaceId)
                    put("space_user_locked", if (lockByUser) 1 else 0)
                    put("tags_json", JSONArray(tags).toString())
                    put("updated_at_iso", nowIso)
                },
                "memory_id = ?",
                arrayOf(memoryId.toString())
            )
            upsertFtsRow(
                db = db,
                memoryId = memoryId,
                rawText = current.raw.text,
                ocrText = current.derived.ocrText.orEmpty(),
                summary = current.derived.summary.orEmpty(),
                structuredFacts = current.derived.structuredFacts.orEmpty(),
                tags = tags.joinToString(" "),
                exifLocation = current.raw.exifLocation.orEmpty()
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        getRecordsByIds(listOf(memoryId)).firstOrNull()
    }

    /**
     * Stores a user edit of [memoryId]'s text in `memory_user_edits` (never touching `raw_memories`) and
     * rebuilds its derived rows from the new text. Text equal to the original capture, or blank text,
     * removes the edit and reverts to the original. Callers may follow up with [enrichMemoryWithLlm].
     */
    suspend fun editMemoryText(memoryId: Long, newText: String): MemoryRecord? = withContext(ioDispatcher) {
        enrichmentMutex.withLock {
            val current = getRecordsByIds(listOf(memoryId)).firstOrNull() ?: return@withLock null
            val clean = newText.trim()
            val db = dbHelper.writableDatabase
            val idArg = arrayOf(memoryId.toString())
            if (clean.isEmpty() || clean == current.raw.rawText) {
                db.delete("memory_user_edits", "memory_id = ?", idArg)
            } else {
                db.replaceOrThrow("memory_user_edits", null, ContentValues().apply {
                    put("memory_id", memoryId)
                    put("edited_text", clean)
                    put("edited_at_iso", LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME))
                })
            }
            // OCR depends only on the image, so reuse stored OCR unless the first pass never ran.
            val ocrNeverRan = current.derived.status == EnrichmentStatus.PENDING
            enrichMemoryLocked(memoryId, runOcr = ocrNeverRan, runLlm = false)
            getRecordsByIds(listOf(memoryId)).firstOrNull()
        }
    }

    /**
     * Permanently deletes [memoryId] at the user's request: the raw row (cascading to user edits, derived
     * enrichments and vectors), its FTS row, and its vault media copy.
     */
    suspend fun deleteMemory(memoryId: Long): Boolean = withContext(ioDispatcher) {
        enrichmentMutex.withLock {
            val current = getRecordsByIds(listOf(memoryId)).firstOrNull() ?: return@withLock false
            val db = dbHelper.writableDatabase
            val idArg = arrayOf(memoryId.toString())
            db.beginTransaction()
            try {
                db.delete("memory_fts", "memory_id = ?", idArg)
                db.delete("raw_memories", "id = ?", idArg)
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
            mediaManager.deleteMediaFile(current.raw.mediaRelPath)
            true
        }
    }

    /** Renames / re-describes / re-colors [spaceId]. The Space `code` (and so its `#tag`) stays stable. */
    suspend fun updateSpace(
        spaceId: Long,
        name: String,
        description: String,
        colorHex: Long
    ): Space? = withContext(ioDispatcher) {
        val cleanName = name.trim()
        require(cleanName.isNotEmpty()) { "Space name cannot be empty" }
        val cleanDesc = description.trim()
        val updated = dbHelper.writableDatabase.update(
            "spaces",
            ContentValues().apply {
                put("name", cleanName)
                put("description", cleanDesc)
                put("color_hex", colorHex)
            },
            "id = ?",
            arrayOf(spaceId.toString())
        )
        if (updated == 0) null else listSpaces().firstOrNull { it.id == spaceId }
    }

    /**
     * Deletes a user Space after moving its memories back to Inbox. Moved memories are unlocked so later
     * enrichment may route them again; their non-Space tags are kept. The Inbox itself cannot be deleted.
     * Returns the number of memories moved, or `null` when the Space is missing or is the Inbox.
     */
    suspend fun deleteSpace(spaceId: Long): Int? = withContext(ioDispatcher) {
        enrichmentMutex.withLock {
            val spaces = listSpaces()
            val target = spaces.firstOrNull { it.id == spaceId } ?: return@withLock null
            val inboxId = resolveInboxId(spaces)
            if (target.id == inboxId || target.code == SpaceTagging.INBOX_CODE) return@withLock null
            val inbox = spaces.firstOrNull { it.id == inboxId }
            val affected = queryOrderedRecords(spaceId)
            val nowIso = LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)

            val db = dbHelper.writableDatabase
            db.beginTransaction()
            try {
                affected.forEach { record ->
                    val tags = SpaceTagging.retag(record.derived.tags, record.raw.kind, target, inbox)
                    db.update(
                        "derived_enrichments",
                        ContentValues().apply {
                            put("space_id", inboxId)
                            put("space_user_locked", 0)
                            put("tags_json", JSONArray(tags).toString())
                            put("updated_at_iso", nowIso)
                        },
                        "memory_id = ?",
                        arrayOf(record.raw.id.toString())
                    )
                    upsertFtsRow(
                        db = db,
                        memoryId = record.raw.id,
                        rawText = record.raw.text,
                        ocrText = record.derived.ocrText.orEmpty(),
                        summary = record.derived.summary.orEmpty(),
                        structuredFacts = record.derived.structuredFacts.orEmpty(),
                        tags = tags.joinToString(" "),
                        exifLocation = record.raw.exifLocation.orEmpty()
                    )
                }
                // chat_space_scopes rows cascade with the Space.
                db.delete("spaces", "id = ?", arrayOf(spaceId.toString()))
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
            affected.size
        }
    }

    /** Rebuilds all derived metadata, vector BLOBs, and FTS4 rows from immutable raw records. */
    suspend fun reindexAll(): Int = withContext(ioDispatcher) {
        val ids = mutableListOf<Long>()
        val db = dbHelper.readableDatabase
        db.rawQuery("SELECT id FROM raw_memories ORDER BY id ASC", null).use { c ->
            while (c.moveToNext()) ids += c.getLong(0)
        }
        enrichInPasses(ids)
    }

    /**
     * Fast pass (OCR + embeddings + FTS) over every `PENDING` memory. When [runLlm] is true the heavy LLM
     * pass follows for the same items. Returns the ids that were fast-indexed.
     */
    suspend fun enrichPendingMemories(runLlm: Boolean = true): List<Long> = withContext(ioDispatcher) {
        val pendingIds = mutableListOf<Long>()
        val db = dbHelper.readableDatabase
        db.rawQuery(
            "SELECT memory_id FROM derived_enrichments WHERE status = ?",
            arrayOf(EnrichmentStatus.PENDING.name)
        ).use { c ->
            while (c.moveToNext()) pendingIds += c.getLong(0)
        }
        val indexedIds = pendingIds.filter { id ->
            enrichmentMutex.withLock {
                val stillPending = db.rawQuery(
                    "SELECT status FROM derived_enrichments WHERE memory_id = ?",
                    arrayOf(id.toString())
                ).use { c ->
                    c.moveToFirst() && c.getString(0) == EnrichmentStatus.PENDING.name
                }
                stillPending && enrichMemoryLocked(id, runOcr = true, runLlm = false)
            }
        }
        if (runLlm) runLlmPass(indexedIds)
        indexedIds
    }

    /** Heavy LLM pass over [ids] (already fast-indexed). Returns how many were AI-enriched. */
    suspend fun enrichWithLlm(ids: List<Long>): Int = withContext(ioDispatcher) { runLlmPass(ids) }

    /**
     * Heavy LLM pass over the whole backlog: every fast-indexed memory not yet `LLM_INDEXED`. Used by the
     * charging/idle background job and the manual **Enrich pending** trigger. Returns how many were enriched.
     */
    suspend fun enrichPendingLlmMemories(): Int = withContext(ioDispatcher) {
        if (llmEnricher?.isAvailable != true) return@withContext 0
        val attempted = mutableSetOf<Long>()
        var enriched = 0
        // Re-query so memories captured while this pass runs are swept too; each id is tried once.
        while (true) {
            val ids = queryLlmBacklogIds().filterNot { it in attempted }
            if (ids.isEmpty()) break
            attempted += ids
            enriched += runLlmPass(ids)
        }
        enriched
    }

    private fun queryLlmBacklogIds(): List<Long> {
        val ids = mutableListOf<Long>()
        dbHelper.readableDatabase.rawQuery(
            "SELECT memory_id FROM derived_enrichments WHERE status IN (?, ?) ORDER BY memory_id DESC",
            arrayOf(EnrichmentStatus.INDEXED.name, EnrichmentStatus.OCR_INDEXED.name)
        ).use { c ->
            while (c.moveToNext()) ids += c.getLong(0)
        }
        return ids
    }

    /** Pass 1 (OCR + embeddings) over all [ids], then pass 2 (local LLM/VLM) so heavy weights swap once. */
    private suspend fun enrichInPasses(ids: List<Long>): Int {
        val indexedIds = ids.filter { id ->
            enrichmentMutex.withLock { enrichMemoryLocked(id, runOcr = true, runLlm = false) }
        }
        runLlmPass(indexedIds)
        return indexedIds.size
    }

    private suspend fun runLlmPass(ids: List<Long>): Int {
        if (llmEnricher?.isAvailable != true) return 0
        var enriched = 0
        for (id in ids) {
            currentCoroutineContext().ensureActive()
            if (enrichmentMutex.withLock { enrichMemoryLocked(id, runOcr = false, runLlm = true) }) enriched++
        }
        return enriched
    }

    suspend fun listSpaces(): List<Space> = withContext(ioDispatcher) {
        val spaces = mutableListOf<Space>()
        dbHelper.readableDatabase.rawQuery(
            "SELECT id, code, name, description, color_hex FROM spaces ORDER BY id ASC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                spaces += Space(
                    id = c.getLong(0),
                    code = c.getString(1),
                    name = c.getString(2),
                    description = c.getString(3),
                    colorHex = c.getLong(4)
                )
            }
        }
        spaces
    }

    suspend fun listMemories(query: String = "", spaceId: Long? = null): List<MemoryRecord> =
        withContext(ioDispatcher) {
            val trimmed = query.trim()
            if (trimmed.isEmpty()) {
                return@withContext queryOrderedRecords(spaceId)
            }

            val queryVec = embeddingEngine.embedQuery(trimmed)
            val ftsIds = searchFtsIds(trimmed, spaceId, limit = 30)
            val vecHits = scoreAllVectors(queryVec, spaceId, limit = 30)
            val rankedIds = HybridRanker.fuseReciprocalRank(ftsIds, vecHits).map { it.memoryId }
            if (rankedIds.isEmpty()) return@withContext emptyList()

            val byId = getRecordsByIds(rankedIds).associateBy { it.raw.id }
            rankedIds.mapNotNull { byId[it] }
        }

    suspend fun getVaultStats(): VaultStats = withContext(ioDispatcher) {
        val db = dbHelper.readableDatabase
        val count = db.rawQuery("SELECT COUNT(*) FROM raw_memories", null)
            .use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
        val activeModelId = embeddingEngine.modelId
        val staleCount = db.rawQuery(
            """
            SELECT COUNT(*) FROM raw_memories r
            LEFT JOIN memory_vectors v ON v.memory_id = r.id
            WHERE v.memory_id IS NULL OR v.model_id != ?
            """.trimIndent(),
            arrayOf(activeModelId)
        ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
        val pendingReceiptOcrCount = db.rawQuery(
            """
            SELECT COUNT(*) FROM raw_memories r
            JOIN derived_enrichments d ON d.memory_id = r.id
            WHERE r.kind = 'RECEIPT' AND r.media_rel_path IS NOT NULL
              AND (d.ocr_text IS NULL OR d.ocr_text = '')
            """.trimIndent(),
            null
        ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
        val pendingLlmCount = db.rawQuery(
            "SELECT COUNT(*) FROM derived_enrichments WHERE status != ?",
            arrayOf(EnrichmentStatus.LLM_INDEXED.name)
        ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
        VaultStats(
            memoryCount = count,
            totalSizeBytes = mediaManager.totalVaultBytes(),
            pipelineVersion = KistDatabaseHelper.PIPELINE_VERSION,
            vectorDimensions = embeddingEngine.dimensions,
            activeEmbeddingModelId = activeModelId,
            staleVectorCount = staleCount,
            pendingReceiptOcrCount = pendingReceiptOcrCount,
            pendingLlmEnrichmentCount = pendingLlmCount
        )
    }

    override suspend fun searchFtsIds(query: String, spaceId: Long?, limit: Int): List<Long> =
        withContext(ioDispatcher) {
            val tokens = QueryTokenizer.contentTerms(query, minLength = 2)
                .distinct()
                .take(8)
            if (tokens.isEmpty()) return@withContext emptyList()

            val ftsExpr = tokens.joinToString(" OR ") { "$it*" }
            val sql = buildString {
                append("SELECT f.memory_id FROM memory_fts f ")
                append("JOIN derived_enrichments d ON d.memory_id = f.memory_id ")
                append("WHERE memory_fts MATCH ? ")
                if (spaceId != null) append("AND d.space_id = ? ")
                append("LIMIT ?")
            }
            val args = if (spaceId != null) {
                arrayOf(ftsExpr, spaceId.toString(), limit.toString())
            } else {
                arrayOf(ftsExpr, limit.toString())
            }

            val ids = mutableListOf<Long>()
            runCatching {
                dbHelper.readableDatabase.rawQuery(sql, args).use { c ->
                    while (c.moveToNext()) ids += c.getLong(0)
                }
            }
            ids
        }

    override suspend fun scoreAllVectors(
        queryVector: FloatArray,
        spaceId: Long?,
        limit: Int
    ): List<RankedHit> = withContext(ioDispatcher) {
        val activeModelId = embeddingEngine.modelId
        val sql = buildString {
            append("SELECT v.memory_id, v.vector_blob FROM memory_vectors v ")
            append("JOIN derived_enrichments d ON d.memory_id = v.memory_id ")
            append("WHERE v.model_id = ? ")
            if (spaceId != null) append("AND d.space_id = ?")
        }
        val args = if (spaceId != null) {
            arrayOf(activeModelId, spaceId.toString())
        } else {
            arrayOf(activeModelId)
        }
        val hits = mutableListOf<RankedHit>()
        dbHelper.readableDatabase.rawQuery(sql, args).use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0)
                val vec = VectorCodec.fromBytes(c.getBlob(1))
                val sim = HybridRanker.cosineSimilarity(queryVector, vec)
                if (sim > 0.05f) {
                    hits += RankedHit(memoryId = id, score = sim.toDouble())
                }
            }
        }
        hits.sortedByDescending { it.score }.take(limit)
    }

    override suspend fun getRecordsByIds(ids: List<Long>): List<MemoryRecord> =
        withContext(ioDispatcher) {
            if (ids.isEmpty()) return@withContext emptyList()
            val placeholders = ids.joinToString(",") { "?" }
            val sql = "$BASE_RECORD_SELECT WHERE r.id IN ($placeholders)"
            val args = ids.map { it.toString() }.toTypedArray()
            val records = mutableListOf<MemoryRecord>()
            dbHelper.readableDatabase.rawQuery(sql, args).use { c ->
                while (c.moveToNext()) records += readRecord(c)
            }
            records
        }

    private fun resolveInboxId(spaces: List<Space>): Long =
        spaces.firstOrNull { it.code == SpaceTagging.INBOX_CODE }?.id ?: DefaultSpaces.Inbox.id

    private fun generateUniqueSpaceCode(name: String, existingCodes: Set<String>): String {
        val base = name.uppercase()
            .replace(Regex("""[^A-Z0-9]+"""), "")
            .take(10)
            .ifEmpty { "SPACE" }
        if (base !in existingCodes) return base

        var index = 2
        while ("$base$index" in existingCodes) index++
        return "$base$index"
    }

    private fun queryOrderedRecords(spaceId: Long?): List<MemoryRecord> {
        val sql = buildString {
            append(BASE_RECORD_SELECT)
            if (spaceId != null) append(" WHERE d.space_id = ? ")
            append(" ORDER BY r.captured_date DESC, r.captured_time DESC, r.id DESC")
        }
        val args = if (spaceId != null) arrayOf(spaceId.toString()) else null
        val list = mutableListOf<MemoryRecord>()
        dbHelper.readableDatabase.rawQuery(sql, args).use { c ->
            while (c.moveToNext()) list += readRecord(c)
        }
        return list
    }

    private fun readRecord(c: Cursor): MemoryRecord {
        val id = c.getLong(0)
        val kind = runCatching { MemoryKind.valueOf(c.getString(1)) }.getOrDefault(MemoryKind.FACT)
        val raw = RawMemory(
            id = id,
            code = EuropeanFormat.formatMemoryCode(id),
            kind = kind,
            rawText = c.getString(2),
            mediaRelPath = c.getString(3),
            capturedAtIso = c.getString(4),
            capturedDate = c.getString(5),
            capturedTime = c.getString(6),
            exifLocation = c.getString(7),
            editedText = c.getString(22),
            editedAtIso = c.getString(23)
        )
        val tags = parseTagsJson(c.getString(13))
        val derived = DerivedEnrichment(
            memoryId = id,
            spaceId = c.getLong(8),
            isSpaceUserLocked = c.getInt(9) != 0,
            ocrText = c.getString(10),
            summary = c.getString(11),
            structuredFacts = c.getString(12),
            tags = tags,
            pipelineVersion = c.getInt(14),
            modelId = c.getString(15),
            status = runCatching { EnrichmentStatus.valueOf(c.getString(16)) }
                .getOrDefault(EnrichmentStatus.PENDING)
        )
        val space = Space(
            id = c.getLong(17),
            code = c.getString(18),
            name = c.getString(19),
            description = c.getString(20),
            colorHex = c.getLong(21)
        )
        return MemoryRecord(raw = raw, derived = derived, space = space)
    }

    private fun parseTagsJson(json: String?): List<String> {
        if (json.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(json)
            List(arr.length()) { idx -> arr.getString(idx) }
        }.getOrDefault(emptyList())
    }

    private fun upsertFtsRow(
        db: SQLiteDatabase,
        memoryId: Long,
        rawText: String,
        ocrText: String,
        summary: String,
        structuredFacts: String,
        tags: String,
        exifLocation: String
    ) {
        db.delete("memory_fts", "memory_id = ?", arrayOf(memoryId.toString()))
        db.insertOrThrow("memory_fts", null, ContentValues().apply {
            put("memory_id", memoryId)
            put("raw_text", rawText)
            put("ocr_text", ocrText)
            put("summary", summary)
            put("structured_facts", structuredFacts)
            put("tags", tags)
            put("exif_location", exifLocation)
        })
    }

    private fun buildStructuredFacts(rawText: String, capturedDate: String, ocrText: String?): String {
        val dates = DateMath.extractIsoDates("$rawText ${ocrText.orEmpty()}")
        val dateAnchor = dates.firstOrNull()?.toString() ?: capturedDate
        return if (!ocrText.isNullOrBlank()) {
            ocrText.take(64)
        } else {
            "${rawText.take(44)} · $dateAnchor"
        }
    }

    /** Photo captions lead; the LLM summary follows when it adds information beyond the caption. */
    private fun aiSummary(llm: MemoryLlmEnrichment): String? =
        listOfNotNull(llm.caption, llm.summary)
            .distinctBy { it.lowercase() }
            .joinToString(" · ")
            .ifBlank { null }

    /** Keeps the OCR model ID from an earlier pass when a later LLM-only pass rewrites `model_id`. */
    private fun previousOcrModelId(modelId: String): String? =
        modelId.split(MODEL_ID_SEPARATOR).getOrNull(1)?.takeIf { it.startsWith(OCR_MODEL_PREFIX) }

    private fun buildSummary(rawText: String, ocrText: String?): String =
        if (!ocrText.isNullOrBlank()) {
            "$rawText · OCR: ${ocrText.take(80)}"
        } else {
            rawText
        }

    companion object {
        private const val MODEL_ID_SEPARATOR = " + "
        private const val OCR_MODEL_PREFIX = "paddleocr"
        private val BASE_RECORD_SELECT = """
            SELECT
                r.id, r.kind, r.raw_text, r.media_rel_path,
                r.captured_at_iso, r.captured_date, r.captured_time, r.exif_location,
                d.space_id, d.space_user_locked, d.ocr_text, d.summary, d.structured_facts,
                d.tags_json, d.pipeline_version, d.model_id, d.status,
                s.id, s.code, s.name, s.description, s.color_hex,
                e.edited_text, e.edited_at_iso
            FROM raw_memories r
            JOIN derived_enrichments d ON d.memory_id = r.id
            JOIN spaces s ON s.id = d.space_id
            LEFT JOIN memory_user_edits e ON e.memory_id = r.id
        """.trimIndent()
    }
}
