package io.github.tebben.kist.core.data.models

import io.github.tebben.kist.core.engine.Sha256Verifier
import io.github.tebben.kist.core.model.InstalledArtifactRecord
import io.github.tebben.kist.core.model.LocalModelInfo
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
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Zero-dependency HTTPS downloader for Hugging Face model artifacts using `HttpURLConnection`.
 * Enforces HTTPS across all redirects, strips Bearer tokens before CDN hops, and verifies SHA-256.
 */
class HuggingFaceModelDownloader(
    private val fileStore: ModelFileStore,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {

    suspend fun downloadModel(
        model: LocalModelInfo,
        hfToken: String?,
        onProgress: suspend (ModelTransferProgress) -> Unit
    ): ModelTransferResult = withContext(ioDispatcher) {
        if (model.artifacts.isEmpty()) {
            return@withContext ModelTransferResult.Failure(ModelTransferFailure.UnknownModel(model.id))
        }

        val cleanToken = hfToken?.trim()?.takeIf { it.isNotEmpty() }
        val estimatedTotalBytes = model.artifacts.sumOf { it.expectedBytes.coerceAtLeast(0L) }
        var completedBytes = 0L
        val installedArtifacts = mutableListOf<InstalledArtifactRecord>()

        for ((index, spec) in model.artifacts.withIndex()) {
            val partFile = fileStore.preparePartFile(model.id, spec.localFileName)
            var conn: HttpURLConnection? = null
            try {
                val opened = openFollowingHttpsRedirects(
                    initialUrl = spec.downloadUrl,
                    hfToken = cleanToken
                )
                if (opened is OpenResult.Failed) {
                    return@withContext ModelTransferResult.Failure(
                        when (opened.failure) {
                            is OpenFailure.Auth -> ModelTransferFailure.AuthRequired(model.displayName)
                            is OpenFailure.NotFound -> ModelTransferFailure.NotFound(spec.localFileName)
                            is OpenFailure.Network -> ModelTransferFailure.NetworkError(opened.failure.detail)
                        }
                    )
                }

                val active = opened as OpenResult.Connected
                conn = active.connection
                val contentLength = active.connection.contentLengthLong
                    .takeIf { it > 0L }
                    ?: active.linkedSize
                    ?: spec.expectedBytes

                val totalBytes = maxOf(estimatedTotalBytes, completedBytes + contentLength)
                val digest = MessageDigest.getInstance("SHA-256")
                val buffer = ByteArray(STREAM_BUFFER_BYTES)
                var fileBytes = 0L
                var lastProgressAt = 0L

                active.connection.inputStream.use { input ->
                    partFile.outputStream().use { output ->
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            digest.update(buffer, 0, read)
                            fileBytes += read

                            val now = System.currentTimeMillis()
                            if (now - lastProgressAt >= PROGRESS_THROTTLE_MS) {
                                lastProgressAt = now
                                onProgress(
                                    ModelTransferProgress(
                                        bytesTransferred = completedBytes + fileBytes,
                                        totalBytes = maxOf(totalBytes, completedBytes + fileBytes),
                                        currentFileName = spec.localFileName,
                                        fileIndex = index + 1,
                                        fileCount = model.artifacts.size
                                    )
                                )
                            }
                        }
                        output.flush()
                    }
                }

                val actualSha256 = toHex(digest.digest())
                val expectedSha256 = spec.expectedSha256
                    ?: Sha256Verifier.normalizeHexHash(active.linkedEtag)
                if (expectedSha256 != null && !Sha256Verifier.matches(actualSha256, expectedSha256)) {
                    return@withContext ModelTransferResult.Failure(
                        ModelTransferFailure.ChecksumMismatch(
                            fileName = spec.localFileName,
                            expected = expectedSha256,
                            actual = actualSha256
                        )
                    )
                }

                fileStore.promotePartFile(model.id, partFile, spec.localFileName)
                completedBytes += fileBytes
                onProgress(
                    ModelTransferProgress(
                        bytesTransferred = completedBytes,
                        totalBytes = maxOf(totalBytes, completedBytes),
                        currentFileName = spec.localFileName,
                        fileIndex = index + 1,
                        fileCount = model.artifacts.size
                    )
                )
                installedArtifacts += InstalledArtifactRecord(
                    localFileName = spec.localFileName,
                    sizeBytes = fileBytes,
                    sha256 = actualSha256
                )
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: IOException) {
                return@withContext ModelTransferResult.Failure(
                    ModelTransferFailure.NetworkError(e.message ?: "I/O error downloading ${spec.localFileName}")
                )
            } finally {
                conn?.disconnect()
                if (partFile.exists()) {
                    partFile.delete()
                }
            }
        }

        val record = fileStore.recordInstalledArtifacts(
            model = model,
            source = ModelInstallSource.HUGGING_FACE,
            artifacts = installedArtifacts
        )
        return@withContext if (record != null) {
            ModelTransferResult.Success(record)
        } else {
            ModelTransferResult.Failure(ModelTransferFailure.IoError("Failed finalizing model manifest."))
        }
    }

    private fun openFollowingHttpsRedirects(
        initialUrl: String,
        hfToken: String?
    ): OpenResult {
        var currentUrl = URL(initialUrl)
        var linkedEtag: String? = null
        var linkedSize: Long? = null

        for (hop in 0..MAX_REDIRECT_HOPS) {
            if (!currentUrl.protocol.equals("https", ignoreCase = true)) {
                return OpenResult.Failed(OpenFailure.Network("Refusing non-HTTPS URL: ${currentUrl.protocol}"))
            }

            val conn = (currentUrl.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                requestMethod = "GET"
                setRequestProperty("User-Agent", USER_AGENT)
                // Never forward Hugging Face Bearer tokens onto redirected CDN/S3 hosts.
                if (hfToken != null && isHuggingFaceHost(currentUrl.host)) {
                    setRequestProperty("Authorization", "Bearer $hfToken")
                }
            }

            val code = try {
                conn.responseCode
            } catch (e: IOException) {
                conn.disconnect()
                throw e
            }

            if (isHuggingFaceHost(currentUrl.host)) {
                conn.getHeaderField("X-Linked-Etag")?.takeIf { tag -> tag.isNotBlank() }?.let { tag ->
                    linkedEtag = tag
                }
                conn.getHeaderField("X-Linked-Size")?.toLongOrNull()?.takeIf { sz -> sz > 0L }?.let { sz ->
                    linkedSize = sz
                }
            }
            when (code) {
                HttpURLConnection.HTTP_OK -> {
                    return OpenResult.Connected(conn, linkedEtag, linkedSize)
                }
                HttpURLConnection.HTTP_MOVED_PERM,
                HttpURLConnection.HTTP_MOVED_TEMP,
                HttpURLConnection.HTTP_SEE_OTHER,
                307,
                308 -> {
                    val location = conn.getHeaderField("Location")
                    conn.disconnect()
                    if (location.isNullOrBlank()) {
                        return OpenResult.Failed(OpenFailure.Network("Redirect missing Location header"))
                    }
                    currentUrl = URL(currentUrl, location)
                }
                HttpURLConnection.HTTP_UNAUTHORIZED,
                HttpURLConnection.HTTP_FORBIDDEN -> {
                    conn.disconnect()
                    return OpenResult.Failed(OpenFailure.Auth)
                }
                HttpURLConnection.HTTP_NOT_FOUND -> {
                    conn.disconnect()
                    return OpenResult.Failed(OpenFailure.NotFound)
                }
                else -> {
                    conn.disconnect()
                    return OpenResult.Failed(OpenFailure.Network("HTTP $code"))
                }
            }
        }

        return OpenResult.Failed(OpenFailure.Network("Exceeded maximum HTTPS redirects ($MAX_REDIRECT_HOPS)"))
    }

    private fun isHuggingFaceHost(host: String?): Boolean =
        host.equals("huggingface.co", ignoreCase = true) ||
            host.equals("hf.co", ignoreCase = true)

    private fun toHex(bytes: ByteArray): String = buildString(bytes.size * 2) {
        for (b in bytes) {
            val v = b.toInt() and 0xff
            append(HEX_CHARS[v ushr 4])
            append(HEX_CHARS[v and 0x0f])
        }
    }

    private sealed interface OpenFailure {
        data object Auth : OpenFailure
        data object NotFound : OpenFailure
        data class Network(val detail: String) : OpenFailure
    }

    private sealed interface OpenResult {
        data class Connected(
            val connection: HttpURLConnection,
            val linkedEtag: String?,
            val linkedSize: Long?
        ) : OpenResult
        data class Failed(val failure: OpenFailure) : OpenResult
    }

    companion object {
        private const val MAX_REDIRECT_HOPS = 6
        private const val CONNECT_TIMEOUT_MS = 20_000
        private const val READ_TIMEOUT_MS = 60_000
        private const val STREAM_BUFFER_BYTES = 64 * 1024
        private const val PROGRESS_THROTTLE_MS = 100L
        private const val USER_AGENT = "Kist-Android/0.1 (FOSS; Offline-First)"
        private const val HEX_CHARS = "0123456789abcdef"
    }
}
