package io.github.tebben.kist.core.data

import io.github.tebben.kist.core.engine.LlmEnrichmentInput
import io.github.tebben.kist.core.engine.LlmEnrichmentOutcome
import io.github.tebben.kist.core.engine.LlmEnrichmentPrompts
import io.github.tebben.kist.core.engine.MediaTypeDetector
import io.github.tebben.kist.core.engine.MemoryLlmEnricher
import io.github.tebben.kist.core.engine.Sha256Verifier
import io.github.tebben.kist.core.model.EnrichmentStatus
import io.github.tebben.kist.core.model.FileReading
import io.github.tebben.kist.core.model.MediaType
import io.github.tebben.kist.core.model.MemoryFile
import io.github.tebben.kist.core.model.MemoryRecord
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Every file of a memory with its reading, and what they say together. */
internal class FilesRead(
    val files: List<MemoryFile>,
    /** Why (some of) the files could not be read, or `null`. */
    val failure: String?
) {
    val text: String? = MemoryFile.mergeTexts(files.map { it.reading?.ocrText })

    /** The first file decides what the memory is. */
    val mediaType: MediaType? = files.firstOrNull()?.reading?.mediaType

    /** The OCR model behind [text]; `null` while one of the photos was not read by a real one. */
    val ocrModelId: String? = files.mapNotNull { it.reading?.ocrModelId }.firstOrNull()
        ?.takeIf { files.none { file -> file.isImage && file.reading?.ocrModelId == null } }
}

/** What the photos of a memory show, one by one. */
internal class PhotosDescribed(val files: List<MemoryFile>, val failure: String?, val isUnavailable: Boolean = false)

/**
 * Reads and describes a memory file by file (ADR 0030). Each result is handed to `save` as soon as it is there, so a
 * memory of twenty photos that is interrupted goes on where it was.
 */
internal class MemoryFileReader(
    private val mediaManager: MediaStoreManager,
    private val textReader: MediaTextReader,
    private val store: MemoryFileStore
) {

    /**
     * The files of [record] with their text, type and hash. With [runOcr] every file is read again, except that a
     * memory whose first pass never finished keeps the files it had already read. Without it the stored text is used.
     */
    suspend fun read(record: MemoryRecord, runOcr: Boolean, save: suspend (Long, FileReading) -> Unit): FilesRead {
        if (record.files.isEmpty()) return FilesRead(emptyList(), null)
        val stored = store.readings(listOf(record.raw.id))
        val resuming = record.derived.status == EnrichmentStatus.PENDING
        val failures = mutableListOf<String>()
        val files = record.files.map { file ->
            currentCoroutineContext().ensureActive()
            val known = stored[file.id] ?: knownFrom(record)
            val onDisk = mediaManager.resolveMediaFile(file.relPath)
            val reading = when {
                onDisk == null -> known
                !runOcr || (resuming && known?.isComplete == true) -> known.typed(file, onDisk)
                else -> {
                    val (fresh, failure) = readAgain(file, onDisk, known, isOnlyFile = record.files.size == 1)
                    failure?.let { failures += it }
                    fresh.also { save(file.id, it) }
                }
            }
            file.copy(reading = reading)
        }
        return FilesRead(files, summarise(failures, files.size, "could not be read"))
    }

    /** A memory stored without readings (its only file) has them in its own derived row. */
    private fun knownFrom(record: MemoryRecord): FileReading? = record.derived.takeIf { record.files.size == 1 }?.let {
        FileReading(ocrText = it.ocrText, mediaType = it.mediaType, sha256 = it.mediaSha256, ocrModelId = ModelIds.ocrModelIn(it.modelId))
    }

    private suspend fun readAgain(file: MemoryFile, onDisk: File, known: FileReading?, isOnlyFile: Boolean): Pair<FileReading, String?> {
        val fresh = try {
            if (file.isImage) textReader.readImage(onDisk) else textReader.readFile(onDisk)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // One broken file must not cost the others their text.
            if (isOnlyFile) throw e
            MediaText("", authoritative = false, ocrModelId = null, failure = EnrichmentFailureStore.reasonOf(e))
        }
        val sha256 = runCatching { onDisk.inputStream().use { Sha256Verifier.sha256Hex(it) } }.getOrNull()
        // Only a real reading is authoritative (blank means "no text"); with just the OCR stub, keep whatever an
        // earlier real pass stored. A failed reading keeps it too; the pages that did work only fill a gap.
        val reading = if (fresh.authoritative) {
            FileReading(ocrText = fresh.text.takeIf { it.isNotBlank() }, sha256 = sha256, ocrModelId = fresh.ocrModelId, isComplete = true)
        } else {
            FileReading(
                ocrText = known?.ocrText ?: fresh.text.takeIf { fresh.failure != null && it.isNotBlank() },
                sha256 = sha256,
                ocrModelId = known?.ocrModelId,
                isComplete = fresh.failure == null && known?.isComplete == true
            )
        }
        return reading.typed(file, onDisk) to fresh.failure
    }

    private fun FileReading?.typed(file: MemoryFile, onDisk: File): FileReading {
        val reading = this ?: FileReading()
        val type = if (file.isImage) {
            MediaTypeDetector.detect(ImageSignalReader.read(onDisk, reading.ocrText))
        } else {
            MediaTypeDetector.detectFile(reading.ocrText)
        }
        return reading.copy(mediaType = type)
    }

    /**
     * Describes every photo of [files] that has no description yet, one request each: the model takes one image at a
     * time. [input] carries what all of them share (note, place, date); its text and name are replaced per photo.
     */
    suspend fun describe(
        files: List<MemoryFile>,
        input: LlmEnrichmentInput,
        enricher: MemoryLlmEnricher,
        save: suspend (Long, FileReading) -> Unit
    ): PhotosDescribed {
        val failures = mutableListOf<String>()
        val described = files.toMutableList()
        files.forEachIndexed { index, file ->
            currentCoroutineContext().ensureActive()
            val reading = file.reading ?: return@forEachIndexed
            val type = reading.mediaType ?: MediaType.PHOTO
            if (!file.isImage || reading.caption != null || !LlmEnrichmentPrompts.describes(type)) return@forEachIndexed
            val onDisk = mediaManager.resolveMediaFile(file.relPath) ?: return@forEachIndexed
            val outcome = enricher.enrichOutcome(
                input.copy(
                    ocrText = reading.ocrText,
                    structuredFacts = null,
                    imagePath = onDisk.absolutePath,
                    candidateSpaces = emptyList(),
                    mediaType = type,
                    fileName = file.name
                )
            )
            when (outcome) {
                is LlmEnrichmentOutcome.Unavailable -> return PhotosDescribed(described, null, isUnavailable = true)
                is LlmEnrichmentOutcome.Failed -> failures += outcome.reason
                is LlmEnrichmentOutcome.Enriched -> outcome.enrichment.caption?.let { caption ->
                    val withCaption = reading.copy(caption = caption)
                    save(file.id, withCaption)
                    described[index] = file.copy(reading = withCaption)
                } ?: run { failures += "AI gave no usable text" }
            }
        }
        return PhotosDescribed(described, summarise(failures, files.size, "could not be described"))
    }

    /** One file keeps its own reason; several say how many went wrong and why the first did. */
    private fun summarise(failures: List<String>, total: Int, what: String): String? = when {
        failures.isEmpty() -> null
        total == 1 -> failures.first()
        else -> "${failures.size} of $total files $what: ${failures.first()}"
    }
}

/** The model ids behind one derived row, stored as `embedder + ocr + llm`. */
internal object ModelIds {
    private const val SEPARATOR = " + "
    private const val OCR_MODEL_PREFIX = "paddleocr"

    fun join(vararg ids: String?): String = ids.filterNotNull().joinToString(SEPARATOR)

    /** Keeps the OCR model id from an earlier pass when a later LLM-only pass rewrites `model_id`. */
    fun ocrModelIn(modelId: String): String? =
        modelId.split(SEPARATOR).getOrNull(1)?.takeIf { it.startsWith(OCR_MODEL_PREFIX) }
}
