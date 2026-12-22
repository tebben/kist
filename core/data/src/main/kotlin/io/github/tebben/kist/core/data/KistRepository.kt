package io.github.tebben.kist.core.data

import io.github.tebben.kist.core.model.KistClock
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import io.github.tebben.kist.core.engine.AiSummaryText
import io.github.tebben.kist.core.engine.EmbeddingDocument
import io.github.tebben.kist.core.engine.EmbeddingEngine
import io.github.tebben.kist.core.engine.DateSuggester
import io.github.tebben.kist.core.engine.EventDateExtractor
import io.github.tebben.kist.core.engine.PdfDates
import io.github.tebben.kist.core.engine.MatchedFile
import io.github.tebben.kist.core.engine.MediaTypeDetector
import io.github.tebben.kist.core.engine.MemoryReceipts
import io.github.tebben.kist.core.engine.InboxDefaultSpaceClassifier
import io.github.tebben.kist.core.engine.LinkReason
import io.github.tebben.kist.core.engine.LinkSuggester
import io.github.tebben.kist.core.engine.LlmEnrichmentInput
import io.github.tebben.kist.core.engine.LlmEnrichmentOutcome
import io.github.tebben.kist.core.engine.MemoryLlmEnricher
import io.github.tebben.kist.core.engine.MemoryLlmEnrichment
import io.github.tebben.kist.core.engine.MemorySearchSource
import io.github.tebben.kist.core.engine.ModelCatalog
import io.github.tebben.kist.core.engine.NearbyMatch
import io.github.tebben.kist.core.engine.NearbyPlaceSearch
import io.github.tebben.kist.core.engine.OfflinePlaceIndex
import io.github.tebben.kist.core.engine.OcrEngine
import io.github.tebben.kist.core.engine.ReceiptIdentity
import io.github.tebben.kist.core.engine.SpaceClassifier
import io.github.tebben.kist.core.engine.SpaceTagging
import io.github.tebben.kist.core.model.CapturePlaceholders
import io.github.tebben.kist.core.model.DateSuggestion
import io.github.tebben.kist.core.model.DefaultSpaces
import io.github.tebben.kist.core.model.DuplicateMatch
import io.github.tebben.kist.core.model.EnrichmentStage
import io.github.tebben.kist.core.model.EnrichmentStatus
import io.github.tebben.kist.core.model.EventDate
import io.github.tebben.kist.core.model.GeoMath
import io.github.tebben.kist.core.model.KnownPlace
import io.github.tebben.kist.core.model.LocationSource
import io.github.tebben.kist.core.model.MemoryLocation
import io.github.tebben.kist.core.model.MemoryPlace
import io.github.tebben.kist.core.model.PlaceLabels
import io.github.tebben.kist.core.model.PlaceStats
import io.github.tebben.kist.core.model.PlaceSuggester
import io.github.tebben.kist.core.model.PlaceSuggestion
import io.github.tebben.kist.core.model.MediaType
import io.github.tebben.kist.core.model.FileReading
import io.github.tebben.kist.core.model.MemoryFile
import io.github.tebben.kist.core.model.MemoryKind
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.core.model.RankedHit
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
import java.time.format.DateTimeFormatter

/** What a capture came to: the saved memory (`null` when nothing was) and how many of its files were left out. */
data class CaptureResult(val record: MemoryRecord?, val missedFiles: Int)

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

    /**
     * One enrichment pass at a time (OCR, embeddings, the local model): models load once and a multi-second VLM
     * pass never runs twice for one memory. Held for seconds. Taken before [writeLock], never inside it.
     */
    private val passLock = Mutex()

    /**
     * Every write to a memory's rows: the user's edits and deletes, Space and place changes, and each pass's
     * commit. Held only for database work, never across a model call, so an edit or a delete never waits for a
     * running AI pass, and a pass sees the user's latest writes when it commits (see [enrichMemoryLocked]).
     */
    private val writeLock = Mutex()

    private val _changes = MutableStateFlow(0L)

    /**
     * Bumped after every committed write (capture, enrichment, edit, delete, Space change), from any caller in
     * the app process: UI, Share Sheet or the WorkManager workers. Screens collect it instead of polling.
     */
    val changes: StateFlow<Long> = _changes.asStateFlow()

    private fun notifyChanged() {
        _changes.update { it + 1 }
    }

    private val _inProgress = MutableStateFlow<Map<Long, EnrichmentStage>>(emptyMap())

    /**
     * Memories being read ([EnrichmentStage.INDEX]) or described by the local AI ([EnrichmentStage.AI]) right now,
     * whoever started it: capture, the Share Sheet, a WorkManager worker, an edit or a re-index. The stored status only
     * says whether the first read has happened, so this is the one place that knows a memory is still being worked on.
     */
    val inProgress: StateFlow<Map<Long, EnrichmentStage>> = _inProgress.asStateFlow()

    /** Media folder size, walked again only after a write ([changes] moved on); every refresh used to `stat()` it. */
    @Volatile
    private var mediaBytesCache: Pair<Long, Long>? = null
    private val placeStore = PlaceStore(dbHelper)
    private val mediaTextReader = MediaTextReader(ocrEngine, context.cacheDir)
    private val fileStore = MemoryFileStore(dbHelper)
    private val recordReader = MemoryRecordReader(dbHelper, fileStore)
    private val fileReader = MemoryFileReader(mediaManager, mediaTextReader, fileStore)
    private val importer = AttachmentImporter(mediaManager)
    private val fileEditor = MemoryFileEditor(dbHelper, fileStore, placeStore, importer)
    private val regrouper = MemoryRegrouper(dbHelper, fileStore, placeStore)
    private val vectors = VectorStore(dbHelper, embeddingEngine) { _changes.value }
    private val failures = EnrichmentFailureStore(dbHelper)
    private val links = MemoryLinkStore(dbHelper)

    /** [captureMemory] for a note, or a note with one photo or file. */
    suspend fun captureQuickMemory(
        rawText: String,
        mediaUri: Uri? = null,
        spaceHintId: Long? = null,
        scheduleAsyncEnrichment: Boolean = true,
        deviceLocation: MemoryLocation? = null
    ): MemoryRecord? =
        captureMemory(rawText, listOfNotNull(mediaUri), spaceHintId, scheduleAsyncEnrichment, deviceLocation).record

    /**
     * Instant capture (< 100 ms for a note or one photo): persists raw data and initial search entry, then queues
     * enrichment.
     *
     * With [mediaUris] the kind is decided here, never by the user: images become [MemoryKind.IMAGE], small
     * PDF / text / Markdown files [MemoryKind.FILE], and the first one decides what the memory is (ADR 0030). A file
     * that is unsupported or cannot be copied, or is past [MemoryFile.MAX_PER_MEMORY], is left out and counted. When
     * none could be saved, nothing is, text or not: the caller still has both and tells the user.
     */
    suspend fun captureMemory(
        rawText: String,
        mediaUris: List<Uri>,
        spaceHintId: Long? = null,
        scheduleAsyncEnrichment: Boolean = true,
        /** The phone's own location for an in-app note or camera shot; GPS tags in the files take precedence. */
        deviceLocation: MemoryLocation? = null
    ): CaptureResult = withContext(ioDispatcher) {
        val files = importer.import(mediaUris.take(MemoryFile.MAX_PER_MEMORY))
        val missed = mediaUris.size - files.size
        if (files.isEmpty() && (mediaUris.isNotEmpty() || rawText.isBlank())) return@withContext CaptureResult(null, missed)
        val memoryId = try {
            insertCapture(rawText, files, spaceHintId, deviceLocation)
        } catch (e: Exception) {
            importer.discard(files)
            throw e
        }
        notifyChanged()
        if (scheduleAsyncEnrichment) {
            EnrichmentWorker.enqueue(context)
        }
        CaptureResult(getRecordsByIds(listOf(memoryId)).first(), missed)
    }

    /** Stores the memory, its files and its first search entry in one transaction. Returns its id. */
    private suspend fun insertCapture(
        rawText: String,
        files: List<MemoryFile>,
        spaceHintId: Long?,
        deviceLocation: MemoryLocation?
    ): Long {
        val first = files.firstOrNull()
        val kind = first?.kind ?: MemoryKind.FACT
        // A group of photos is filed under the moment it started, at the first place one of them knows.
        val takenAt = files.mapNotNull { it.takenAtIso }.minOrNull()
        val placed = files.firstOrNull { it.latitude != null && it.longitude != null }
        val exifLat = placed?.latitude
        val exifLon = placed?.longitude
        val locationLabel = if (exifLat != null && exifLon != null) GeoMath.formatCoordinates(exifLat, exifLon) else null

        val now = KistClock.now()
        val capturedDate = takenAt?.take(10) ?: now.toLocalDate().toString()
        val capturedTime = takenAt?.substring(11, 16) ?: now.format(DateTimeFormatter.ofPattern("HH:mm"))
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
        return try {
            val rawValues = ContentValues().apply {
                put("kind", kind.name)
                put("raw_text", cleanText)
                put("media_rel_path", first?.relPath)
                put("captured_at_iso", capturedAtIso)
                put("captured_date", capturedDate)
                put("captured_time", capturedTime)
                put("exif_location", locationLabel)
                put("media_name", first?.name)
                put("media_modified_iso", first?.modifiedIso)
            }
            val insertedId = db.insertOrThrow("raw_memories", null, rawValues)
            files.forEach { fileStore.insert(db, insertedId, it) }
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

            FtsIndex.upsertRow(
                db = db,
                memoryId = insertedId,
                rawText = FtsIndex.rawText(cleanText, files.mapNotNull { it.name }.distinct().joinToString(" ").ifEmpty { null }),
                ocrText = "",
                summary = "",
                structuredFacts = "",
                tags = initialTags.joinToString(" "),
                exifLocation = locationLabel.orEmpty()
            )

            db.setTransactionSuccessful()
            insertedId
        } finally {
            db.endTransaction()
        }
    }

    /** Fast pass: OCR + image-type detection + embeddings + FTS for one memory without touching `raw_memories`. */
    suspend fun enrichMemory(memoryId: Long): Boolean = withContext(ioDispatcher) {
        passLock.withLock {
            enrichTrackedLocked(memoryId, runOcr = true, runLlm = false)
        }
    }

    /**
     * Slow pass: local LLM/VLM caption, summary, tags, and Space routing for one already-indexed memory.
     * Returns `false` when no real model is installed/loaded or the model produced nothing usable.
     */
    suspend fun enrichMemoryWithLlm(memoryId: Long): Boolean = withContext(ioDispatcher) {
        if (llmEnricher?.isAvailable != true) return@withContext false
        passLock.withLock {
            enrichTrackedLocked(memoryId, runOcr = false, runLlm = true)
        }
    }

    /**
     * The memory's RE-INDEX key: reads its image or file again (OCR / text, type, facts, dates, search vectors) and,
     * when a local model is installed, runs the AI pass right away whatever the queue mode, since the user asked.
     * The user's text, type, day and locked Space are overlays and stay as they are. Returns the record as now stored.
     */
    suspend fun reindexMemory(memoryId: Long): MemoryRecord? = withContext(ioDispatcher) {
        passLock.withLock { enrichTrackedLocked(memoryId, runOcr = true, runLlm = false) }
        if (llmEnricher?.isAvailable == true) {
            passLock.withLock { enrichTrackedLocked(memoryId, runOcr = false, runLlm = true) }
        }
        getRecordsByIds(listOf(memoryId)).firstOrNull()
    }

    /** The retry key in Settings: [reindexMemory] for every memory with a recorded failure. Returns how many. */
    suspend fun retryFailedMemories(): Int = withContext(ioDispatcher) {
        enrichInPasses(failures.failedIds())
    }

    /**
     * [enrichMemoryLocked] (caller holds [passLock]) that records a failure instead of throwing, so one broken memory neither stops a batch nor
     * makes WorkManager retry the whole queue forever. A memory whose first read fails leaves `PENDING` for `FAILED`
     * (it would otherwise show READING… for good); one that was already indexed keeps what it had.
     */
    private suspend fun enrichTrackedLocked(memoryId: Long, runOcr: Boolean, runLlm: Boolean): Boolean {
        val stage = if (runLlm && !runOcr) EnrichmentStage.AI else EnrichmentStage.INDEX
        _inProgress.update { it + (memoryId to stage) }
        return try {
            enrichFailSafeLocked(memoryId, runOcr, runLlm, stage)
        } finally {
            _inProgress.update { it - memoryId }
        }
    }

    private suspend fun enrichFailSafeLocked(memoryId: Long, runOcr: Boolean, runLlm: Boolean, stage: EnrichmentStage): Boolean = try {
        enrichMemoryLocked(memoryId, runOcr, runLlm)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        failures.record(memoryId, stage, EnrichmentFailureStore.reasonOf(e))
        if (stage == EnrichmentStage.INDEX) writeLock.withLock {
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

    /**
     * Rebuilds derived rows for [memoryId]. Batch callers run an OCR pass over every item before an LLM
     * pass ([runOcr] / [runLlm]) so heavy-tier OCR and multi-gigabyte VLM weights are swapped once per
     * batch instead of once per image. A pass with [runOcr] = false reuses the stored `ocr_text`.
     *
     * Every image is OCR'd and every file's text is read ([MemoryFileReader]); that text is indexed and, with
     * cheap file signals, decides the detected [MediaType], which picks receipt fact extraction, the type tag,
     * and the Gemma caption prompt. With several files the first one's type is the memory's, and the AI describes the
     * photos one by one before it sums the memory up (ADR 0030).
     *
     * The caller holds [passLock]. The models run without [writeLock], so the user can edit or delete the memory
     * meanwhile; the commit takes it and reads the memory again first. Deleted, or its text or
     * type changed: the result is dropped (that edit runs its own pass). A Space, day or place set meanwhile is kept.
     */
    private suspend fun enrichMemoryLocked(memoryId: Long, runOcr: Boolean, runLlm: Boolean): Boolean {
        val current = writeLock.withLock {
            getRecordsByIds(listOf(memoryId)).firstOrNull()?.let { resolvePlaceLocked(it) }
        } ?: return false
        // Known places (Home, Work) and bare coordinates stay out of every index and model prompt; see PlaceLabels.
        val placeText = PlaceLabels.searchable(current)
        val llmOnly = runLlm && !runOcr
        // Capture UI and EnrichmentWorker may race; never spend multi-second VLM time twice.
        if (llmOnly && current.derived.status == EnrichmentStatus.LLM_INDEXED) return false
        val raw = current.raw
        val reading = fileReader.read(current, runOcr, ::saveReading)
        val ocrText = if (current.files.isEmpty()) current.derived.ocrText else reading.text

        val detectedType = if (raw.kind == MemoryKind.FACT) MediaTypeDetector.detectNote(raw.text) else reading.mediaType
        // A type the user picked in the Inspector (or "keep as plain note") always wins over detection.
        val mediaType = MediaType.effective(raw, detectedType)
        val isReceipt = mediaType == MediaType.RECEIPT
        val mediaSha256 = if (current.files.isEmpty()) current.derived.mediaSha256 else reading.files.first().reading?.sha256
        val eventDates = EventDateExtractor.extract(listOfNotNull(raw.text, ocrText).joinToString("\n"))

        // Only receipts have real facts (store, total, date, serials parsed from the OCR). Anything else would just
        // be a cut-off copy of the note or OCR text, which the index and Ask already have in full.
        val structuredFacts = if (isReceipt) {
            MemoryReceipts.structuredFacts(current.copy(files = reading.files, derived = current.derived.copy(ocrText = ocrText, mediaSha256 = mediaSha256)))
        } else {
            null
        }

        val spaces = listSpaces()
        val inboxId = resolveInboxId(spaces)
        val isLocked = current.derived.isSpaceUserLocked
        val described = if (runLlm) {
            describeLocked(
                reading.files,
                LlmEnrichmentInput(
                    kind = raw.kind,
                    rawText = raw.text,
                    capturedDate = raw.capturedDate,
                    ocrText = ocrText,
                    structuredFacts = structuredFacts,
                    exifLocation = placeText,
                    imagePath = null,
                    candidateSpaces = if (isLocked) emptyList() else spaces.filter { it.id != inboxId },
                    mediaType = mediaType,
                    fileName = current.fileNames
                )
            )
        } else {
            null
        }
        val llmOutcome = described?.outcome
        val files = described?.files ?: reading.files
        val photoCaptions = if (files.size > 1) files.mapNotNull { it.reading?.caption } else emptyList()
        val llm = (llmOutcome as? LlmEnrichmentOutcome.Enriched)?.enrichment
        if (llmOutcome is LlmEnrichmentOutcome.Failed) {
            failures.record(memoryId, EnrichmentStage.AI, llmOutcome.reason)
            notifyChanged()
        }
        // An LLM-only pass that produced nothing would just rewrite identical deterministic rows.
        if (llmOnly && llm == null) return false

        val combinedText = (listOfNotNull(raw.text, current.fileNames, ocrText, llm?.caption) + photoCaptions + listOfNotNull(placeText))
            .joinToString(" ")
        val llmSpaceId = llm?.spaceCode?.let { code -> spaces.firstOrNull { it.code == code }?.id }
        val routedSpaceId = when {
            isLocked -> current.derived.spaceId
            llmSpaceId != null -> llmSpaceId
            else -> spaceClassifier.classifySpaceId(combinedText, mediaType, spaces, inboxId)
        }
        val routedTags = (SpaceTagging.structuralTags(mediaType, spaces.firstOrNull { it.id == routedSpaceId }) + llm?.tags.orEmpty()).distinct()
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
                fileName = current.fileNames,
                caption = llm?.caption ?: joinCaptions(photoCaptions),
                aiSummary = llm?.summary,
                receiptFacts = structuredFacts,
                tags = routedTags,
                location = placeText,
                ocrText = ocrText
            )
        )
        val vector = embeddingEngine.embedDocumentTagged(vectorInput)
        val vectorModelId = vector.modelId
        val derivedModelId = ModelIds.join(vectorModelId, reading.ocrModelId, llm?.modelId)
        // ADR 0016: a model that reads images also embeds the photo itself, once per model (the pixels never
        // change, so an AI-only pass only fills a gap). The vector names the model that actually produced it.
        val freshImages = runOcr && current.derived.status != EnrichmentStatus.PENDING
        val imageVectors = imageVectorsOf(memoryId, files, onlyMissing = !freshImages)
        val imageModelId = embeddingEngine.indexModelId

        var placeMoved = false
        val written = writeLock.withLock {
            commitPassLocked(memoryId, current) { latest ->
                // A Space the user picked while the models ran wins over the routed one.
                val userSpace = latest.derived.isSpaceUserLocked
                // Nor can it be routed to a Space deleted meanwhile.
                val spaceId = if (userSpace || recordReader.spaces().none { it.id == routedSpaceId }) latest.derived.spaceId else routedSpaceId
                val placeNow = PlaceLabels.searchable(latest)
                placeMoved = placeNow != placeText
                val tags = if (spaceId == routedSpaceId) {
                    routedTags
                } else {
                    val spacesNow = recordReader.spaces()
                    SpaceTagging.retag(routedTags, mediaType, spacesNow.firstOrNull { it.id == routedSpaceId }, spacesNow.firstOrNull { it.id == spaceId })
                }
                val nowIso = KistClock.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)
                val db = dbHelper.writableDatabase
                db.beginTransaction()
                try {
                    val derivedValues = ContentValues().apply {
                        put("memory_id", memoryId)
                        put("space_id", spaceId)
                        put("space_user_locked", if (userSpace) 1 else 0)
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

                    vectors.write(db, memoryId, vectorModelId, VectorKind.TEXT, vector.values)
                    // Kept with the photo too: when the memory later gets more files, it needs no second description.
                    files.singleOrNull()?.let { file ->
                        llm?.caption?.let { fileStore.writeReading(db, file.id, (file.reading ?: FileReading()).copy(caption = it)) }
                    }
                    imageVectors.forEach { (fileId, values) -> vectors.write(db, memoryId, imageModelId, VectorKind.IMAGE, values, fileId) }

                    FtsIndex.upsertRow(
                        db = db,
                        memoryId = memoryId,
                        rawText = FtsIndex.rawText(raw.text, current.fileNames),
                        ocrText = ocrText.orEmpty(),
                        summary = FtsIndex.summaryText(summary, photoCaptions),
                        structuredFacts = structuredFacts.orEmpty(),
                        tags = tags.joinToString(" "),
                        exifLocation = placeNow.orEmpty()
                    )
                    failures.clear(db, memoryId, listOfNotNull(EnrichmentStage.INDEX.takeIf { runOcr && reading.failure == null }, EnrichmentStage.AI.takeIf { llm != null }))
                    db.setTransactionSuccessful()
                } finally {
                    db.endTransaction()
                }
            }
        }
        if (written) {
            reading.failure?.let {
                failures.record(memoryId, EnrichmentStage.INDEX, it)
                notifyChanged()
            }
            described?.photoFailure?.let {
                failures.record(memoryId, EnrichmentStage.AI, it)
                notifyChanged()
            }
            // The place it was read with changed while the models ran; the words are right, the vector is not yet.
            if (placeMoved) reindexPlaceVector(memoryId)
        }
        return written
    }

    /** What the AI said about a memory: [outcome] for the whole, [files] with a description per photo. */
    private class AiPass(val outcome: LlmEnrichmentOutcome?, val files: List<MemoryFile>, val photoFailure: String? = null)

    /**
     * One photo is described in a single pass. With several files each photo is described on its own first (and kept,
     * so an interrupted pass goes on where it was), then one text pass sums up the note, the descriptions and the text.
     */
    private suspend fun describeLocked(files: List<MemoryFile>, input: LlmEnrichmentInput): AiPass {
        val enricher = llmEnricher ?: return AiPass(null, files)
        if (files.size < 2) {
            val file = files.firstOrNull()
            val image = file?.takeIf { it.isImage }?.let { mediaManager.resolveMediaFile(it.relPath) }
            return AiPass(enricher.enrichOutcome(input.copy(imagePath = image?.absolutePath)), files)
        }
        val photos = fileReader.describe(files, input, enricher, ::saveReading)
        if (photos.isUnavailable) return AiPass(LlmEnrichmentOutcome.Unavailable, photos.files)
        // Text on a plain photo is mostly noise from signs and labels, as in the single-photo prompt.
        val text = MemoryFile.mergeTexts(photos.files.map { file -> file.reading?.takeIf { it.mediaType != MediaType.PHOTO }?.ocrText })
        val group = input.copy(ocrText = text, photoCaptions = photos.files.mapNotNull { it.reading?.caption })
        return AiPass(enricher.enrichOutcome(group), photos.files, photos.failure)
    }

    private suspend fun saveReading(fileId: Long, reading: FileReading) =
        writeLock.withLock { fileStore.writeReading(dbHelper.writableDatabase, fileId, reading) }

    private fun joinCaptions(captions: List<String>): String? = captions.joinToString("\n").ifEmpty { null }

    /** A vector per photo of [files] from a model that reads images, by file id; empty when it does not. */
    private suspend fun imageVectorsOf(memoryId: Long, files: List<MemoryFile>, onlyMissing: Boolean): List<Pair<Long, FloatArray>> {
        if (!embeddingEngine.supportsImages) return emptyList()
        return files.filter { it.isImage }.mapNotNull { file ->
            currentCoroutineContext().ensureActive()
            val known = onlyMissing &&
                vectors.has(memoryId, embeddingEngine.indexModelId, embeddingEngine.indexDimensions, VectorKind.IMAGE, file.id)
            if (known) return@mapNotNull null
            mediaManager.resolveMediaFile(file.relPath)?.let { imageVectorOf(it) }?.let { file.id to it }
        }
    }

    /** The image's own vector, `null` when it could not be made now, or empty when the file is no image at all. */
    private suspend fun imageVectorOf(file: File): FloatArray? =
        embeddingEngine.embedImage(file.absolutePath)
            ?: FloatArray(0).takeUnless { MediaBitmapDecoder.canDecode(file) }

    /**
     * Runs [write] with the memory as stored now, unless it was deleted or what the pass read from it (text, type,
     * file) changed since [snapshot]: the edit that changed it runs its own pass. A day moved meanwhile only
     * dates the receipt facts, so those follow it here. Caller holds [writeLock]. Returns whether it wrote.
     */
    private suspend inline fun commitPassLocked(
        memoryId: Long,
        snapshot: MemoryRecord,
        write: (latest: MemoryRecord) -> Unit
    ): Boolean {
        val latest = getRecordsByIds(listOf(memoryId)).firstOrNull() ?: return false
        if (passInputs(latest) != passInputs(snapshot)) return false
        write(latest)
        if (latest.raw.capturedDate != snapshot.raw.capturedDate) {
            getRecordsByIds(listOf(memoryId)).firstOrNull()?.let { refreshReceiptFactDateLocked(it, factsOnly = true) }
        }
        notifyChanged()
        return true
    }

    /** What a pass reads from the memory itself and no later write repairs; not the user's Space, event or day, nor its place. */
    private fun passInputs(record: MemoryRecord): List<Any?> = with(record.raw) {
        listOf(text, record.files.map { it.id }, userMediaType, userKeepsNote)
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
     * Resolves [memoryId]'s place and rewrites its search words at once; when the searchable place text changed the
     * vector follows, with [writeLock] free while the model runs. `derived_enrichments` stays as it is, and a memory
     * not indexed yet is left to its first pass, which reads the place anyway. [change] writes to the place first and
     * returns `false` to stop. Caller holds [passLock].
     */
    private suspend fun updatePlace(
        memoryId: Long,
        knownPlaces: List<KnownPlace>? = null,
        change: (before: MemoryRecord) -> Boolean = { true }
    ): MemoryRecord? {
        var moved = false
        val after = writeLock.withLock {
            val before = getRecordsByIds(listOf(memoryId)).firstOrNull() ?: return@withLock null
            if (!change(before)) return@withLock before
            val after = resolvePlaceLocked(getRecordsByIds(listOf(memoryId)).first(), knownPlaces)
            val placeText = PlaceLabels.searchable(after)
            moved = after.derived.status != EnrichmentStatus.PENDING &&
                (PlaceLabels.searchable(before) != placeText || before.place == null)
            if (moved) FtsIndex.rewriteRow(dbHelper.writableDatabase, after, placeText = placeText.orEmpty())
            after
        }
        if (moved) reindexPlaceVector(memoryId)
        return after
    }

    /**
     * Embeds [memoryId] again from what is stored. An edit that lands while the model runs is embedded instead, so an
     * older text never overwrites a newer one. Caller holds [passLock], not [writeLock].
     */
    private suspend fun reindexPlaceVector(memoryId: Long) {
        var record = getRecordsByIds(listOf(memoryId)).firstOrNull() ?: return
        repeat(MAX_VECTOR_RETRIES) {
            val input = storedVectorInput(record)
            val vector = embeddingEngine.embedDocumentTagged(input)
            val newer = writeLock.withLock {
                val latest = getRecordsByIds(listOf(memoryId)).firstOrNull() ?: return
                if (storedVectorInput(latest) != input) return@withLock latest
                vectors.write(dbHelper.writableDatabase, memoryId, vector.modelId, VectorKind.TEXT, vector.values)
                null
            } ?: return
            record = newer
        }
    }

    /**
     * Attaches the phone's location to an already-saved memory (device fixes can take a few seconds, so
     * capture does not wait for them). Ignored when the memory already has coordinates from its file.
     */
    suspend fun attachDeviceLocation(memoryId: Long, location: MemoryLocation): MemoryRecord? =
        withContext(ioDispatcher) {
            passLock.withLock {
                var inserted = false
                updatePlace(memoryId) {
                    inserted = placeStore.insertLocation(dbHelper.writableDatabase, memoryId, location.copy(source = LocationSource.DEVICE))
                    inserted
                }.also { if (inserted) notifyChanged() }
            }
        }

    /**
     * Once the user allows Kist to look up shared photos' originals: photos saved earlier without a location get
     * the GPS of their original on this phone, found by the stored file name and confirmed by size or capture time.
     * Only fills a missing location row (like [attachDeviceLocation]); the vault file and `raw_memories` stay as
     * they are. Photos only in the cloud, or deleted from the phone, are skipped. Returns the ids that got one.
     */
    suspend fun backfillSharedPhotoLocations(): List<Long> = withContext(ioDispatcher) {
        if (!mediaManager.canFindSharedPhotoOriginals()) return@withContext emptyList()
        val candidates = dbHelper.readableDatabase.rawQuery(
            """
            SELECT f.memory_id, f.id, f.media_name, f.media_rel_path FROM memory_files f
            JOIN raw_memories r ON r.id = f.memory_id
            LEFT JOIN memory_locations l ON l.memory_id = r.id
            WHERE f.kind = ?1 AND l.memory_id IS NULL AND f.media_name IS NOT NULL AND f.media_name != ''
            ORDER BY f.memory_id DESC, f.position
            """.trimIndent(),
            arrayOf(MemoryKind.IMAGE.name)
        ).use { c ->
            buildList { while (c.moveToNext()) add(SharedPhoto(c.getLong(0), c.getLong(1), c.getString(2), c.getString(3))) }
        }
        candidates.mapNotNull { (id, fileId, name, relPath) ->
            currentCoroutineContext().ensureActive()
            val copy = mediaManager.resolveMediaFile(relPath) ?: return@mapNotNull null
            val (lat, lon) = mediaManager.originalLocationByName(name, copy) ?: return@mapNotNull null
            passLock.withLock {
                var inserted = false
                updatePlace(id) {
                    fileStore.fillLocation(dbHelper.writableDatabase, fileId, lat, lon)
                    inserted = placeStore.insertLocation(dbHelper.writableDatabase, id, MemoryLocation(lat, lon, source = LocationSource.EXIF))
                    inserted
                }
                id.takeIf { inserted }
            }
        }.also { if (it.isNotEmpty()) notifyChanged() }
    }

    private data class SharedPhoto(val memoryId: Long, val fileId: Long, val name: String, val relPath: String)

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
            passLock.withLock { updatePlace(id, known) }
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
        passLock.withLock {
            updatePlace(memoryId) { before ->
                val place = resolvePlaceLocked(before).place
                if (place != null && place.knownPlaceId == null) {
                    placeStore.upsertPlace(
                        memoryId = memoryId,
                        knownPlaceId = null,
                        offlineLabel = place.offlineLabel,
                        geocoderLabel = label?.trim()?.ifEmpty { null },
                        geocodedAtIso = PlaceStore.nowIso()
                    )
                }
                true
            }.also { notifyChanged() }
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
                fileName = record.fileNames,
                caption = joinCaptions(
                    record.photoCaptions + listOfNotNull(record.derived.summary.takeIf { record.derived.status == EnrichmentStatus.LLM_INDEXED })
                ),
                receiptFacts = record.derived.structuredFacts.takeIf { record.mediaType == MediaType.RECEIPT },
                tags = record.derived.tags,
                location = placeText,
                ocrText = record.derived.ocrText
            )
        )

    /**
     * Fills in vectors the active embedding model is missing, from stored text and media, without re-running OCR or
     * the LLM: after installing or upgrading EmbeddingGemma 2 this takes minutes where **Re-index vault** takes hours.
     * [onProgress] gets (done, total). Returns how many memories got a new vector.
     */
    suspend fun updateSearchVectors(onProgress: (Int, Int) -> Unit = { _, _ -> }): Int = withContext(ioDispatcher) {
        // Warm the model first, so the model id below is the real one rather than the cold fallback.
        val modelId = embeddingEngine.indexModelId
        if (embeddingEngine.embedQueryTagged("warm-up").modelId != modelId) return@withContext 0
        val dimensions = embeddingEngine.indexDimensions
        val withImages = embeddingEngine.supportsImages
        val ids = vectors.staleIds(modelId, dimensions, withImages)
        var done = 0
        var updated = 0
        for (id in ids) {
            currentCoroutineContext().ensureActive()
            passLock.withLock {
                val record = getRecordsByIds(listOf(id)).firstOrNull() ?: return@withLock
                val needsText = !vectors.has(id, modelId, dimensions, VectorKind.TEXT)
                val text = if (needsText) embeddingEngine.embedDocumentTagged(storedVectorInput(record)) else null
                val images = if (withImages) imageVectorsOf(id, record.files, onlyMissing = true) else emptyList()
                // The model was evicted mid-run and the fallback answered: stop instead of storing hash vectors. When
                // the loaded model only failed on this one memory, skip it.
                if (text != null && text.modelId != modelId && embeddingEngine.modelId == modelId) return@withLock
                if (embeddingEngine.modelId != modelId) {
                    if (updated > 0) notifyChanged()
                    return@withContext updated
                }
                if (text == null && images.isEmpty()) return@withLock
                val written = writeLock.withLock {
                    // Deleted while it embedded: nothing to fill in.
                    if (getRecordsByIds(listOf(id)).isEmpty()) return@withLock false
                    val db = dbHelper.writableDatabase
                    db.beginTransaction()
                    try {
                        text?.let { vectors.write(db, id, modelId, VectorKind.TEXT, it.values) }
                        images.forEach { (fileId, values) -> vectors.write(db, id, modelId, VectorKind.IMAGE, values, fileId) }
                        db.setTransactionSuccessful()
                    } finally {
                        db.endTransaction()
                    }
                    true
                }
                if (written) updated++
            }
            done++
            onProgress(done, ids.size)
        }
        if (updated > 0) notifyChanged()
        updated
    }

    /** How many memories have text and image vectors from [modelId]. */
    suspend fun vectorCoverage(modelId: String): VectorCoverage = withContext(ioDispatcher) { vectors.coverage(modelId) }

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
    ): List<RankedHit> = withContext(ioDispatcher) { vectors.score(modelId, kind, queryVector, spaceId, limit) }

    /** Drops in-memory search caches; called when Android reports memory pressure. */
    fun trimCaches() = vectors.trimCaches()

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
    ): MemoryRecord? = withContext(ioDispatcher) { writeLock.withLock {
        val current = getRecordsByIds(listOf(memoryId)).firstOrNull() ?: return@withLock null
        val targetSpace = recordReader.spaces().firstOrNull { it.id == spaceId } ?: return@withLock null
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
            FtsIndex.rewriteRow(db, current, tags = tags)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        notifyChanged()
        getRecordsByIds(listOf(memoryId)).firstOrNull()
    } }

    /**
     * Stores a user edit of [memoryId]'s text in `memory_user_edits` (never touching `raw_memories`) and
     * rebuilds its derived rows from the new text. Text equal to the original capture, or blank text,
     * removes the edit and reverts to the original. Callers may follow up with [enrichMemoryWithLlm].
     *
     * The edit is stored, and the lists told, before the re-index, which may wait for a running AI pass. With
     * [reindex] = false the caller runs [reindexEdited] itself, once for several edits.
     */
    suspend fun editMemoryText(memoryId: Long, newText: String, reindex: Boolean = true): MemoryRecord? = withContext(ioDispatcher) {
        writeLock.withLock {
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
            notifyChanged()
            current
        } ?: return@withContext null
        if (reindex) reindexEdited(memoryId) else getRecordsByIds(listOf(memoryId)).firstOrNull()
    }

    /**
     * Gives [memoryId] the photos and files of [slots], in that order: new ones are added, ones not named are removed
     * for good. A memory needs words or a file, so taking the last file off one without words does nothing. Follow up
     * with [reindexEdited], which reads only the new files.
     */
    suspend fun editMemoryFiles(
        memoryId: Long,
        slots: List<FileSlot>,
        scheduleAsyncEnrichment: Boolean = true
    ): FilesEditResult = withContext(ioDispatcher) {
        // Copying takes as long as the files are large, so it stays out of the lock.
        val prepared = fileEditor.prepare(slots)
        val stored = try {
            writeLock.withLock {
                val current = getRecordsByIds(listOf(memoryId)).firstOrNull()
                (current != null && fileEditor.apply(current, prepared)).also { if (it) notifyChanged() }
            }
        } catch (e: Exception) {
            fileEditor.discard(prepared)
            throw e
        }
        if (!stored) {
            fileEditor.discard(prepared)
            return@withContext FilesEditResult(null, prepared.missed)
        }
        // Should the app be closed before it is read again, the worker does it.
        if (scheduleAsyncEnrichment) EnrichmentWorker.enqueue(context)
        FilesEditResult(getRecordsByIds(listOf(memoryId)).firstOrNull(), prepared.missed)
    }

    /**
     * Makes every file of [memoryId] its own memory; see [MemoryRegrouper.split]. Returns their ids, [memoryId] first,
     * or only [memoryId] when it has a single file. Follow up with [reindexEdited] for each.
     */
    suspend fun splitMemory(memoryId: Long, repeatText: Boolean = false, scheduleAsyncEnrichment: Boolean = true): List<Long> =
        withContext(ioDispatcher) {
            writeLock.withLock {
                val record = getRecordsByIds(listOf(memoryId)).firstOrNull() ?: return@withLock emptyList()
                if (record.files.size < 2) return@withLock listOf(memoryId)
                regrouper.split(record, repeatText).also { notifyChanged() }
            }.also { if (scheduleAsyncEnrichment && it.size > 1) EnrichmentWorker.enqueue(context) }
        }

    /** Puts [memoryIds] together as the first of them, the undo of [splitMemory]. `false` when that would lose words or files. */
    suspend fun joinMemories(memoryIds: List<Long>, scheduleAsyncEnrichment: Boolean = true): Boolean = withContext(ioDispatcher) {
        writeLock.withLock {
            val records = getRecordsByIds(memoryIds).associateBy { it.raw.id }
            val ordered = memoryIds.mapNotNull { records[it] }
            if (ordered.size < 2) return@withLock false
            regrouper.join(ordered.first(), ordered.drop(1)).also { if (it) notifyChanged() }
        }.also { if (scheduleAsyncEnrichment && it) EnrichmentWorker.enqueue(context) }
    }

    /**
     * Rebuilds [memoryId]'s derived rows after the user changed its text, type or files. OCR depends only on the image, so
     * the stored OCR is reused unless the first pass never ran. Waits for a running pass. Returns the record as now
     * stored.
     */
    suspend fun reindexEdited(memoryId: Long): MemoryRecord? = withContext(ioDispatcher) {
        passLock.withLock {
            val status = getRecordsByIds(listOf(memoryId)).firstOrNull()?.derived?.status ?: return@withLock
            val ocrNeverRan = status == EnrichmentStatus.PENDING || status == EnrichmentStatus.FAILED
            enrichTrackedLocked(memoryId, runOcr = ocrNeverRan, runLlm = false)
        }
        getRecordsByIds(listOf(memoryId)).firstOrNull()
    }

    /**
     * Stores the user's [type] for [memoryId] in the `memory_user_types` overlay (or removes it when `null`,
     * returning to detection) and rebuilds derived rows: receipt facts, type tag, and summary follow the new
     * type. Callers may follow up with the LLM pass, whose caption prompt depends on the type. [reindex] as in
     * [editMemoryText].
     *
     * With [keepAsNote] (notes only) the overlay stores `NOTE`, so a note detected as a recipe stays a plain note.
     */
    suspend fun setUserMediaType(
        memoryId: Long,
        type: MediaType?,
        keepAsNote: Boolean = false,
        reindex: Boolean = true
    ): MemoryRecord? = withContext(ioDispatcher) {
        var unchanged = false
        val current = writeLock.withLock {
            val current = getRecordsByIds(listOf(memoryId)).firstOrNull() ?: return@withLock null
            unchanged = (type != null && type !in MediaType.choicesFor(current.raw.kind)) ||
                (keepAsNote && current.raw.kind != MemoryKind.FACT)
            if (unchanged) return@withLock current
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
            notifyChanged()
            current
        } ?: return@withContext null
        when {
            unchanged -> current
            reindex -> reindexEdited(memoryId)
            else -> getRecordsByIds(listOf(memoryId)).firstOrNull()
        }
    }

    /**
     * The user's fix of [memoryId]'s event (ADR 0023), kept in `memory_user_events`: [start] is the event's date (and
     * time), `null` marks it "not an event". Raw text and derived dates stay as they are.
     */
    suspend fun setUserEvent(memoryId: Long, start: EventDate?): MemoryRecord? = withContext(ioDispatcher) { writeLock.withLock {
        if (getRecordsByIds(listOf(memoryId)).isEmpty()) return@withLock null
        dbHelper.writableDatabase.replaceOrThrow("memory_user_events", null, ContentValues().apply {
            put("memory_id", memoryId)
            put("status", if (start == null) MemoryRecordReader.USER_EVENT_NONE else MemoryRecordReader.USER_EVENT_SET)
            put("event_token", start?.token)
            put("set_at_iso", KistClock.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME))
        })
        notifyChanged()
        getRecordsByIds(listOf(memoryId)).firstOrNull()
    } }

    /** Drops the user's event fix of [memoryId], so Kist decides again from the text (the undo of [setUserEvent]). */
    suspend fun resetUserEvent(memoryId: Long): MemoryRecord? = withContext(ioDispatcher) { writeLock.withLock {
        dbHelper.writableDatabase.delete("memory_user_events", "memory_id = ?", arrayOf(memoryId.toString()))
        notifyChanged()
        getRecordsByIds(listOf(memoryId)).firstOrNull()
    } }

    /** Memories the user linked to [memoryId] (ADR 0028), newest first. */
    suspend fun linkedMemories(memoryId: Long): List<MemoryRecord> = withContext(ioDispatcher) {
        getRecordsByIds(links.linkedIds(memoryId))
            .sortedWith(compareByDescending<MemoryRecord> { it.raw.capturedDate }.thenByDescending { it.raw.capturedTime }.thenByDescending { it.raw.id })
    }

    override suspend fun linkedMemoryIds(memoryId: Long): List<Long> = withContext(ioDispatcher) { links.linkedIds(memoryId) }

    /** Every link in the vault, listed from both sides: the Markdown export. */
    suspend fun allLinks(): Map<Long, List<Long>> = withContext(ioDispatcher) { links.all() }

    /** Links [memoryId] to each of [others], both ways. A memory deleted meanwhile is skipped. */
    suspend fun linkMemories(memoryId: Long, others: Collection<Long>): Unit = withContext(ioDispatcher) {
        writeLock.withLock {
            val existing = getRecordsByIds((others + memoryId).distinct()).map { it.raw.id }.toSet()
            val targets = existing - memoryId
            if (memoryId !in existing || targets.isEmpty()) return@withLock
            val db = dbHelper.writableDatabase
            db.beginTransaction()
            try {
                targets.forEach { links.set(db, memoryId, it, MemoryLinkStore.LINKED) }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
            notifyChanged()
        }
    }

    /** Takes a link apart. The pair is remembered as dismissed, so it is never proposed to the user again. */
    suspend fun unlinkMemories(memoryId: Long, other: Long): Unit = withContext(ioDispatcher) {
        writeLock.withLock {
            if (other !in links.linkedIds(memoryId)) return@withLock
            links.set(dbHelper.writableDatabase, memoryId, other, MemoryLinkStore.DISMISSED)
            notifyChanged()
        }
    }

    /** Up to three memories that may belong with [memoryId], each with its reason; never stored. */
    suspend fun suggestLinks(memoryId: Long): List<Pair<MemoryRecord, LinkReason>> = withContext(ioDispatcher) {
        val suggestions = linkSuggester().suggest(memoryId, linkScores(memoryId), links.decidedIds(memoryId))
        val records = getRecordsByIds(suggestions.map { it.memoryId }).associateBy { it.raw.id }
        suggestions.mapNotNull { s -> records[s.memoryId]?.let { it to s.reason } }
    }

    /** The user says [other] does not belong with [memoryId]: it is not suggested again. An existing link stays. */
    suspend fun dismissLinkSuggestion(memoryId: Long, other: Long): Unit = withContext(ioDispatcher) {
        writeLock.withLock {
            if (other in links.decidedIds(memoryId) || getRecordsByIds(listOf(memoryId, other)).size != 2) return@withLock
            links.set(dbHelper.writableDatabase, memoryId, other, MemoryLinkStore.DISMISSED)
            notifyChanged()
        }
    }

    /**
     * How close every memory is to [memoryId] in meaning, from the stored vectors, so no model is loaded. Only
     * EmbeddingGemma 2 counts: the stand-in embedder compares spelling, not meaning.
     */
    suspend fun linkScores(memoryId: Long): Map<Long, Double> = withContext(ioDispatcher) {
        val model = ModelCatalog.EMBEDDING_GEMMA_2_ID
        val vector = vectors.read(memoryId, model, VectorKind.TEXT) ?: return@withContext emptyMap()
        vectors.score(model, VectorKind.TEXT, vector, spaceId = null, limit = LINK_SCORE_HITS).associate { it.memoryId to it.score }
    }

    @Volatile
    private var linkSuggesterCache: Triple<Long, LocalDate, LinkSuggester>? = null

    /** Reads the whole vault, so it is kept until the next write or the next day. */
    suspend fun linkSuggester(): LinkSuggester = withContext(ioDispatcher) {
        val stamp = _changes.value
        val today = KistClock.today()
        linkSuggesterCache?.takeIf { it.first == stamp && it.second == today }?.third
            ?: LinkSuggester(recordReader.ordered(spaceId = null), today).also { linkSuggesterCache = Triple(stamp, today, it) }
    }

    /**
     * Moves [memoryId] to [date] (ADR 0022), keeping its time of day: stored in the `memory_user_dates` overlay, never
     * in `raw_memories`. `null`, or the day it was saved, removes the overlay. Stream, Vault and Ask follow the new
     * day. A receipt whose facts fell back to the saved day gets them rebuilt; an AI caption is kept.
     */
    suspend fun setUserDate(memoryId: Long, date: LocalDate?): MemoryRecord? = withContext(ioDispatcher) {
        val rebuild = writeLock.withLock {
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
            refreshReceiptFactDateLocked(moved).also { notifyChanged() }
        } ?: return@withContext null
        if (rebuild) passLock.withLock { enrichTrackedLocked(memoryId, runOcr = false, runLlm = false) }
        getRecordsByIds(listOf(memoryId)).firstOrNull()
    }

    /**
     * Receipt facts name the memory's own day when the OCR shows none. After a move they must name the new day:
     * without an AI caption the deterministic rows are rebuilt (returns `true`: the caller runs that pass once it
     * let go of [writeLock]); with one, or with [factsOnly], only the facts change here, so the caption stays.
     */
    private fun refreshReceiptFactDateLocked(record: MemoryRecord, factsOnly: Boolean = false): Boolean {
        if (record.mediaType != MediaType.RECEIPT) return false
        val facts = MemoryReceipts.structuredFacts(record) ?: return false
        if (facts == record.derived.structuredFacts) return false
        if (!factsOnly && record.derived.status != EnrichmentStatus.LLM_INDEXED) return true
        val db = dbHelper.writableDatabase
        db.beginTransaction()
        try {
            db.update(
                "derived_enrichments",
                ContentValues().apply { put("structured_facts", facts) },
                "memory_id = ?",
                arrayOf(record.raw.id.toString())
            )
            FtsIndex.rewriteRow(db, record, structuredFacts = facts)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return false
    }

    /**
     * Dates [record] could be moved to (ADR 0022): dates in its note and text, its file name, a PDF's own creation
     * date and the shared file's date, best first. See [DateSuggester].
     */
    suspend fun dateSuggestions(record: MemoryRecord, today: LocalDate = KistClock.today()): List<DateSuggestion> =
        withContext(ioDispatcher) {
            val saved = runCatching { LocalDate.parse(record.raw.savedDate) }.getOrNull() ?: today
            val current = runCatching { LocalDate.parse(record.raw.capturedDate) }.getOrNull() ?: saved
            val pdfCreated = record.files.filter { it.extension == "pdf" }
                .firstNotNullOfOrNull { file -> mediaManager.resolveMediaFile(file.relPath)?.let(::readPdfCreationDate) }
            val fileModified = record.files.firstNotNullOfOrNull { it.modifiedIso }
                ?.let { runCatching { LocalDate.parse(it.take(10)) }.getOrNull() }
            DateSuggester.suggest(
                text = listOfNotNull(record.raw.text, record.derived.ocrText).joinToString("\n"),
                fileName = record.fileNames,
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
        getRecordsByIds(fileStore.memoriesSharingAFileWith(memoryId))
            .forEach { matches[it.raw.id] = DuplicateMatch(it, DuplicateMatch.Reason.SAME_FILE) }
        if (target.mediaType == MediaType.RECEIPT) {
            val identities = MemoryReceipts.of(target).mapNotNull(MemoryReceipts::identityOf)
            if (identities.isNotEmpty()) {
                listReceipts(null)
                    .filter { it.raw.id != memoryId && it.raw.id !in matches }
                    .filter { other ->
                        MemoryReceipts.of(other).mapNotNull(MemoryReceipts::identityOf).any { identities.any(it::matches) }
                    }
                    .forEach { matches[it.raw.id] = DuplicateMatch(it, DuplicateMatch.Reason.SAME_RECEIPT) }
            }
        }
        matches.values.toList()
    }

    override suspend fun listReceipts(spaceId: Long?): List<MemoryRecord> = withContext(ioDispatcher) {
        recordReader.ordered(spaceId, receiptsOnly = true).filter { it.mediaType == MediaType.RECEIPT }
    }

    override suspend fun listByCapturedDateRange(
        startDateIso: String,
        endDateIso: String,
        spaceId: Long?,
        limit: Int
    ): List<MemoryRecord> = withContext(ioDispatcher) {
        recordReader.byCapturedDateRange(startDateIso, endDateIso, spaceId, limit)
    }

    override suspend fun listEventCandidates(spaceId: Long?): List<MemoryRecord> = withContext(ioDispatcher) {
        recordReader.eventCandidates(spaceId)
    }

    /**
     * Permanently deletes [memoryId] at the user's request: the raw row (cascading to user edits, derived
     * enrichments and vectors), its FTS row, and the vault copies of its files.
     */
    suspend fun deleteMemory(memoryId: Long): Boolean = withContext(ioDispatcher) {
        writeLock.withLock {
            val current = getRecordsByIds(listOf(memoryId)).firstOrNull() ?: return@withLock false
            val db = dbHelper.writableDatabase
            val idArg = arrayOf(memoryId.toString())
            db.beginTransaction()
            try {
                FtsIndex.deleteRow(db, memoryId)
                db.delete("raw_memories", "id = ?", idArg)
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
            current.files.forEach { mediaManager.deleteMediaFile(it.relPath) }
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
        writeLock.withLock {
            val spaces = listSpaces()
            val target = spaces.firstOrNull { it.id == spaceId } ?: return@withLock null
            val inboxId = resolveInboxId(spaces)
            if (target.id == inboxId || target.code == SpaceTagging.INBOX_CODE) return@withLock null
            val inbox = spaces.firstOrNull { it.id == inboxId }
            val affected = recordReader.ordered(spaceId)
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
                    FtsIndex.rewriteRow(db, record, tags = tags)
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
            passLock.withLock {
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
        val attempted = mutableSetOf<Pair<Long, String>>()
        var enriched = 0
        // Re-query so memories captured or edited while this pass runs are swept too; each is tried once as it stands
        // (an edit re-indexes it, which moves its `updated_at_iso` on).
        while (true) {
            val next = queryLlmBacklog().filterNot { it in attempted }
            if (next.isEmpty()) break
            attempted += next
            enriched += runLlmPass(next.map { it.first })
        }
        enriched
    }

    /** Id and last change of every memory the AI still has to describe. */
    private fun queryLlmBacklog(): List<Pair<Long, String>> {
        val ids = mutableListOf<Pair<Long, String>>()
        dbHelper.readableDatabase.rawQuery(
            "SELECT memory_id, updated_at_iso FROM derived_enrichments WHERE status IN (?, ?) ORDER BY memory_id DESC",
            arrayOf(EnrichmentStatus.INDEXED.name, EnrichmentStatus.OCR_INDEXED.name)
        ).use { c ->
            while (c.moveToNext()) ids += c.getLong(0) to c.getString(1)
        }
        return ids
    }

    /** Pass 1 (OCR + embeddings) over all [ids], then pass 2 (local LLM/VLM) so heavy weights swap once. */
    private suspend fun enrichInPasses(ids: List<Long>): Int {
        val indexedIds = ids.filter { id ->
            passLock.withLock { enrichTrackedLocked(id, runOcr = true, runLlm = false) }
        }
        runLlmPass(indexedIds)
        return indexedIds.size
    }

    private suspend fun runLlmPass(ids: List<Long>): Int {
        if (llmEnricher?.isAvailable != true) return 0
        var enriched = 0
        for (id in ids) {
            currentCoroutineContext().ensureActive()
            if (passLock.withLock { enrichTrackedLocked(id, runOcr = false, runLlm = true) }) enriched++
        }
        return enriched
    }

    suspend fun listSpaces(): List<Space> = withContext(ioDispatcher) { recordReader.spaces() }

    /**
     * Stream window: the newest [limit] memories, newest first. The Stream grows [limit] page by page
     * while scrolling, so a vault with thousands of memories never loads (or re-polls) all of them.
     */
    suspend fun listRecentMemories(limit: Int): List<MemoryRecord> = withContext(ioDispatcher) {
        recordReader.ordered(spaceId = null, limit = limit.coerceAtLeast(1))
    }

    /** Every memory, newest first in Stream order, with all user overlays applied: the plain Markdown export. */
    suspend fun listAllMemories(): List<MemoryRecord> = withContext(ioDispatcher) { recordReader.ordered(spaceId = null) }

    /** Memories with coordinates, newest first: the map's context dots while a search narrows the pins. */
    suspend fun listLocatedMemories(spaceId: Long? = null, knownPlaceId: Long? = null): List<MemoryRecord> =
        withContext(ioDispatcher) { recordReader.ordered(spaceId, knownPlaceId = knownPlaceId, locatedOnly = true) }

    /**
     * Where memory [id] sits in the Stream order (0 = newest), or `null` when it is not listed. Lets the
     * Stream grow its window to reach a just-saved memory that sorts far down, e.g. an old photo.
     */
    suspend fun streamPositionOf(id: Long): Int? = withContext(ioDispatcher) { recordReader.streamPositionOf(id) }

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
                return@withContext VaultSearchResult(recordReader.ordered(spaceId, window, knownPlaceId = knownPlaceId))
            }
            val candidates = recordReader.ordered(spaceId, filter = filter, knownPlaceId = knownPlaceId)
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
            val queryVector = if (mode == SearchMode.WORDS) null else vectors.embedQueryCached(trimmed)
            val vecHits = queryVector?.let { scoreAllVectors(it, spaceId, limit = 30) }.orEmpty()
            val imageHits = queryVector?.let { scoreImageVectors(it, spaceId) }.orEmpty()
            // A named place ("near Den Haag") lifts memories close to it; it never removes any (MIX mode only).
            val nearby = if (mode == SearchMode.MIX) nearbyMatch(trimmed, spaceId) else null
            val ranked = SearchRanking.rank(
                ftsIds,
                vecHits,
                imageHits = imageHits,
                nearby = nearby?.memoryIds?.map { it to nearby.distances.getValue(it) }.orEmpty(),
                nearbyWeight = NearbyPlaceSearch.FUSION_WEIGHT
            )
            if (ranked.isEmpty()) return@withContext emptyList<MemoryRecord>() to emptyMap()

            val byId = getRecordsByIds(ranked.map { it.first }).associateBy { it.raw.id }
            val ranks = ranked.associate { (id, rank) ->
                id to rank.copy(fileId = byId[id]?.let { MatchedFile.of(it, trimmed, rank.fileId) }?.id)
            }
            ranked.mapNotNull { byId[it.first] } to ranks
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
        val staleCount = vectors.staleIds(activeModelId, embeddingEngine.indexDimensions, embeddingEngine.supportsImages).size
        // Images whose derived model_id lacks the real OCR model: never read, or read only by the stub.
        // Files are excluded: most carry a text layer and never need OCR.
        val pendingImageOcrCount = db.rawQuery(
            """
            SELECT COUNT(*) FROM raw_memories r
            JOIN derived_enrichments d ON d.memory_id = r.id
            WHERE EXISTS (SELECT 1 FROM memory_files f WHERE f.memory_id = r.id AND f.kind = 'IMAGE')
              AND d.model_id NOT LIKE ?
            """.trimIndent(),
            arrayOf("%${ModelCatalog.PADDLE_OCR_ID}%")
        ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
        val undetectedMediaCount = db.rawQuery(
            """
            SELECT COUNT(*) FROM raw_memories r
            JOIN derived_enrichments d ON d.memory_id = r.id
            WHERE EXISTS (SELECT 1 FROM memory_files f WHERE f.memory_id = r.id)
              AND d.media_type IS NULL AND d.status != 'PENDING'
            """.trimIndent(),
            null
        ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
        val pendingLlmCount = db.rawQuery(
            "SELECT COUNT(*) FROM derived_enrichments WHERE status != ?",
            arrayOf(EnrichmentStatus.LLM_INDEXED.name)
        ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
        val failedCount = failures.count()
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
        withContext(ioDispatcher) { FtsIndex.searchIds(dbHelper.readableDatabase, query, spaceId, limit) }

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

    override suspend fun nearbyMatch(query: String, spaceId: Long?): NearbyMatch? = withContext(ioDispatcher) {
        // Most queries name no place: skip the database and the town index entirely.
        if (NearbyPlaceSearch.mentions(query).isEmpty()) return@withContext null
        NearbyPlaceSearch.match(
            query = query,
            located = placeStore.locatedForSearch(spaceId),
            lookup = offlinePlaces?.invoke(),
            knownPlaceNames = placeStore.knownPlaces().map { it.name }
        )
    }

    override suspend fun getRecordsByIds(ids: List<Long>): List<MemoryRecord> =
        withContext(ioDispatcher) { recordReader.byIds(ids) }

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

    /** Photo captions lead; the LLM summary follows when it adds information beyond the caption. */
    private fun aiSummary(llm: MemoryLlmEnrichment): String? = AiSummaryText.join(llm.caption, llm.summary)

    private fun buildSummary(rawText: String, ocrText: String?): String = when {
        ocrText.isNullOrBlank() -> rawText
        CapturePlaceholders.isPlaceholder(rawText) -> "OCR: ${ocrText.replace('\n', ' ').take(120)}"
        else -> "$rawText · OCR: ${ocrText.take(80)}"
    }

    companion object {
        /** Nearest memories looked at for a suggested link; anything further away is below the minimum score. */
        private const val LINK_SCORE_HITS = 200

        /** Edits landing one after another while the model runs; past this the last edit's own pass embeds it. */
        private const val MAX_VECTOR_RETRIES = 3
    }
}
