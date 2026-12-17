package io.github.tebben.kist.core.data.models

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import io.github.tebben.kist.core.engine.ArtifactMatchResult
import io.github.tebben.kist.core.engine.ModelArtifactMatcher
import io.github.tebben.kist.core.engine.ModelCatalog
import io.github.tebben.kist.core.engine.ModelStorageBackend
import io.github.tebben.kist.core.engine.Sha256Verifier
import io.github.tebben.kist.core.model.InstalledArtifactRecord
import io.github.tebben.kist.core.model.InstalledModelRecord
import io.github.tebben.kist.core.model.LocalModelInfo
import io.github.tebben.kist.core.model.ModelArtifactSpec
import io.github.tebben.kist.core.model.ModelInstallSource
import io.github.tebben.kist.core.model.ModelTransferFailure
import io.github.tebben.kist.core.model.ModelTransferProgress
import io.github.tebben.kist.core.model.ModelTransferResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Manages app-private model artifact storage under `filesDir/models/<modelId>/`,
 * isolated from immutable `raw_memories` and `filesDir/media/`.
 */
class ModelFileStore(
    private val context: Context,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : ModelStorageBackend {

    private val modelsRoot: File
        get() = File(context.filesDir, MODELS_DIR_NAME).apply { mkdirs() }

    override fun getInstalledRecord(modelId: String): InstalledModelRecord? {
        val spec = ModelCatalog.findById(modelId) ?: return null
        val modelDir = modelDir(modelId)
        val manifest = readManifest(modelDir) ?: return null

        val byName = manifest.artifacts.associateBy { it.localFileName }
        val verifiedArtifacts = mutableListOf<InstalledArtifactRecord>()
        for (required in spec.artifacts) {
            val recorded = byName[required.localFileName] ?: return null
            val file = File(modelDir, required.localFileName)
            if (!file.isFile || file.length() <= 0L) return null
            verifiedArtifacts += recorded.copy(sizeBytes = file.length())
        }

        return manifest.copy(artifacts = verifiedArtifacts)
    }

    override fun listInstalledRecords(): Map<String, InstalledModelRecord> = buildMap {
        for (model in ModelCatalog.defaultModels) {
            getInstalledRecord(model.id)?.let { put(model.id, it) }
        }
    }

    override fun listPartialArtifacts(modelId: String): List<String> {
        val spec = ModelCatalog.findById(modelId) ?: return emptyList()
        val modelDir = modelDir(modelId)
        if (!modelDir.isDirectory) return emptyList()
        return spec.artifacts
            .map { it.localFileName }
            .filter { name -> File(modelDir, name).let { it.isFile && it.length() > 0L } }
    }

    override fun resolveModelDirPath(modelId: String): String? {
        if (getInstalledRecord(modelId) == null) return null
        return modelDir(modelId).takeIf { it.isDirectory }?.absolutePath
    }

    override fun deleteModel(modelId: String): Boolean {
        val dir = modelDir(modelId)
        if (!dir.exists()) return false
        return dir.deleteRecursively()
    }

    /** Removes on-disk directories of retired catalog models (e.g. EmbeddingGemma 300M after ADR 0016). */
    fun cleanUpRetiredModels() {
        for (modelId in ModelCatalog.retiredModelIds) {
            deleteModel(modelId)
        }
    }

    override fun totalInstalledModelBytes(): Long {
        val root = File(context.filesDir, MODELS_DIR_NAME)
        if (!root.exists()) return 0L
        return root.walkTopDown()
            .filter { it.isFile && !it.name.endsWith(PART_SUFFIX) && !it.name.endsWith(TMP_SUFFIX) && it.name != MANIFEST_FILE_NAME }
            .sumOf { it.length() }
    }

    fun preparePartFile(modelId: String, localFileName: String): File {
        val dir = modelDir(modelId).apply { mkdirs() }
        return File(dir, "$localFileName$PART_SUFFIX")
    }

    @Throws(IOException::class)
    fun promotePartFile(modelId: String, partFile: File, localFileName: String) {
        val target = File(modelDir(modelId).apply { mkdirs() }, localFileName)
        Files.move(partFile.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
    }

    fun recordInstalledArtifacts(
        model: LocalModelInfo,
        source: ModelInstallSource,
        artifacts: List<InstalledArtifactRecord>
    ): InstalledModelRecord? {
        val dir = modelDir(model.id).apply { mkdirs() }
        val existing = readManifest(dir)?.artifacts.orEmpty()
            .filter { rec -> File(dir, rec.localFileName).let { it.isFile && it.length() > 0L } }
            .associateBy { it.localFileName }
            .toMutableMap()

        for (artifact in artifacts) {
            existing[artifact.localFileName] = artifact
        }

        val ordered = model.artifacts.mapNotNull { existing[it.localFileName] }
        val nowIso = LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)
        val record = InstalledModelRecord(
            modelId = model.id,
            source = source,
            installedAtIso = nowIso,
            artifacts = ordered
        )
        writeManifest(dir, record)
        return getInstalledRecord(model.id)
    }

    /**
     * Imports user-selected SAF documents offline into `filesDir/models/<modelId>/`,
     * validating filenames/extensions, computing SHA-256 digests, and cleaning `.part` files on failure.
     */
    suspend fun importFromUris(
        model: LocalModelInfo,
        uris: List<Uri>,
        onProgress: suspend (ModelTransferProgress) -> Unit
    ): ModelTransferResult = withContext(ioDispatcher) {
        if (uris.isEmpty()) {
            return@withContext ModelTransferResult.Failure(
                ModelTransferFailure.InvalidArtifact("", "No files selected.")
            )
        }

        data class PlannedImport(val uri: Uri, val displayName: String, val size: Long, val spec: ModelArtifactSpec)

        val planned = mutableListOf<PlannedImport>()
        val seenTargets = mutableSetOf<String>()

        for (uri in uris) {
            val (displayName, size) = queryDisplayMeta(uri)
            when (val match = ModelArtifactMatcher.match(model, displayName)) {
                is ArtifactMatchResult.Rejected -> {
                    return@withContext ModelTransferResult.Failure(
                        ModelTransferFailure.InvalidArtifact(displayName, match.reason)
                    )
                }
                is ArtifactMatchResult.Matched -> {
                    if (!seenTargets.add(match.spec.localFileName)) {
                        return@withContext ModelTransferResult.Failure(
                            ModelTransferFailure.InvalidArtifact(
                                displayName,
                                "Multiple selected files map to ${match.spec.localFileName}."
                            )
                        )
                    }
                    val effectiveSize = if (size > 0L) size else match.spec.expectedBytes
                    planned += PlannedImport(uri, displayName, effectiveSize, match.spec)
                }
            }
        }

        val totalExpectedBytes = planned.sumOf { it.size.coerceAtLeast(0L) }
        var completedBytes = 0L
        val importedRecords = mutableListOf<InstalledArtifactRecord>()

        for ((index, item) in planned.withIndex()) {
            val partFile = preparePartFile(model.id, item.spec.localFileName)
            try {
                val digest = MessageDigest.getInstance("SHA-256")
                val buffer = ByteArray(STREAM_BUFFER_BYTES)
                var fileBytes = 0L
                var lastProgressAt = 0L

                val input = context.contentResolver.openInputStream(item.uri)
                    ?: return@withContext ModelTransferResult.Failure(
                        ModelTransferFailure.IoError("Unable to open ${item.displayName}.")
                    )

                input.use { stream ->
                    partFile.outputStream().use { out ->
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = stream.read(buffer)
                            if (read <= 0) break
                            out.write(buffer, 0, read)
                            digest.update(buffer, 0, read)
                            fileBytes += read

                            val now = System.currentTimeMillis()
                            if (now - lastProgressAt >= PROGRESS_THROTTLE_MS) {
                                lastProgressAt = now
                                onProgress(
                                    ModelTransferProgress(
                                        bytesTransferred = completedBytes + fileBytes,
                                        totalBytes = maxOf(totalExpectedBytes, completedBytes + fileBytes),
                                        currentFileName = item.spec.localFileName,
                                        fileIndex = index + 1,
                                        fileCount = planned.size
                                    )
                                )
                            }
                        }
                        out.flush()
                    }
                }

                if (fileBytes <= 0L) {
                    return@withContext ModelTransferResult.Failure(
                        ModelTransferFailure.InvalidArtifact(item.displayName, "Selected file is empty.")
                    )
                }

                val actualSha256 = toHex(digest.digest())
                val expectedSha256 = item.spec.expectedSha256
                if (expectedSha256 != null && !Sha256Verifier.matches(actualSha256, expectedSha256)) {
                    return@withContext ModelTransferResult.Failure(
                        ModelTransferFailure.ChecksumMismatch(
                            fileName = item.spec.localFileName,
                            expected = expectedSha256,
                            actual = actualSha256
                        )
                    )
                }

                promotePartFile(model.id, partFile, item.spec.localFileName)
                completedBytes += fileBytes
                onProgress(
                    ModelTransferProgress(
                        bytesTransferred = completedBytes,
                        totalBytes = maxOf(totalExpectedBytes, completedBytes),
                        currentFileName = item.spec.localFileName,
                        fileIndex = index + 1,
                        fileCount = planned.size
                    )
                )
                importedRecords += InstalledArtifactRecord(
                    localFileName = item.spec.localFileName,
                    sizeBytes = fileBytes,
                    sha256 = actualSha256
                )
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: IOException) {
                return@withContext ModelTransferResult.Failure(
                    ModelTransferFailure.IoError(e.message ?: "Failed reading ${item.displayName}")
                )
            } catch (e: SecurityException) {
                return@withContext ModelTransferResult.Failure(
                    ModelTransferFailure.IoError(e.message ?: "Permission denied for ${item.displayName}")
                )
            } finally {
                if (partFile.exists()) {
                    partFile.delete()
                }
            }
        }

        val fullRecord = recordInstalledArtifacts(model, ModelInstallSource.SIDELOAD, importedRecords)
        if (fullRecord != null) {
            ModelTransferResult.Success(fullRecord)
        } else {
            val present = listPartialArtifacts(model.id)
            val missing = model.artifacts.map { it.localFileName }.filter { it !in present }
            ModelTransferResult.PartialImport(importedFiles = present, missingFiles = missing)
        }
    }

    private fun queryDisplayMeta(uri: Uri): Pair<String, Long> {
        var displayName = uri.lastPathSegment?.substringAfterLast('/').orEmpty()
        var size = -1L
        runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0) {
                        cursor.getString(nameIdx)?.takeIf { it.isNotBlank() }?.let { displayName = it }
                    }
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        size = cursor.getLong(sizeIdx)
                    }
                }
            }
        }
        return displayName to size
    }

    private fun modelDir(modelId: String): File = File(modelsRoot, modelId)

    private fun readManifest(modelDir: File): InstalledModelRecord? {
        val file = File(modelDir, MANIFEST_FILE_NAME)
        if (!file.isFile) return null
        return runCatching {
            val root = JSONObject(file.readText())
            val modelId = root.getString("model_id")
            val source = runCatching {
                ModelInstallSource.valueOf(root.optString("source", ModelInstallSource.NONE.name))
            }.getOrDefault(ModelInstallSource.NONE)
            val installedAtIso = root.optString("installed_at_iso", "")
            val arr = root.optJSONArray("artifacts") ?: JSONArray()
            val artifacts = List(arr.length()) { idx ->
                val obj = arr.getJSONObject(idx)
                InstalledArtifactRecord(
                    localFileName = obj.getString("file_name"),
                    sizeBytes = obj.getLong("size_bytes"),
                    sha256 = obj.getString("sha256")
                )
            }
            InstalledModelRecord(
                modelId = modelId,
                source = source,
                installedAtIso = installedAtIso,
                artifacts = artifacts
            )
        }.getOrNull()
    }

    private fun writeManifest(modelDir: File, record: InstalledModelRecord) {
        val root = JSONObject().apply {
            put("model_id", record.modelId)
            put("source", record.source.name)
            put("installed_at_iso", record.installedAtIso)
            put(
                "artifacts",
                JSONArray().apply {
                    for (art in record.artifacts) {
                        put(
                            JSONObject().apply {
                                put("file_name", art.localFileName)
                                put("size_bytes", art.sizeBytes)
                                put("sha256", art.sha256)
                            }
                        )
                    }
                }
            )
        }
        val tmp = File(modelDir, "$MANIFEST_FILE_NAME$TMP_SUFFIX")
        val target = File(modelDir, MANIFEST_FILE_NAME)
        tmp.writeText(root.toString(2))
        Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
    }

    private fun toHex(bytes: ByteArray): String = buildString(bytes.size * 2) {
        for (b in bytes) {
            val v = b.toInt() and 0xff
            append(HEX_CHARS[v ushr 4])
            append(HEX_CHARS[v and 0x0f])
        }
    }

    companion object {
        const val MODELS_DIR_NAME = "models"
        private const val MANIFEST_FILE_NAME = "manifest.json"
        private const val PART_SUFFIX = ".part"
        private const val TMP_SUFFIX = ".tmp"
        private const val STREAM_BUFFER_BYTES = 64 * 1024
        private const val PROGRESS_THROTTLE_MS = 100L
        private const val HEX_CHARS = "0123456789abcdef"
    }
}
