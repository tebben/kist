package io.github.tebben.kist.core.data

import io.github.tebben.kist.core.model.KistClock
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import io.github.tebben.kist.core.engine.AiSummaryText
import io.github.tebben.kist.core.engine.EmbeddingDocument
import io.github.tebben.kist.core.model.MemoryMarkdown
import io.github.tebben.kist.core.engine.EmbeddingEngine
import io.github.tebben.kist.core.engine.DateSuggester
import io.github.tebben.kist.core.engine.EventDateExtractor
import io.github.tebben.kist.core.engine.PdfDates
import io.github.tebben.kist.core.engine.MediaTypeDetector
import io.github.tebben.kist.core.engine.InboxDefaultSpaceClassifier
import io.github.tebben.kist.core.engine.LlmEnrichmentInput
import io.github.tebben.kist.core.engine.LlmEnrichmentOutcome
import io.github.tebben.kist.core.engine.MemoryLlmEnricher
import io.github.tebben.kist.core.engine.MemoryLlmEnrichment
import io.github.tebben.kist.core.engine.MemorySearchSource
import io.github.tebben.kist.core.engine.ModelCatalog
import io.github.tebben.kist.core.engine.OfflinePlaceIndex
import io.github.tebben.kist.core.engine.OcrEngine
import io.github.tebben.kist.core.engine.ReceiptFactExtractor
import io.github.tebben.kist.core.engine.ReceiptIdentity
import io.github.tebben.kist.core.engine.Sha256Verifier
import io.github.tebben.kist.core.engine.SpaceClassifier
import io.github.tebben.kist.core.engine.SpaceTagging
import io.github.tebben.kist.core.model.CapturePlaceholders
import io.github.tebben.kist.core.model.DateSuggestion
import io.github.tebben.kist.core.model.DefaultSpaces
import io.github.tebben.kist.core.model.DerivedEnrichment
import io.github.tebben.kist.core.model.DuplicateMatch
import io.github.tebben.kist.core.model.EnrichmentFailure
import io.github.tebben.kist.core.model.EnrichmentStage
import io.github.tebben.kist.core.model.EnrichmentStatus
import io.github.tebben.kist.core.model.EuropeanFormat
import io.github.tebben.kist.core.model.EventDate
import io.github.tebben.kist.core.model.UserEvent
import io.github.tebben.kist.core.model.FtsRanker
import io.github.tebben.kist.core.model.GeoMath
import io.github.tebben.kist.core.model.KnownPlace
import io.github.tebben.kist.core.model.LocationSource
import io.github.tebben.kist.core.model.MemoryLocation
import io.github.tebben.kist.core.model.MemoryPlace
import io.github.tebben.kist.core.model.PlaceLabels
import io.github.tebben.kist.core.model.PlaceStats
import io.github.tebben.kist.core.model.PlaceSuggester
import io.github.tebben.kist.core.model.PlaceSuggestion
import io.github.tebben.kist.core.model.FlatInt8VectorSet
import io.github.tebben.kist.core.model.MediaType
import io.github.tebben.kist.core.model.MemoryKind
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.core.model.QueryTokenizer
import io.github.tebben.kist.core.model.RankedHit
import io.github.tebben.kist.core.model.RawMemory
import io.github.tebben.kist.core.model.SearchMode
import io.github.tebben.kist.core.model.SearchRank
import io.github.tebben.kist.core.model.SearchRanking
import io.github.tebben.kist.core.model.Space
import io.github.tebben.kist.core.model.VaultFilter
import io.github.tebben.kist.core.model.VaultSearchResult
import io.github.tebben.kist.core.model.VaultStats
import io.github.tebben.kist.core.model.VectorCoverage
import io.github.tebben.kist.core.model.VectorKind
import io.github.tebben.kist.core.model.PhotoHitFilter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File
import java.io.RandomAccessFile
import java.time.LocalDate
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
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    /** Bundled offline town lookup (ADR 0013); `null` leaves memories with coordinates only. */
    private val offlinePlaces: (() -> OfflinePlaceIndex?)? = null
) : MemorySearchSource {

    private val enrichmentMutex = Mutex()

    private val _changes = MutableStateFlow(0L)

    /**
     * Bumped after every committed write (capture, enrichment, edit, delete, Space change), from any caller in
     * the app process: UI, Share Sheet or the WorkManager workers. Screens collect it instead of polling.
     */
    val changes: StateFlow<Long> = _changes.asStateFlow()

    private fun notifyChanged() {
        _changes.update { it + 1 }
    }

    /**
     * Recent query embeddings by "model|query". Every committed write refreshes an open Vault search (and its map),
     * which re-embedded the same words through EmbeddingGemma 2 on the CPU each time while photos were processing.
     */
    private val queryVectorCache = object : LinkedHashMap<String, FloatArray>(QUERY_VECTOR_CACHE_SIZE, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, FloatArray>?): Boolean =
            size > QUERY_VECTOR_CACHE_SIZE
    }

    /** Media folder size, walked again only after a write ([changes] moved on); every refresh used to `stat()` it. */
    @Volatile
    private var mediaBytesCache: Pair<Long, Long>? = null
    private val placeStore = PlaceStore(dbHelper)
    private val mediaTextReader = MediaTextReader(ocrEngine, context.cacheDir)

    /**
     * Instant capture (< 100 ms): persists raw data and initial search entry, then queues enrichment.
     *
     * With a [mediaUri] the kind is decided here, never by the user: images become [MemoryKind.IMAGE], small
     * PDF / text / Markdown files [MemoryKind.FILE]. An unsupported attachment is dropped; when there is no text
     * either, nothing is saved and `null` is returned.
     */
    suspend fun captureQuickMemory(
        rawText: String,
        mediaUri: Uri? = null,
        spaceHintId: Long? = null,
        scheduleAsyncEnrichment: Boolean = true,
        /** The phone's own location for an in-app note or camera shot; GPS tags in the file take precedence. */
        deviceLocation: MemoryLocation? = null
    ): MemoryRecord? = withContext(ioDispatcher) {
        val stored = mediaUri?.let { uri ->
            mediaManager.describeAttachment(uri)?.let { attachment ->
                mediaManager.copyUriToVault(uri, attachment.extension)?.let { relPath -> attachment to relPath }
            }
        }
        val relPath = stored?.second
        val kind = stored?.first?.kind ?: MemoryKind.FACT
        if (kind == MemoryKind.FACT && rawText.isBlank()) return@withContext null
        val mediaName = stored?.first?.displayName
        val mediaModifiedIso = stored?.first?.modifiedIso
        val exif = relPath?.takeIf { kind == MemoryKind.IMAGE }
            ?.let { mediaManager.resolveMediaFile(it) }
            ?.let { ExifContextReader.read(it) }

        val now = KistClock.now()
        val capturedDate = exif?.capturedDate ?: now.toLocalDate().toString()
        val capturedTime = exif?.capturedTime ?: now.format(DateTimeFormatter.ofPattern("HH:mm"))
        val capturedAtIso = "${capturedDate}T${capturedTime}:00"
        val cleanText = rawText.trim().ifEmpty { CapturePlaceholders.forKind(kind) }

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
                put("media_name", mediaName)
                put("media_modified_iso", mediaModifiedIso)
            }
            val insertedId = db.insertOrThrow("raw_memories", null, rawValues)
            val exifLat = exif?.latitude
            val exifLon = exif?.longitude
            val captureLocation = if (exifLat != null && exifLon != null) {
                MemoryLocation(exifLat, exifLon, source = LocationSource.EXIF)
            } else {
                deviceLocation?.copy(source = LocationSource.DEVICE)
            }
            captureLocation?.let { placeStore.insertLocation(db, insertedId, it) }

            // Notes carry no type tag; images and files get theirs once enrichment has detected what they are.
            val initialTags = SpaceTagging.structuralTags(null, assignedSpace)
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
                rawText = listOfNotNull(cleanText, mediaName).joinToString(" "),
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

        notifyChanged()
        if (scheduleAsyncEnrichment) {
            EnrichmentWorker.enqueue(context)
        }

        getRecordsByIds(listOf(memoryId)).first()
    }

    /** Fast pass: OCR + image-type detection + embeddings + FTS for one memory without touching `raw_memories`. */
    suspend fun enrichMemory(memoryId: Long): Boolean = withContext(ioDispatcher) {
        enrichmentMutex.withLock {
            enrichTrackedLocked(memoryId, runOcr = true, runLlm = false)
        }
    }

    /**
     * Slow pass: local LLM/VLM caption, summary, tags, and Space routing for one already-indexed memory.
     * Returns `false` when no real model is installed/loaded or the model produced nothing usable.
     */
    suspend fun enrichMemoryWithLlm(memoryId: Long): Boolean = withContext(ioDispatcher) {
        if (llmEnricher?.isAvailable != true) return@withContext false
        enrichmentMutex.withLock {
            enrichTrackedLocked(memoryId, runOcr = false, runLlm = true)
        }
    }

    /**
     * The memory's RE-INDEX key: reads its image or file again (OCR / text, type, facts, dates, search vectors) and,
     * when a local model is installed, runs the AI pass right away whatever the queue mode, since the user asked.
     * The user's text, type, day and locked Space are overlays and stay as they are. Returns the record as now stored.
     */
    suspend fun reindexMemory(memoryId: Long): MemoryRecord? = withContext(ioDispatcher) {
        enrichmentMutex.withLock { enrichTrackedLocked(memoryId, runOcr = true, runLlm = false) }
        if (llmEnricher?.isAvailable == true) {
            enrichmentMutex.withLock { enrichTrackedLocked(memoryId, runOcr = false, runLlm = true) }
        }
        getRecordsByIds(listOf(memoryId)).firstOrNull()
    }

    /** Local Engine's retry key: [reindexMemory] for every memory with a recorded failure. Returns how many. */
    suspend fun retryFailedMemories(): Int = withContext(ioDispatcher) {
        val ids = mutableListOf<Long>()
        dbHelper.readableDatabase.rawQuery("SELECT memory_id FROM enrichment_failures ORDER BY memory_id", null).use { c ->
            while (c.moveToNext()) ids += c.getLong(0)
        }
        enrichInPasses(ids)
    }

    /**
     * [enrichMemoryLocked] that records a failure instead of throwing, so one broken memory neither stops a batch nor
     * makes WorkManager retry the whole queue forever. A memory whose first read fails leaves `PENDING` for `FAILED`
     * (it would otherwise show READING… for good); one that was already indexed keeps what it had.
     */
    private suspend fun enrichTrackedLocked(memoryId: Long, runOcr: Boolean, runLlm: Boolean): Boolean = try {
        enrichMemoryLocked(memoryId, runOcr, runLlm)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        val stage = if (runLlm && !runOcr) EnrichmentStage.AI else EnrichmentStage.INDEX
        recordFailure(memoryId, stage, failureReason(e))
        if (stage == EnrichmentStage.INDEX) {
            dbHelper.writableDatabase.update(
                "derived_enrichments",
                ContentValues().apply { put("status", EnrichmentStatus.FAILED.name) },
                "memory_id = ? AND status = ?",
                arrayOf(memoryId.toString(), EnrichmentStatus.PENDING.name)
            )
        }
        notifyChanged()
        false
    }

    /** Keeps an INDEX failure over a later AI one: a memory that could not be read is the bigger problem. */
    private fun recordFailure(memoryId: Long, stage: EnrichmentStage, reason: String) {
        val db = dbHelper.writableDatabase
        if (stage == EnrichmentStage.AI) {
            val hasIndexFailure = db.rawQuery(
                "SELECT 1 FROM enrichment_failures WHERE memory_id = ? AND stage = ?",
                arrayOf(memoryId.toString(), EnrichmentStage.INDEX.name)
            ).use { it.moveToFirst() }
            if (hasIndexFailure) return
        }
        // The memory may have been deleted meanwhile; the foreign key then refuses the row, which is fine.
        runCatching {
            db.replaceOrThrow("enrichment_failures", null, ContentValues().apply {
                put("memory_id", memoryId)
                put("stage", stage.name)
                put("reason", reason.take(MAX_FAILURE_REASON))
                put("failed_at_iso", KistClock.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME))
            })
        }
    }

    private fun clearFailure(db: SQLiteDatabase, memoryId: Long, stages: List<EnrichmentStage>) {
        if (stages.isEmpty()) return
        db.delete(
            "enrichment_failures",
            "memory_id = ? AND stage IN (${stages.joinToString(",") { "?" }})",
            arrayOf(memoryId.toString()) + stages.map { it.name }
        )
    }

    private fun failureReason(e: Exception): String {
        val name = e::class.simpleName ?: "Error"
        val message = e.message?.lineSequence()?.firstOrNull()?.trim()?.takeIf { it.isNotBlank() }
        return if (message != null) "$name: $message" else name
    }

    /**
     * Rebuilds derived rows for [memoryId]. Batch callers run an OCR pass over every item before an LLM
     * pass ([runOcr] / [runLlm]) so heavy-tier OCR and multi-gigabyte VLM weights are swapped once per
     * batch instead of once per image. A pass with [runOcr] = false reuses the stored `ocr_text`.
     *
     * Every image is OCR'd and every file's text is read ([MediaTextReader]); that text is indexed and, with
     * cheap file signals, decides the detected [MediaType], which picks receipt fact extraction, the type tag,
     * and the Gemma caption prompt.
     */
    private suspend fun enrichMemoryLocked(memoryId: Long, runOcr: Boolean, runLlm: Boolean): Boolean {
        val current = resolvePlaceLocked(getRecordsByIds(listOf(memoryId)).firstOrNull() ?: return false)
        // Known places (Home, Work) and bare coordinates stay out of every index and model prompt; see PlaceLabels.
        val placeText = PlaceLabels.searchable(current)
        val llmOnly = runLlm && !runOcr
        // Capture UI and EnrichmentWorker may race; never spend multi-second VLM time twice.
        if (llmOnly && current.derived.status == EnrichmentStatus.LLM_INDEXED) return false
        val raw = current.raw
        val mediaFile = mediaManager.resolveMediaFile(raw.mediaRelPath)

        val imageFile = mediaFile?.takeIf { raw.kind in IMAGE_KINDS }
        val documentFile = mediaFile?.takeIf { raw.kind == MemoryKind.FILE }

        val fresh = when {
            !runOcr -> null
            imageFile != null -> mediaTextReader.readImage(imageFile)
            documentFile != null -> mediaTextReader.readFile(documentFile)
            else -> null
        }
        // Only a real reading is authoritative (blank means "no text"); with just the OCR stub, keep whatever an
        // earlier real pass stored.
        val authoritative = fresh?.authoritative == true
        val ocrText = if (authoritative) fresh?.text?.takeIf { it.isNotBlank() } else current.derived.ocrText
        val ocrModelId = if (authoritative) fresh?.ocrModelId else previousOcrModelId(current.derived.modelId)

        val detectedType = when {
            imageFile != null -> MediaTypeDetector.detect(ImageSignalReader.read(imageFile, ocrText))
            documentFile != null -> MediaTypeDetector.detectFile(ocrText)
            raw.kind == MemoryKind.FACT -> MediaTypeDetector.detectNote(raw.text)
            else -> null
        }
        // A type the user picked in the Inspector (or "keep as plain note") always wins over detection.
        val mediaType = MediaType.effective(raw, detectedType)
        val isReceipt = mediaType == MediaType.RECEIPT
        val mediaSha256 = if (runOcr && mediaFile != null) {
            runCatching { mediaFile.inputStream().use { Sha256Verifier.sha256Hex(it) } }.getOrNull()
        } else {
            current.derived.mediaSha256
        }
        val eventDates = EventDateExtractor.extract(listOfNotNull(raw.text, ocrText).joinToString("\n"))

        // Only receipts have real facts (store, total, date, serials parsed from the OCR). Anything else would just
        // be a cut-off copy of the note or OCR text, which the index and Ask already have in full.
        val structuredFacts = if (isReceipt && !ocrText.isNullOrBlank()) {
            ReceiptFactExtractor.buildReceiptStructuredFacts(ocrText, raw.capturedDate)
        } else {
            null
        }

        val spaces = listSpaces()
        val inboxId = resolveInboxId(spaces)
        val isLocked = current.derived.isSpaceUserLocked
        val llmOutcome = if (runLlm) {
            llmEnricher?.enrichOutcome(
                LlmEnrichmentInput(
                    kind = raw.kind,
                    rawText = raw.text,
                    capturedDate = raw.capturedDate,
                    ocrText = ocrText,
                    structuredFacts = structuredFacts,
                    exifLocation = placeText,
                    imagePath = imageFile?.absolutePath,
                    candidateSpaces = if (isLocked) emptyList() else spaces.filter { it.id != inboxId },
                    mediaType = mediaType,
                    fileName = raw.mediaName
                )
            )
        } else {
            null
        }
        val llm = (llmOutcome as? LlmEnrichmentOutcome.Enriched)?.enrichment
        if (llmOutcome is LlmEnrichmentOutcome.Failed) {
            recordFailure(memoryId, EnrichmentStage.AI, llmOutcome.reason)
            notifyChanged()
        }
        // An LLM-only pass that produced nothing would just rewrite identical deterministic rows.
        if (llmOnly && llm == null) return false

        val combinedText = listOfNotNull(raw.text, raw.mediaName, ocrText, llm?.caption, placeText)
            .joinToString(" ")
        val llmSpaceId = llm?.spaceCode?.let { code -> spaces.firstOrNull { it.code == code }?.id }
        val spaceId = when {
            isLocked -> current.derived.spaceId
            llmSpaceId != null -> llmSpaceId
            else -> spaceClassifier.classifySpaceId(combinedText, mediaType, spaces, inboxId)
        }
        val assignedSpace = spaces.firstOrNull { it.id == spaceId }
        val tags = (SpaceTagging.structuralTags(mediaType, assignedSpace) + llm?.tags.orEmpty()).distinct()
        val deterministicSummary = if (isReceipt && !ocrText.isNullOrBlank()) {
            if (CapturePlaceholders.isPlaceholder(raw.text)) {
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

        // Each fact once: the stored summary repeats the caption, and the deterministic summary only repeats the
        // note or OCR, so it stays out of the vector.
        val vectorInput = EmbeddingDocument.build(
            EmbeddingDocument.Parts(
                note = raw.text,
                fileName = raw.mediaName,
                caption = llm?.caption,
                aiSummary = llm?.summary,
                receiptFacts = structuredFacts,
                tags = tags,
                location = placeText,
                ocrText = ocrText
            )
        )
        val vector = embeddingEngine.embedDocument(vectorInput)
        // Read after embedding: the call may have warmed the real model, so this names the model that
        // actually produced [vector] rather than the fallback that was active beforehand.
        val vectorModelId = embeddingEngine.modelId
        val derivedModelId = listOfNotNull(vectorModelId, ocrModelId, llm?.modelId)
            .joinToString(MODEL_ID_SEPARATOR)
        // ADR 0016: a model that reads images also embeds the photo itself, once per model (the pixels never
        // change, so an AI-only pass only fills a gap). The vector names the model that actually produced it.
        val imageVector = imageFile
            ?.takeIf { embeddingEngine.supportsImages }
            ?.takeIf { runOcr || !hasVector(memoryId, embeddingEngine.indexModelId, VectorKind.IMAGE) }
            ?.let { embeddingEngine.embedImage(it.absolutePath) }
        val imageModelId = embeddingEngine.modelId

        val nowIso = KistClock.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)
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
                put("media_type", mediaType?.name)
                put("media_sha256", mediaSha256)
                put("event_dates", JSONArray(eventDates.map { it.token }).toString())
            }
            db.replaceOrThrow("derived_enrichments", null, derivedValues)

            writeVector(db, memoryId, vectorModelId, VectorKind.TEXT, vector)
            imageVector?.let { writeVector(db, memoryId, imageModelId, VectorKind.IMAGE, it) }

            upsertFtsRow(
                db = db,
                memoryId = memoryId,
                rawText = ftsRawText(raw),
                ocrText = ocrText.orEmpty(),
                summary = summary.orEmpty(),
                structuredFacts = structuredFacts.orEmpty(),
                tags = tags.joinToString(" "),
                exifLocation = placeText.orEmpty()
            )
            clearFailure(db, memoryId, listOfNotNull(EnrichmentStage.INDEX.takeIf { runOcr }, EnrichmentStage.AI.takeIf { llm != null }))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        notifyChanged()
        return true
    }

    // region Location and places (ADR 0013)

    /**
     * Brings [record]'s `memory_places` row up to date: the covering known place, and the offline town name.
     * Never calls the network; the Android Geocoder label is only kept. Returns the record as now stored.
     */
    private fun resolvePlaceLocked(record: MemoryRecord, knownPlaces: List<KnownPlace>? = null): MemoryRecord {
        val location = record.location ?: return record
        val known = KnownPlace.match(knownPlaces ?: placeStore.knownPlaces(), location.latitude, location.longitude)
        val existing = record.place
        val offline = existing?.offlineLabel
            ?: offlinePlaces?.invoke()?.nearest(location.latitude, location.longitude)?.label
        if (existing != null && existing.knownPlaceId == known?.id && existing.offlineLabel == offline &&
            existing.knownPlaceName == known?.name && placeRowIsCurrent(record.raw.id)
        ) {
            return record
        }
        placeStore.upsertPlace(
            memoryId = record.raw.id,
            knownPlaceId = known?.id,
            offlineLabel = offline,
            geocoderLabel = existing?.geocoderLabel,
            geocodedAtIso = existing?.let { geocodedAt(record.raw.id) }
        )
        return record.copy(
            place = MemoryPlace(
                offlineLabel = offline,
                geocoderLabel = existing?.geocoderLabel,
                knownPlaceId = known?.id,
                knownPlaceName = known?.name
            )
        )
    }

    private fun placeRowIsCurrent(memoryId: Long): Boolean = dbHelper.readableDatabase.rawQuery(
        "SELECT pipeline_version FROM memory_places WHERE memory_id = ?",
        arrayOf(memoryId.toString())
    ).use { c -> c.moveToFirst() && c.getInt(0) >= KistDatabaseHelper.PLACE_PIPELINE_VERSION }

    private fun geocodedAt(memoryId: Long): String? = dbHelper.readableDatabase.rawQuery(
        "SELECT geocoded_at_iso FROM memory_places WHERE memory_id = ?",
        arrayOf(memoryId.toString())
    ).use { c -> if (c.moveToFirst()) c.getString(0) else null }

    /**
     * Re-embeds [record] and rewrites its FTS row after its place text changed, without touching
     * `derived_enrichments` (OCR, AI summary and Space stay as they are). Not-yet-indexed memories are skipped:
     * their first enrichment reads the place anyway.
     */
    private suspend fun refreshPlaceIndexLocked(record: MemoryRecord) {
        if (record.derived.status == EnrichmentStatus.PENDING) return
        val placeText = PlaceLabels.searchable(record)
        val vector = embeddingEngine.embedDocument(storedVectorInput(record, placeText))
        val db = dbHelper.writableDatabase
        db.beginTransaction()
        try {
            writeVector(db, record.raw.id, embeddingEngine.modelId, VectorKind.TEXT, vector)
            upsertFtsRow(
                db = db,
                memoryId = record.raw.id,
                rawText = ftsRawText(record.raw),
                ocrText = record.derived.ocrText.orEmpty(),
                summary = record.derived.summary.orEmpty(),
                structuredFacts = record.derived.structuredFacts.orEmpty(),
                tags = record.derived.tags.joinToString(" "),
                exifLocation = placeText.orEmpty()
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** Resolves [record]'s place and re-indexes it when the searchable place text changed. */
    private suspend fun updatePlaceLocked(memoryId: Long, knownPlaces: List<KnownPlace>? = null): MemoryRecord? {
        val before = getRecordsByIds(listOf(memoryId)).firstOrNull() ?: return null
        val after = resolvePlaceLocked(before, knownPlaces)
        if (PlaceLabels.searchable(before) != PlaceLabels.searchable(after) || before.place == null) {
            refreshPlaceIndexLocked(after)
        }
        return after
    }

    /**
     * Attaches the phone's location to an already-saved memory (device fixes can take a few seconds, so
     * capture does not wait for them). Ignored when the memory already has coordinates from its file.
     */
    suspend fun attachDeviceLocation(memoryId: Long, location: MemoryLocation): MemoryRecord? =
        withContext(ioDispatcher) {
            enrichmentMutex.withLock {
                val inserted = placeStore.insertLocation(
                    dbHelper.writableDatabase,
                    memoryId,
                    location.copy(source = LocationSource.DEVICE)
                )
                if (inserted) updatePlaceLocked(memoryId).also { notifyChanged() }
                else getRecordsByIds(listOf(memoryId)).firstOrNull()
            }
        }

    /**
     * Brings every located memory's place up to date: new and migrated rows, and (with [recheckKnownPlaces])
     * every row after a known place was added, moved, resized, renamed or deleted. Local only. Returns how
     * many memories were looked at.
     */
    suspend fun resolvePlaces(recheckKnownPlaces: Boolean = false): Int = withContext(ioDispatcher) {
        val ids = if (recheckKnownPlaces) placeStore.locatedIds() else placeStore.unresolvedIds()
        val known = placeStore.knownPlaces()
        ids.forEach { id ->
            currentCoroutineContext().ensureActive()
            enrichmentMutex.withLock { updatePlaceLocked(id, known) }
        }
        if (ids.isNotEmpty()) notifyChanged()
        ids.size
    }

    /** Memories the opt-in Android Geocoder may still name (located, outside known places, not asked yet). */
    suspend fun geocodeCandidates(): List<Pair<Long, MemoryLocation>> = withContext(ioDispatcher) {
        val ids = placeStore.geocodeCandidateIds()
        getRecordsByIds(ids).mapNotNull { rec -> rec.location?.let { rec.raw.id to it } }
            .sortedByDescending { it.first }
    }

    /**
     * Stores the Android Geocoder's answer for [memoryId] (a `null` [label] records "asked, nothing found" so
     * it is not asked again) and re-indexes the memory so search finds the street name.
     */
    suspend fun storeGeocodedLabel(memoryId: Long, label: String?): MemoryRecord? = withContext(ioDispatcher) {
        enrichmentMutex.withLock {
            val before = resolvePlaceLocked(getRecordsByIds(listOf(memoryId)).firstOrNull() ?: return@withLock null)
            val place = before.place ?: return@withLock before
            if (place.knownPlaceId != null) return@withLock before
            placeStore.upsertPlace(
                memoryId = memoryId,
                knownPlaceId = null,
                offlineLabel = place.offlineLabel,
                geocoderLabel = label?.trim()?.ifEmpty { null },
                geocodedAtIso = PlaceStore.nowIso()
            )
            val after = getRecordsByIds(listOf(memoryId)).firstOrNull() ?: return@withLock null
            if (PlaceLabels.searchable(before) != PlaceLabels.searchable(after)) refreshPlaceIndexLocked(after)
            notifyChanged()
            after
        }
    }

    suspend fun placeStats(): PlaceStats = withContext(ioDispatcher) { placeStore.stats() }

    suspend fun listKnownPlaces(): List<KnownPlace> = withContext(ioDispatcher) { placeStore.knownPlaces() }

    /** The densest cluster of capture locations not yet covered by a known place, offered as Home. */
    suspend fun suggestKnownPlace(): PlaceSuggestion? = withContext(ioDispatcher) {
        PlaceSuggester.suggest(placeStore.locationPoints(), placeStore.knownPlaces())
    }

    /** Adds a known place; callers then run [resolvePlaces] with `recheckKnownPlaces = true` in the background. */
    suspend fun addKnownPlace(name: String, latitude: Double, longitude: Double, radiusMeters: Int): KnownPlace =
        withContext(ioDispatcher) {
            val clean = name.trim().ifEmpty { "Place" }
            require(GeoMath.isValid(latitude, longitude)) { "Invalid coordinates" }
            val radius = radiusMeters.coerceIn(KnownPlace.MIN_RADIUS_M, KnownPlace.MAX_RADIUS_M)
            val id = placeStore.insertKnownPlace(clean, latitude, longitude, radius)
            notifyChanged()
            KnownPlace(id, clean, latitude, longitude, radius)
        }

    /**
     * Renames, resizes and (with [latitude] / [longitude], from the map picker) moves a known place. Callers then
     * run [resolvePlaces] with `recheckKnownPlaces = true`, as after [addKnownPlace].
     */
    suspend fun updateKnownPlace(
        id: Long,
        name: String,
        radiusMeters: Int,
        latitude: Double? = null,
        longitude: Double? = null
    ): Boolean = withContext(ioDispatcher) {
        val moved = latitude != null && longitude != null
        require(!moved || GeoMath.isValid(latitude!!, longitude!!)) { "Invalid coordinates" }
        placeStore.updateKnownPlace(
            id,
            name.trim().ifEmpty { "Place" },
            radiusMeters.coerceIn(KnownPlace.MIN_RADIUS_M, KnownPlace.MAX_RADIUS_M),
            latitude.takeIf { moved },
            longitude.takeIf { moved }
        ).also { if (it) notifyChanged() }
    }

    /** Every recorded capture location (`latitude to longitude`), for the dots on the known-place picker. */
    suspend fun locatedPoints(): List<Pair<Double, Double>> = withContext(ioDispatcher) { placeStore.locationPoints() }

    suspend fun deleteKnownPlace(id: Long): Boolean = withContext(ioDispatcher) {
        placeStore.deleteKnownPlace(id).also { if (it) notifyChanged() }
    }

    // endregion

    // region Search vectors per model (ADR 0016)

    /**
     * Embedding text rebuilt from what enrichment stored, without re-running OCR or the LLM. An LLM-indexed summary is
     * the caption plus AI summary; otherwise it only repeats the note, so it stays out.
     */
    private fun storedVectorInput(record: MemoryRecord, placeText: String? = PlaceLabels.searchable(record)): String =
        EmbeddingDocument.build(
            EmbeddingDocument.Parts(
                note = record.raw.text,
                fileName = record.raw.mediaName,
                caption = record.derived.summary.takeIf { record.derived.status == EnrichmentStatus.LLM_INDEXED },
                receiptFacts = record.derived.structuredFacts.takeIf { record.mediaType == MediaType.RECEIPT },
                tags = record.derived.tags,
                location = placeText,
                ocrText = record.derived.ocrText
            )
        )

    private fun writeVector(db: SQLiteDatabase, memoryId: Long, modelId: String, kind: VectorKind, vector: FloatArray) {
        db.replaceOrThrow(KistDatabaseHelper.VECTOR_TABLE, null, ContentValues().apply {
            put("memory_id", memoryId)
            put("model_id", modelId)
            put("kind", kind.name)
            put("dimensions", vector.size)
            put("vector_blob", VectorCodec.toBytes(vector))
        })
    }

    private fun hasVector(memoryId: Long, modelId: String, kind: VectorKind): Boolean =
        dbHelper.readableDatabase.rawQuery(
            "SELECT 1 FROM ${KistDatabaseHelper.VECTOR_TABLE} WHERE memory_id = ? AND model_id = ? AND kind = ?",
            arrayOf(memoryId.toString(), modelId, kind.name)
        ).use { it.moveToFirst() }

    /** Memories that still need a vector from the active model: text for all, image for photos when it reads images. */
    private fun staleVectorIds(modelId: String, withImages: Boolean): List<Long> {
        val sql = buildString {
            append("SELECT r.id FROM raw_memories r JOIN derived_enrichments d ON d.memory_id = r.id ")
            append("WHERE d.status != ? AND (NOT EXISTS (SELECT 1 FROM ${KistDatabaseHelper.VECTOR_TABLE} v ")
            append("WHERE v.memory_id = r.id AND v.model_id = ? AND v.kind = 'TEXT')")
            if (withImages) {
                append(" OR (r.kind IN ($IMAGE_KINDS_SQL) AND r.media_rel_path IS NOT NULL AND NOT EXISTS (")
                append("SELECT 1 FROM ${KistDatabaseHelper.VECTOR_TABLE} v ")
                append("WHERE v.memory_id = r.id AND v.model_id = ? AND v.kind = 'IMAGE'))")
            }
            append(") ORDER BY r.id DESC")
        }
        val args = if (withImages) {
            arrayOf(EnrichmentStatus.PENDING.name, modelId, modelId)
        } else {
            arrayOf(EnrichmentStatus.PENDING.name, modelId)
        }
        return dbHelper.readableDatabase.rawQuery(sql, args).use { c ->
            buildList { while (c.moveToNext()) add(c.getLong(0)) }
        }
    }

    /**
     * Fills in vectors the active embedding model is missing, from stored text and media, without re-running OCR or
     * the LLM: after installing or upgrading EmbeddingGemma 2 this takes minutes where **Re-index vault** takes hours.
     * [onProgress] gets (done, total). Returns how many memories got a new vector.
     */
    suspend fun updateSearchVectors(onProgress: (Int, Int) -> Unit = { _, _ -> }): Int = withContext(ioDispatcher) {
        // Warm the model first, so the model id below is the real one rather than the cold fallback.
        embeddingEngine.embedQuery("warm-up")
        val modelId = embeddingEngine.indexModelId
        if (embeddingEngine.modelId != modelId) return@withContext 0
        val withImages = embeddingEngine.supportsImages
        val ids = staleVectorIds(modelId, withImages)
        var done = 0
        var updated = 0
        for (id in ids) {
            currentCoroutineContext().ensureActive()
            enrichmentMutex.withLock {
                val record = getRecordsByIds(listOf(id)).firstOrNull() ?: return@withLock
                val needsText = !hasVector(id, modelId, VectorKind.TEXT)
                val text = if (needsText) embeddingEngine.embedDocument(storedVectorInput(record)) else null
                val imageFile = mediaManager.resolveMediaFile(record.raw.mediaRelPath)
                    ?.takeIf { withImages && record.raw.kind in IMAGE_KINDS && !hasVector(id, modelId, VectorKind.IMAGE) }
                val image = imageFile?.let { embeddingEngine.embedImage(it.absolutePath) }
                // The model was evicted mid-run and the fallback answered: stop instead of storing hash vectors.
                if (embeddingEngine.modelId != modelId) {
                    if (updated > 0) notifyChanged()
                    return@withContext updated
                }
                if (text == null && image == null) return@withLock
                val db = dbHelper.writableDatabase
                db.beginTransaction()
                try {
                    text?.let { writeVector(db, id, modelId, VectorKind.TEXT, it) }
                    image?.let { writeVector(db, id, modelId, VectorKind.IMAGE, it) }
                    db.setTransactionSuccessful()
                } finally {
                    db.endTransaction()
                }
                updated++
            }
            done++
            onProgress(done, ids.size)
        }
        if (updated > 0) notifyChanged()
        updated
    }

    /** How many memories have text and image vectors from [modelId]. */
    suspend fun vectorCoverage(modelId: String): VectorCoverage = withContext(ioDispatcher) {
        dbHelper.readableDatabase.rawQuery(
            """
            SELECT SUM(kind = 'TEXT'), SUM(kind = 'IMAGE') FROM ${KistDatabaseHelper.VECTOR_TABLE} WHERE model_id = ?
            """.trimIndent(),
            arrayOf(modelId)
        ).use { c -> if (c.moveToFirst()) VectorCoverage(c.getInt(0), c.getInt(1)) else VectorCoverage(0, 0) }
    }

    /**
     * Cosine of [queryVector] against every [kind] vector of [modelId], best first. The caller makes sure
     * [queryVector] comes from the same model; vectors of another width score 0 and drop out.
     */
    suspend fun scoreVectors(
        modelId: String,
        kind: VectorKind,
        queryVector: FloatArray,
        spaceId: Long?,
        limit: Int
    ): List<RankedHit> = withContext(ioDispatcher) {
        if (limit <= 0 || queryVector.isEmpty()) return@withContext emptyList()
        val bucket = cachedVectors(modelId, kind).forDimensions(queryVector.size)
            ?: return@withContext emptyList()
        val inSpace = spaceId?.let(::memoryIdsInSpace)
        bucket.scoreTopK(
            queryVector = queryVector,
            minSimilarity = MIN_VECTOR_SIMILARITY,
            limit = limit,
            allowedIds = inSpace
        )
    }

    /**
     * Every [kind] vector of [modelId], kept in flat contiguous int8 arrays (ADR 0020) until the next write
     * ([changes] moved on). Grouped by dimension so stray widths never mix and drop out cleanly.
     */
    private class VectorSet(val stamp: Long, private val buckets: List<FlatInt8VectorSet>) {
        fun forDimensions(dimensions: Int): FlatInt8VectorSet? =
            buckets.firstOrNull { it.dimensions == dimensions }
    }

    private val vectorCache = HashMap<String, VectorSet>()

    /**
     * Search used to read and decode every vector BLOB on each query, twice with photo search and again for
     * the map. The compact int8 set is now loaded once directly into flat contiguous memory (~780 B per
     * 768-dim vector, ~4× smaller than `Array<FloatArray>`) and reused until any write bumps [changes];
     * the stamp is read before the query, so a write that lands mid-read only causes one extra reload.
     */
    private fun cachedVectors(modelId: String, kind: VectorKind): VectorSet {
        val key = "$modelId|${kind.name}"
        val stamp = _changes.value
        synchronized(vectorCache) { vectorCache[key] }?.let { if (it.stamp == stamp) return it }
        val builders = LinkedHashMap<Int, FlatInt8VectorSet.Builder>()
        dbHelper.readableDatabase.rawQuery(
            "SELECT memory_id, dimensions, vector_blob FROM ${KistDatabaseHelper.VECTOR_TABLE} WHERE model_id = ? AND kind = ?",
            arrayOf(modelId, kind.name)
        ).use { c ->
            val expectedCount = c.count.coerceAtLeast(0)
            while (c.moveToNext()) {
                val id = c.getLong(0)
                val declaredDims = c.getInt(1).takeIf { it > 0 } ?: -1
                val blob = c.getBlob(2)
                val dims = VectorCodec.dimensionsOf(blob, declaredDims)
                if (dims <= 0) continue
                val builder = builders.getOrPut(dims) {
                    val initialCapacity = if (builders.isEmpty()) expectedCount.coerceAtLeast(16) else 16
                    FlatInt8VectorSet.Builder(dims, initialCapacity = initialCapacity)
                }
                builder.add(id) { dest, offset ->
                    VectorCodec.readQuantizedInto(blob, dims, dest, offset)
                }
            }
        }
        val set = VectorSet(stamp, builders.values.map { it.build() })
        synchronized(vectorCache) { vectorCache[key] = set }
        return set
    }

    private fun memoryIdsInSpace(spaceId: Long): Set<Long> = dbHelper.readableDatabase.rawQuery(
        "SELECT memory_id FROM derived_enrichments WHERE space_id = ?",
        arrayOf(spaceId.toString())
    ).use { c -> buildSet { while (c.moveToNext()) add(c.getLong(0)) } }

    /** Drops in-memory search caches; called when Android reports memory pressure. */
    fun trimCaches() {
        synchronized(vectorCache) { vectorCache.clear() }
        synchronized(queryVectorCache) { queryVectorCache.clear() }
    }

    // endregion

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
        val nowIso = KistClock.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)

        val insertedId = dbHelper.writableDatabase.insertOrThrow("spaces", null, ContentValues().apply {
            put("code", code)
            put("name", cleanName)
            put("description", cleanDesc)
            put("color_hex", colorHex)
            put("created_at_iso", nowIso)
        })

        notifyChanged()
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
        val tags = SpaceTagging.retag(current.derived.tags, current.mediaType, current.space, targetSpace)
        val nowIso = KistClock.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)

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
                rawText = ftsRawText(current.raw),
                ocrText = current.derived.ocrText.orEmpty(),
                summary = current.derived.summary.orEmpty(),
                structuredFacts = current.derived.structuredFacts.orEmpty(),
                tags = tags.joinToString(" "),
                exifLocation = PlaceLabels.searchable(current).orEmpty()
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        notifyChanged()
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
                    put("edited_at_iso", KistClock.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME))
                })
            }
            // OCR depends only on the image, so reuse stored OCR unless the first pass never ran.
            val ocrNeverRan = current.derived.status == EnrichmentStatus.PENDING || current.derived.status == EnrichmentStatus.FAILED
            enrichTrackedLocked(memoryId, runOcr = ocrNeverRan, runLlm = false)
            getRecordsByIds(listOf(memoryId)).firstOrNull()
        }
    }

    /**
     * Stores the user's [type] for [memoryId] in the `memory_user_types` overlay (or removes it when `null`,
     * returning to detection) and rebuilds derived rows: receipt facts, type tag, and summary follow the new
     * type. Callers may follow up with the LLM pass, whose caption prompt depends on the type.
     *
     * With [keepAsNote] (notes only) the overlay stores `NOTE`, so a note detected as a recipe stays a plain note.
     */
    suspend fun setUserMediaType(
        memoryId: Long,
        type: MediaType?,
        keepAsNote: Boolean = false
    ): MemoryRecord? = withContext(ioDispatcher) {
        enrichmentMutex.withLock {
            val current = getRecordsByIds(listOf(memoryId)).firstOrNull() ?: return@withLock null
            if (type != null && type !in MediaType.choicesFor(current.raw.kind)) return@withLock current
            if (keepAsNote && current.raw.kind != MemoryKind.FACT) return@withLock current
            val stored = if (keepAsNote) MediaType.USER_TYPE_NOTE else type?.name
            val db = dbHelper.writableDatabase
            val idArg = arrayOf(memoryId.toString())
            if (stored == null) {
                db.delete("memory_user_types", "memory_id = ?", idArg)
            } else {
                db.replaceOrThrow("memory_user_types", null, ContentValues().apply {
                    put("memory_id", memoryId)
                    put("media_type", stored)
                    put("set_at_iso", KistClock.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME))
                })
            }
            val ocrNeverRan = current.derived.status == EnrichmentStatus.PENDING || current.derived.status == EnrichmentStatus.FAILED
            enrichTrackedLocked(memoryId, runOcr = ocrNeverRan, runLlm = false)
            getRecordsByIds(listOf(memoryId)).firstOrNull()
        }
    }

    /**
     * The user's fix of [memoryId]'s event (ADR 0023), kept in `memory_user_events`: [start] is the event's date (and
     * time), `null` marks it "not an event". Raw text and derived dates stay as they are.
     */
    suspend fun setUserEvent(memoryId: Long, start: EventDate?): MemoryRecord? = withContext(ioDispatcher) {
        dbHelper.writableDatabase.replaceOrThrow("memory_user_events", null, ContentValues().apply {
            put("memory_id", memoryId)
            put("status", if (start == null) USER_EVENT_NONE else USER_EVENT_SET)
            put("event_token", start?.token)
            put("set_at_iso", KistClock.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME))
        })
        notifyChanged()
        getRecordsByIds(listOf(memoryId)).firstOrNull()
    }

    /** Drops the user's event fix of [memoryId], so Kist decides again from the text (the undo of [setUserEvent]). */
    suspend fun resetUserEvent(memoryId: Long): MemoryRecord? = withContext(ioDispatcher) {
        dbHelper.writableDatabase.delete("memory_user_events", "memory_id = ?", arrayOf(memoryId.toString()))
        notifyChanged()
        getRecordsByIds(listOf(memoryId)).firstOrNull()
    }

    /**
     * Moves [memoryId] to [date] (ADR 0022), keeping its time of day: stored in the `memory_user_dates` overlay, never
     * in `raw_memories`. `null`, or the day it was saved, removes the overlay. Stream, Vault and Ask follow the new
     * day. A receipt whose facts fell back to the saved day gets them rebuilt; an AI caption is kept.
     */
    suspend fun setUserDate(memoryId: Long, date: LocalDate?): MemoryRecord? = withContext(ioDispatcher) {
        enrichmentMutex.withLock {
            val current = getRecordsByIds(listOf(memoryId)).firstOrNull() ?: return@withLock null
            val raw = current.raw
            val savedDate = raw.savedDate
            val savedTime = raw.originalTime ?: raw.capturedTime
            val db = dbHelper.writableDatabase
            val idArg = arrayOf(memoryId.toString())
            if (date == null || date.toString() == savedDate) {
                db.delete("memory_user_dates", "memory_id = ?", idArg)
            } else {
                db.replaceOrThrow("memory_user_dates", null, ContentValues().apply {
                    put("memory_id", memoryId)
                    put("captured_date", date.toString())
                    put("captured_time", savedTime)
                    put("set_at_iso", KistClock.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME))
                })
            }
            val moved = getRecordsByIds(listOf(memoryId)).firstOrNull() ?: return@withLock null
            refreshReceiptFactDate(moved)
            notifyChanged()
            getRecordsByIds(listOf(memoryId)).firstOrNull()
        }
    }

    /**
     * Receipt facts name the memory's own day when the OCR shows none. After a move they must name the new day:
     * without an AI caption the deterministic rows are rebuilt; with one only the facts change, so the caption stays.
     */
    private suspend fun refreshReceiptFactDate(record: MemoryRecord) {
        if (record.mediaType != MediaType.RECEIPT) return
        val ocrText = record.derived.ocrText?.takeIf { it.isNotBlank() } ?: return
        val facts = ReceiptFactExtractor.buildReceiptStructuredFacts(ocrText, record.raw.capturedDate)
        if (facts == record.derived.structuredFacts) return
        if (record.derived.status != EnrichmentStatus.LLM_INDEXED) {
            enrichTrackedLocked(record.raw.id, runOcr = false, runLlm = false)
            return
        }
        val db = dbHelper.writableDatabase
        db.beginTransaction()
        try {
            db.update(
                "derived_enrichments",
                ContentValues().apply { put("structured_facts", facts) },
                "memory_id = ?",
                arrayOf(record.raw.id.toString())
            )
            upsertFtsRow(
                db = db,
                memoryId = record.raw.id,
                rawText = ftsRawText(record.raw),
                ocrText = ocrText,
                summary = record.derived.summary.orEmpty(),
                structuredFacts = facts,
                tags = record.derived.tags.joinToString(" "),
                exifLocation = PlaceLabels.searchable(record).orEmpty()
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /**
     * Dates [record] could be moved to (ADR 0022): dates in its note and text, its file name, a PDF's own creation
     * date and the shared file's date, best first. See [DateSuggester].
     */
    suspend fun dateSuggestions(record: MemoryRecord, today: LocalDate = KistClock.today()): List<DateSuggestion> =
        withContext(ioDispatcher) {
            val saved = runCatching { LocalDate.parse(record.raw.savedDate) }.getOrNull() ?: today
            val current = runCatching { LocalDate.parse(record.raw.capturedDate) }.getOrNull() ?: saved
            val pdfCreated = mediaManager.resolveMediaFile(record.raw.mediaRelPath)
                ?.takeIf { record.raw.mediaExtension == "pdf" }
                ?.let { readPdfCreationDate(it) }
            val fileModified = record.raw.mediaModifiedIso
                ?.let { runCatching { LocalDate.parse(it.take(10)) }.getOrNull() }
            DateSuggester.suggest(
                text = listOfNotNull(record.raw.text, record.derived.ocrText).joinToString("\n"),
                fileName = record.raw.mediaName,
                pdfCreated = pdfCreated,
                fileModified = fileModified,
                savedDate = saved,
                currentDate = current,
                today = today
            )
        }

    /** Scans the head and tail of a vault PDF for its `CreationDate`; see [PdfDates]. */
    private fun readPdfCreationDate(file: File): LocalDate? = runCatching {
        RandomAccessFile(file, "r").use { f ->
            val length = f.length()
            val windows = if (length <= 2L * PdfDates.SCAN_BYTES) listOf(0L to length) else
                listOf(0L to PdfDates.SCAN_BYTES.toLong(), (length - PdfDates.SCAN_BYTES) to PdfDates.SCAN_BYTES.toLong())
            windows.firstNotNullOfOrNull { (start, size) ->
                val bytes = ByteArray(size.toInt())
                f.seek(start)
                f.readFully(bytes)
                PdfDates.creationDate(String(bytes, Charsets.ISO_8859_1))
            }
        }
    }.getOrNull()

    /**
     * Other memories that look like the same thing as [memoryId]: a byte-identical media file, or (for
     * receipts) the same purchase per [ReceiptIdentity], such as the paper receipt and the emailed PDF.
     */
    suspend fun findDuplicates(memoryId: Long): List<DuplicateMatch> = withContext(ioDispatcher) {
        val target = getRecordsByIds(listOf(memoryId)).firstOrNull() ?: return@withContext emptyList()
        val matches = linkedMapOf<Long, DuplicateMatch>()
        target.derived.mediaSha256?.let { sha ->
            val ids = mutableListOf<Long>()
            dbHelper.readableDatabase.rawQuery(
                "SELECT memory_id FROM derived_enrichments WHERE media_sha256 = ? AND memory_id != ?",
                arrayOf(sha, memoryId.toString())
            ).use { c -> while (c.moveToNext()) ids += c.getLong(0) }
            getRecordsByIds(ids).forEach { matches[it.raw.id] = DuplicateMatch(it, DuplicateMatch.Reason.SAME_FILE) }
        }
        if (target.mediaType == MediaType.RECEIPT) {
            ReceiptIdentity.of(target.derived.ocrText, target.raw.capturedDate)?.let { identity ->
                listReceipts(null)
                    .filter { it.raw.id != memoryId && it.raw.id !in matches }
                    .filter { other ->
                        ReceiptIdentity.of(other.derived.ocrText, other.raw.capturedDate)?.matches(identity) == true
                    }
                    .forEach { matches[it.raw.id] = DuplicateMatch(it, DuplicateMatch.Reason.SAME_RECEIPT) }
            }
        }
        matches.values.toList()
    }

    override suspend fun listReceipts(spaceId: Long?): List<MemoryRecord> = withContext(ioDispatcher) {
        queryOrderedRecords(spaceId, receiptsOnly = true).filter { it.mediaType == MediaType.RECEIPT }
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
                db.delete(KistDatabaseHelper.FTS_TABLE, "docid = ?", idArg)
                db.delete("raw_memories", "id = ?", idArg)
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
            mediaManager.deleteMediaFile(current.raw.mediaRelPath)
            notifyChanged()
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
        if (updated > 0) notifyChanged()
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
            val nowIso = KistClock.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)

            val db = dbHelper.writableDatabase
            db.beginTransaction()
            try {
                affected.forEach { record ->
                    val tags = SpaceTagging.retag(record.derived.tags, record.mediaType, target, inbox)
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
                        rawText = ftsRawText(record.raw),
                        ocrText = record.derived.ocrText.orEmpty(),
                        summary = record.derived.summary.orEmpty(),
                        structuredFacts = record.derived.structuredFacts.orEmpty(),
                        tags = tags.joinToString(" "),
                        exifLocation = PlaceLabels.searchable(record).orEmpty()
                    )
                }
                // chat_space_scopes rows cascade with the Space.
                db.delete("spaces", "id = ?", arrayOf(spaceId.toString()))
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
            notifyChanged()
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
                stillPending && enrichTrackedLocked(id, runOcr = true, runLlm = false)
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
            enrichmentMutex.withLock { enrichTrackedLocked(id, runOcr = true, runLlm = false) }
        }
        runLlmPass(indexedIds)
        return indexedIds.size
    }

    private suspend fun runLlmPass(ids: List<Long>): Int {
        if (llmEnricher?.isAvailable != true) return 0
        var enriched = 0
        for (id in ids) {
            currentCoroutineContext().ensureActive()
            if (enrichmentMutex.withLock { enrichTrackedLocked(id, runOcr = false, runLlm = true) }) enriched++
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

    /**
     * Stream window: the newest [limit] memories, newest first. The Stream grows [limit] page by page
     * while scrolling, so a vault with thousands of memories never loads (or re-polls) all of them.
     */
    suspend fun listRecentMemories(limit: Int): List<MemoryRecord> = withContext(ioDispatcher) {
        queryOrderedRecords(spaceId = null, limit = limit.coerceAtLeast(1))
    }

    /** Every memory, newest first in Stream order, with all user overlays applied: the plain Markdown export. */
    suspend fun listAllMemories(): List<MemoryRecord> = withContext(ioDispatcher) { queryOrderedRecords(spaceId = null) }

    /** Memories with coordinates, newest first: the map's context dots while a search narrows the pins. */
    suspend fun listLocatedMemories(spaceId: Long? = null, knownPlaceId: Long? = null): List<MemoryRecord> =
        withContext(ioDispatcher) { queryOrderedRecords(spaceId, knownPlaceId = knownPlaceId, locatedOnly = true) }

    /**
     * Where memory [id] sits in the Stream order (0 = newest), or `null` when it is not listed. Lets the
     * Stream grow its window to reach a just-saved memory that sorts far down, e.g. an old photo.
     */
    suspend fun streamPositionOf(id: Long): Int? = withContext(ioDispatcher) {
        val db = dbHelper.readableDatabase
        val (date, time) = db.rawQuery(
            "SELECT $EFFECTIVE_DATE, $EFFECTIVE_TIME FROM raw_memories r " +
                "JOIN derived_enrichments d ON d.memory_id = r.id JOIN spaces s ON s.id = d.space_id " +
                "LEFT JOIN memory_user_dates ud ON ud.memory_id = r.id WHERE r.id = ?",
            arrayOf(id.toString())
        ).use { c -> if (c.moveToFirst()) c.getString(0) to c.getString(1) else return@withContext null }
        db.rawQuery(
            "SELECT COUNT(*) FROM raw_memories r " +
                "JOIN derived_enrichments d ON d.memory_id = r.id JOIN spaces s ON s.id = d.space_id " +
                "LEFT JOIN memory_user_dates ud ON ud.memory_id = r.id " +
                "WHERE $EFFECTIVE_DATE > ?1 OR ($EFFECTIVE_DATE = ?1 AND $EFFECTIVE_TIME > ?2) " +
                "OR ($EFFECTIVE_DATE = ?1 AND $EFFECTIVE_TIME = ?2 AND r.id > ?3)",
            arrayOf(date, time, id.toString())
        ).use { c -> c.moveToFirst(); c.getInt(0) }
    }

    /**
     * Stream / Vault listing: newest first, or hybrid-ranked for a [query]; narrowed by [filter]. Upcoming dates have
     * their own Vault view (DATES, see `EventAgenda`).
     */
    suspend fun listMemories(
        query: String = "",
        spaceId: Long? = null,
        filter: VaultFilter? = null,
        today: LocalDate = KistClock.today()
    ): List<MemoryRecord> = searchVault(query, spaceId, filter, today = today).records

    /**
     * Vault search: newest first without a query, otherwise hybrid FTS + vector ranking with a
     * [SearchRank] per hit so the UI can show the rank and why it matched.
     *
     * Browsing (no query) returns at most [limit] memories so a vault with thousands of entries is
     * read a page at a time; the SQL `LIMIT` applies directly unless a [filter] has to look at every row
     * first. Ranked hits are already capped by the FTS and vector candidate limits.
     */
    suspend fun searchVault(
        query: String = "",
        spaceId: Long? = null,
        filter: VaultFilter? = null,
        limit: Int? = null,
        today: LocalDate = KistClock.today(),
        mode: SearchMode = SearchMode.MIX,
        /** Only memories inside this known place (Home, Work, ...). */
        knownPlaceId: Long? = null
    ): VaultSearchResult = withContext(ioDispatcher) {
        val window = limit?.coerceAtLeast(1)
        if (query.isBlank()) {
            // Browsing: the database narrows to candidates (and pages when it can); the filter makes the final call.
            if (filter == null) {
                return@withContext VaultSearchResult(queryOrderedRecords(spaceId, window, knownPlaceId = knownPlaceId))
            }
            val candidates = queryOrderedRecords(spaceId, filter = filter, knownPlaceId = knownPlaceId)
            val filtered = applyVaultFilter(candidates, filter, today)
            return@withContext VaultSearchResult(if (window != null) filtered.take(window) else filtered)
        }
        if (knownPlaceId != null) {
            val inner = searchVault(query, spaceId, filter, null, today, mode, null)
            val kept = inner.records.filter { it.place?.knownPlaceId == knownPlaceId }
            return@withContext inner.copy(records = if (window != null) kept.take(window) else kept)
        }

        val (records, ranks) = rankedSearch(query, spaceId, mode)
        if (filter == null) return@withContext VaultSearchResult(records, ranks, rankedByRelevance = ranks.isNotEmpty())
        VaultSearchResult(
            records = applyVaultFilter(records, filter, today),
            ranks = ranks,
            rankedByRelevance = ranks.isNotEmpty()
        )
    }

    private fun applyVaultFilter(records: List<MemoryRecord>, filter: VaultFilter, today: LocalDate): List<MemoryRecord> {
        return records.filter { filter.matches(it, today) }
    }

    private suspend fun rankedSearch(
        query: String,
        spaceId: Long?,
        mode: SearchMode = SearchMode.MIX
    ): Pair<List<MemoryRecord>, Map<Long, SearchRank>> =
        withContext(ioDispatcher) {
            val trimmed = query.trim()
            val ftsIds = if (mode == SearchMode.MEANING) emptyList() else searchFtsIds(trimmed, spaceId, limit = 30)
            val queryVector = if (mode == SearchMode.WORDS) null else embedQueryCached(trimmed)
            val vecHits = queryVector?.let { scoreAllVectors(it, spaceId, limit = 30) }.orEmpty()
            val imageHits = queryVector?.let { scoreImageVectors(it, spaceId) }.orEmpty()
            val ranked = SearchRanking.rank(ftsIds, vecHits, imageHits = imageHits)
            if (ranked.isEmpty()) return@withContext emptyList<MemoryRecord>() to emptyMap()

            val byId = getRecordsByIds(ranked.map { it.first }).associateBy { it.raw.id }
            ranked.mapNotNull { byId[it.first] } to ranked.toMap()
        }

    /**
     * The query vector for [query], reused while the same model is warm. A cold model reports the fallback id, so
     * the first call after an eviction embeds again and the result is stored under the model that made it.
     */
    private suspend fun embedQueryCached(query: String): FloatArray {
        synchronized(queryVectorCache) { queryVectorCache["${embeddingEngine.modelId}|$query"] }?.let { return it }
        val vector = embeddingEngine.embedQuery(query)
        val key = "${embeddingEngine.modelId}|$query"
        synchronized(queryVectorCache) { queryVectorCache[key] = vector }
        return vector
    }

    private fun mediaBytes(): Long {
        val stamp = _changes.value
        mediaBytesCache?.let { (at, bytes) -> if (at == stamp) return bytes }
        return mediaManager.totalMediaBytes().also { mediaBytesCache = stamp to it }
    }

    suspend fun getVaultStats(): VaultStats = withContext(ioDispatcher) {
        val db = dbHelper.readableDatabase
        val count = db.rawQuery("SELECT COUNT(*) FROM raw_memories", null)
            .use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
        // Compare against the model vectors will carry once warm, not the one loaded right now: after an
        // app restart or idle eviction the real model is cold and [EmbeddingEngine.modelId] reports the
        // fallback, which made every vector look stale.
        val activeModelId = embeddingEngine.indexModelId
        val staleCount = staleVectorIds(activeModelId, embeddingEngine.supportsImages).size
        // Images whose derived model_id lacks the real OCR model: never read, or read only by the stub.
        // Files are excluded: most carry a text layer and never need OCR.
        val pendingImageOcrCount = db.rawQuery(
            """
            SELECT COUNT(*) FROM raw_memories r
            JOIN derived_enrichments d ON d.memory_id = r.id
            WHERE r.kind IN ('IMAGE', 'PHOTO', 'RECEIPT') AND r.media_rel_path IS NOT NULL
              AND d.model_id NOT LIKE ?
            """.trimIndent(),
            arrayOf("%${ModelCatalog.PADDLE_OCR_ID}%")
        ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
        val undetectedMediaCount = db.rawQuery(
            """
            SELECT COUNT(*) FROM raw_memories r
            JOIN derived_enrichments d ON d.memory_id = r.id
            WHERE r.kind != 'FACT' AND r.media_rel_path IS NOT NULL
              AND d.media_type IS NULL AND d.status != 'PENDING'
            """.trimIndent(),
            null
        ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
        val pendingLlmCount = db.rawQuery(
            "SELECT COUNT(*) FROM derived_enrichments WHERE status != ?",
            arrayOf(EnrichmentStatus.LLM_INDEXED.name)
        ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
        val failedCount = db.rawQuery("SELECT COUNT(*) FROM enrichment_failures", null)
            .use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
        VaultStats(
            memoryCount = count,
            totalSizeBytes = mediaManager.databaseBytes() + mediaBytes(),
            pipelineVersion = KistDatabaseHelper.PIPELINE_VERSION,
            vectorDimensions = embeddingEngine.dimensions,
            activeEmbeddingModelId = activeModelId,
            staleVectorCount = staleCount,
            pendingImageOcrCount = pendingImageOcrCount,
            undetectedMediaCount = undetectedMediaCount,
            pendingLlmEnrichmentCount = pendingLlmCount,
            failedCount = failedCount
        )
    }

    override suspend fun searchFtsIds(query: String, spaceId: Long?, limit: Int): List<Long> =
        withContext(ioDispatcher) {
            val tokens = QueryTokenizer.contentTerms(query, minLength = 2)
                .distinct()
                .take(8)
            if (tokens.isEmpty()) return@withContext emptyList()

            val ftsExpr = tokens.joinToString(" OR ") { "$it*" }
            // FTS4 has no ranking of its own, so a bare LIMIT returned the first rows SQLite found (the oldest
            // memories). Score every match from its matchinfo and keep the best; recency breaks ties.
            val sql = buildString {
                append("SELECT f.docid, matchinfo(${KistDatabaseHelper.FTS_TABLE}, 'pcnx') FROM ${KistDatabaseHelper.FTS_TABLE} f ")
                if (spaceId != null) append("JOIN derived_enrichments d ON d.memory_id = f.docid ")
                append("WHERE ${KistDatabaseHelper.FTS_TABLE} MATCH ? ")
                if (spaceId != null) append("AND d.space_id = ? ")
            }
            val args = if (spaceId != null) arrayOf(ftsExpr, spaceId.toString()) else arrayOf(ftsExpr)

            val scored = mutableListOf<Pair<Long, Double>>()
            runCatching {
                dbHelper.readableDatabase.rawQuery(sql, args).use { c ->
                    while (c.moveToNext()) {
                        scored += c.getLong(0) to FtsRanker.score(FtsRanker.decode(c.getBlob(1)), FTS_COLUMN_WEIGHTS)
                    }
                }
            }
            scored.sortedWith(compareByDescending<Pair<Long, Double>> { it.second }.thenByDescending { it.first })
                .take(limit)
                .map { it.first }
        }

    override suspend fun scoreAllVectors(
        queryVector: FloatArray,
        spaceId: Long?,
        limit: Int
    ): List<RankedHit> = scoreVectors(embeddingEngine.modelId, VectorKind.TEXT, queryVector, spaceId, limit)

    override suspend fun scoreImageVectors(queryVector: FloatArray, spaceId: Long?): List<RankedHit> {
        if (!embeddingEngine.supportsImages) return emptyList()
        val hits = scoreVectors(embeddingEngine.modelId, VectorKind.IMAGE, queryVector, spaceId, PhotoHitFilter.MAX_HITS * 4)
        return PhotoHitFilter.keep(hits)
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

    /**
     * [receiptsOnly] narrows in SQL to rows that can be receipts (detected, picked by the user, or an old RECEIPT
     * kind); callers still apply [MediaType.effective], which also honours "keep as plain note".
     */
    private fun queryOrderedRecords(
        spaceId: Long?,
        limit: Int? = null,
        receiptsOnly: Boolean = false,
        filter: VaultFilter? = null,
        knownPlaceId: Long? = null,
        locatedOnly: Boolean = false
    ): List<MemoryRecord> {
        val args = mutableListOf<String>()
        val where = mutableListOf<String>()
        if (spaceId != null) {
            where += "d.space_id = ?"
            args += spaceId.toString()
        }
        if (receiptsOnly) where += typeCandidates(MediaType.RECEIPT)
        filter?.let { where += filterCandidates(it) }
        if (knownPlaceId != null) {
            where += "p.known_place_id = ?"
            args += knownPlaceId.toString()
        }
        if (locatedOnly) where += "loc.latitude IS NOT NULL"
        val whereSql = if (where.isNotEmpty()) " WHERE ${where.joinToString(" AND ")} " else ""
        val sql = buildString {
            append(BASE_RECORD_SELECT)
            if (limit == null) {
                append(whereSql)
            } else {
                // A day the user picked sorts by an expression the index cannot serve; picking the window's ids first
                // keeps SQLite from reading every row's OCR text into the sorter just to keep the newest [limit].
                append(" WHERE r.id IN (SELECT r.id FROM raw_memories r $ORDER_JOINS $whereSql $STREAM_ORDER LIMIT $limit)")
            }
            append(" $STREAM_ORDER")
        }
        val list = mutableListOf<MemoryRecord>()
        dbHelper.readableDatabase.rawQuery(sql, args.toTypedArray().ifEmpty { null }).use { c ->
            while (c.moveToNext()) list += readRecord(c)
        }
        return list
    }

    /**
     * SQL that keeps every row [filter] could match (a superset), so a filtered Vault reads only candidates instead
     * of the whole archive; [VaultFilter.matches] still decides, which keeps "keep as plain note" and the kind
     * fallbacks of [MediaType.effective] in one place.
     */
    private fun filterCandidates(filter: VaultFilter): String = when (filter) {
        // Only notes can end up without a type (see MediaType.resolve).
        VaultFilter.NOTES -> "r.kind = '${MemoryKind.FACT.name}'"
        VaultFilter.PHOTOS -> typeCandidates(MediaType.PHOTO)
        VaultFilter.SCREENSHOTS -> typeCandidates(MediaType.SCREENSHOT)
        VaultFilter.RECEIPTS -> typeCandidates(MediaType.RECEIPT)
        VaultFilter.TICKETS -> typeCandidates(MediaType.TICKET)
        VaultFilter.RECIPES -> typeCandidates(MediaType.RECIPE)
        VaultFilter.DOCUMENTS -> typeCandidates(MediaType.DOCUMENT)
    }

    /** Rows whose effective type can be [type]: the user's pick, the detected type, or a kind that defaults to it. */
    private fun typeCandidates(type: MediaType): String {
        val defaultKinds = MemoryKind.entries.filter { MediaType.resolve(it, null) == type }
        val byKind = if (defaultKinds.isEmpty()) "" else
            " OR r.kind IN (${defaultKinds.joinToString(",") { "'${it.name}'" }})"
        return "(ut.media_type = '${type.name}' OR d.media_type = '${type.name}'$byKind)"
    }

    /** `NONE` = "not an event"; `EVENT` with a token = the user's date; anything unreadable = no overlay. */
    private fun readUserEvent(status: String?, token: String?): UserEvent? = when (status) {
        USER_EVENT_NONE -> UserEvent(null)
        USER_EVENT_SET -> token?.let { EventDate.parse(it) }?.let { UserEvent(it) }
        else -> null
    }

    private fun readRecord(c: Cursor): MemoryRecord {
        val id = c.getLong(0)
        val kind = runCatching { MemoryKind.valueOf(c.getString(1)) }.getOrDefault(MemoryKind.FACT)
        // ADR 0022: a day the user picked replaces the saved day everywhere; the saved one stays in originalDate.
        val redated = !c.isNull(38)
        val raw = RawMemory(
            id = id,
            code = EuropeanFormat.formatMemoryCode(id),
            kind = kind,
            rawText = c.getString(2),
            mediaRelPath = c.getString(3),
            capturedAtIso = c.getString(4),
            capturedDate = if (redated) c.getString(38) else c.getString(5),
            capturedTime = if (redated) c.getString(39) else c.getString(6),
            originalDate = if (redated) c.getString(5) else null,
            originalTime = if (redated) c.getString(6) else null,
            mediaModifiedIso = c.getString(40),
            userEvent = readUserEvent(c.getString(44), c.getString(45)),
            exifLocation = c.getString(7),
            editedText = c.getString(22),
            editedAtIso = c.getString(23),
            mediaName = c.getString(25),
            userMediaType = MediaType.fromName(c.getString(28)),
            userKeepsNote = c.getString(28) == MediaType.USER_TYPE_NOTE
        )
        val location = if (c.isNull(29) || c.isNull(30)) {
            null
        } else {
            MemoryLocation(
                latitude = c.getDouble(29),
                longitude = c.getDouble(30),
                accuracyMeters = if (c.isNull(31)) null else c.getDouble(31),
                source = LocationSource.fromName(c.getString(32)) ?: LocationSource.EXIF
            )
        }
        val place = if (c.isNull(33)) {
            null
        } else {
            MemoryPlace(
                offlineLabel = c.getString(34),
                geocoderLabel = c.getString(35),
                knownPlaceId = if (c.isNull(36)) null else c.getLong(36),
                knownPlaceName = c.getString(37)
            )
        }
        val tags = parseTagsJson(c.getString(13))
        val status = runCatching { EnrichmentStatus.valueOf(c.getString(16)) }.getOrDefault(EnrichmentStatus.PENDING)
        val derived = DerivedEnrichment(
            memoryId = id,
            spaceId = c.getLong(8),
            isSpaceUserLocked = c.getInt(9) != 0,
            ocrText = c.getString(10),
            // Rows written before the caption-paraphrase check can hold a reworded copy of the caption.
            summary = c.getString(11)?.let { if (status == EnrichmentStatus.LLM_INDEXED) AiSummaryText.collapse(it) else it },
            structuredFacts = c.getString(12),
            tags = tags,
            pipelineVersion = c.getInt(14),
            modelId = c.getString(15),
            status = status,
            mediaType = MediaType.fromName(c.getString(24)),
            mediaSha256 = c.getString(26),
            eventDates = parseTagsJson(c.getString(27)).mapNotNull { EventDate.parse(it) },
            failure = EnrichmentStage.fromName(c.getString(41))?.let { stage ->
                EnrichmentFailure(stage = stage, reason = c.getString(42).orEmpty(), failedAtIso = c.getString(43).orEmpty())
            }
        )
        val space = Space(
            id = c.getLong(17),
            code = c.getString(18),
            name = c.getString(19),
            description = c.getString(20),
            colorHex = c.getLong(21)
        )
        return MemoryRecord(raw = raw, derived = derived, space = space, location = location, place = place)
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
        // docid = memory_id (schema v7): a docid lookup, not a scan of the whole full-text table.
        db.delete(KistDatabaseHelper.FTS_TABLE, "docid = ?", arrayOf(memoryId.toString()))
        db.insertOrThrow(KistDatabaseHelper.FTS_TABLE, null, ContentValues().apply {
            put("docid", memoryId)
            put("memory_id", memoryId)
            put("raw_text", rawText)
            put("ocr_text", ocrText)
            put("summary", summary)
            put("structured_facts", structuredFacts)
            put("tags", tags)
            put("exif_location", exifLocation)
        })
    }


    /**
     * FTS `raw_text`: the effective text plus the original file name, so `factuur coolblue` finds the PDF. Markdown
     * symbols are dropped first ([MemoryMarkdown.toPlainText]) so `**` or `#` never reach the index.
     */
    private fun ftsRawText(raw: RawMemory): String =
        listOfNotNull(MemoryMarkdown.toPlainText(raw.text), raw.mediaName).joinToString(" ")

    /** Photo captions lead; the LLM summary follows when it adds information beyond the caption. */
    private fun aiSummary(llm: MemoryLlmEnrichment): String? = AiSummaryText.join(llm.caption, llm.summary)

    /** Keeps the OCR model ID from an earlier pass when a later LLM-only pass rewrites `model_id`. */
    private fun previousOcrModelId(modelId: String): String? =
        modelId.split(MODEL_ID_SEPARATOR).getOrNull(1)?.takeIf { it.startsWith(OCR_MODEL_PREFIX) }

    private fun buildSummary(rawText: String, ocrText: String?): String = when {
        ocrText.isNullOrBlank() -> rawText
        CapturePlaceholders.isPlaceholder(rawText) -> "OCR: ${ocrText.replace('\n', ' ').take(120)}"
        else -> "$rawText · OCR: ${ocrText.take(80)}"
    }

    companion object {
        private const val MODEL_ID_SEPARATOR = " + "
        private val IMAGE_KINDS = setOf(MemoryKind.IMAGE, MemoryKind.PHOTO, MemoryKind.RECEIPT)
        private val IMAGE_KINDS_SQL = IMAGE_KINDS.joinToString(",") { "'${it.name}'" }
        private const val MIN_VECTOR_SIMILARITY = 0.05f
        private const val QUERY_VECTOR_CACHE_SIZE = 16
        private const val OCR_MODEL_PREFIX = "paddleocr"
        private const val MAX_FAILURE_REASON = 160

        /**
         * [FtsRanker] weight per `memory_fts` column: memory_id (not indexed), raw_text, ocr_text, summary,
         * structured_facts, tags, exif_location. What the user wrote counts most; long OCR text least.
         */
        private val FTS_COLUMN_WEIGHTS = doubleArrayOf(0.0, 2.0, 0.8, 1.0, 1.0, 1.5, 1.0)
        /** The day a memory shows: the user's pick (ADR 0022), otherwise the day it was saved. */
        private const val USER_EVENT_NONE = "NONE"
        private const val USER_EVENT_SET = "EVENT"
        private const val EFFECTIVE_DATE = "COALESCE(ud.captured_date, r.captured_date)"
        private const val EFFECTIVE_TIME = "COALESCE(ud.captured_time, r.captured_time)"

        /** Stream / Vault order; [streamPositionOf] counts with the same order. */
        private const val STREAM_ORDER = "ORDER BY $EFFECTIVE_DATE DESC, $EFFECTIVE_TIME DESC, r.id DESC"

        /** Every table a [queryOrderedRecords] filter or the order may name, without the wide columns. */
        private val ORDER_JOINS = """
            JOIN derived_enrichments d ON d.memory_id = r.id
            JOIN spaces s ON s.id = d.space_id
            LEFT JOIN memory_locations loc ON loc.memory_id = r.id
            LEFT JOIN memory_places p ON p.memory_id = r.id
            LEFT JOIN memory_user_types ut ON ut.memory_id = r.id
            LEFT JOIN memory_user_dates ud ON ud.memory_id = r.id
        """.trimIndent().replace('\n', ' ')

        private val BASE_RECORD_SELECT = """
            SELECT
                r.id, r.kind, r.raw_text, r.media_rel_path,
                r.captured_at_iso, r.captured_date, r.captured_time, r.exif_location,
                d.space_id, d.space_user_locked, d.ocr_text, d.summary, d.structured_facts,
                d.tags_json, d.pipeline_version, d.model_id, d.status,
                s.id, s.code, s.name, s.description, s.color_hex,
                e.edited_text, e.edited_at_iso,
                d.media_type, r.media_name,
                d.media_sha256, d.event_dates, ut.media_type,
                loc.latitude, loc.longitude, loc.accuracy_m, loc.source,
                p.memory_id, p.offline_label, p.geocoder_label, p.known_place_id, kp.name,
                ud.captured_date, ud.captured_time, r.media_modified_iso,
                f.stage, f.reason, f.failed_at_iso,
                ue.status, ue.event_token
            FROM raw_memories r
            JOIN derived_enrichments d ON d.memory_id = r.id
            JOIN spaces s ON s.id = d.space_id
            LEFT JOIN memory_user_edits e ON e.memory_id = r.id
            LEFT JOIN memory_user_types ut ON ut.memory_id = r.id
            LEFT JOIN memory_locations loc ON loc.memory_id = r.id
            LEFT JOIN memory_places p ON p.memory_id = r.id
            LEFT JOIN known_places kp ON kp.id = p.known_place_id
            LEFT JOIN memory_user_dates ud ON ud.memory_id = r.id
            LEFT JOIN enrichment_failures f ON f.memory_id = r.id
            LEFT JOIN memory_user_events ue ON ue.memory_id = r.id
        """.trimIndent()
    }
}
