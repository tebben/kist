package io.github.tebben.kist.core.data.drive

import io.github.tebben.kist.core.data.AbortableOutput
import io.github.tebben.kist.core.data.BackupFolder
import org.json.JSONArray
import org.json.JSONObject
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** Requests to Google Drive with the token added, renewed when it ran out, and tried again when Google is busy. */
class DriveClient(
    private val auth: DriveAuth,
    internal val endpoints: DriveEndpoints = DriveEndpoints(),
    private val pause: (Long) -> Unit = Thread::sleep
) {
    internal fun send(
        method: String,
        url: String,
        headers: Map<String, String> = emptyMap(),
        body: ByteArray? = null
    ): DriveResponse {
        var renewed = false
        return retrying {
            val response = driveRequest(method, url, headers + bearer(), body)
            if (response.code != 401) return@retrying response
            if (renewed) throw DriveSignedOut()
            renewed = true
            auth.token(renew = true)
            driveRequest(method, url, headers + bearer(), body)
        }
    }

    /** Runs [request] again after a dropped connection or a "try later", a few times and ever slower. */
    internal fun retrying(request: () -> DriveResponse): DriveResponse {
        var attempt = 0
        while (true) {
            val last = attempt++ >= MAX_RETRIES
            try {
                val response = request()
                if (last || !response.isBusy()) return response
            } catch (e: IOException) {
                if (last || e is DriveSignedOut) throw e
            }
            pause(1000L shl attempt)
        }
    }

    internal fun bearer() = mapOf("Authorization" to "Bearer ${auth.token()}")

    private fun DriveResponse.isBusy() =
        code >= 500 || code == 429 || code == 403 && (reason == "rateLimitExceeded" || reason == "userRateLimitExceeded")

    private companion object {
        const val MAX_RETRIES = 4
    }
}

/**
 * A folder on Google Drive as a place for the automatic backup. Drive allows two files with one name (a retried
 * request can make them), so everything here works on all files of a name.
 */
class DriveBackupFolder(private val client: DriveClient, private val folderId: String = "root") : BackupFolder {
    private class Child(val id: String, val name: String, val isFolder: Boolean, val size: Long?)

    private var children: MutableList<Child>? = null

    private fun children(refresh: Boolean = false): MutableList<Child> {
        children?.let { if (!refresh) return it }
        val found = ArrayList<Child>()
        var page: String? = null
        do {
            val query = urlEncode("'$folderId' in parents and trashed = false")
            val next = page?.let { "&pageToken=${urlEncode(it)}" }.orEmpty()
            val response = client.send(
                "GET",
                "${client.endpoints.api}/files?q=$query&orderBy=createdTime&pageSize=1000&fields=nextPageToken,files(id,name,mimeType,size)$next"
            )
            if (response.code != 200) throw response.failure()
            val json = response.json()
            val files = json.optJSONArray("files") ?: JSONArray()
            for (i in 0 until files.length()) {
                val file = files.getJSONObject(i)
                found += Child(
                    id = file.getString("id"),
                    name = file.getString("name"),
                    isFolder = file.optString("mimeType") == FOLDER_TYPE,
                    size = file.optString("size").toLongOrNull()
                )
            }
            page = json.optString("nextPageToken").ifEmpty { null }
        } while (page != null)
        children = found
        return found
    }

    override fun list(): List<BackupFolder.Entry> =
        children(refresh = true).filterNot { it.isFolder }.distinctBy { it.name }.map { BackupFolder.Entry(it.name, it.size) }

    override fun create(name: String): OutputStream {
        delete(name)
        return DriveUpload(client, name, folderId) { id, size -> children().add(Child(id, name, isFolder = false, size)) }
    }

    override fun open(name: String): InputStream {
        val child = children().firstOrNull { it.name == name && !it.isFolder } ?: throw FileNotFoundException(name)
        val response = client.send("GET", "${client.endpoints.api}/files/${child.id}?alt=media")
        if (response.code != 200) throw response.failure()
        return response.stream()
    }

    override fun delete(name: String) {
        children().filter { it.name == name && !it.isFolder }.forEach { child ->
            val response = client.send("DELETE", "${client.endpoints.api}/files/${child.id}")
            if (response.code !in 200..299 && response.code != 404) throw response.failure()
            children().remove(child)
        }
    }

    override fun folder(name: String, create: Boolean): BackupFolder? {
        children().firstOrNull { it.name == name && it.isFolder }?.let { return DriveBackupFolder(client, it.id) }
        if (!create) return null
        val body = JSONObject().put("name", name).put("mimeType", FOLDER_TYPE).put("parents", JSONArray().put(folderId))
        val response = client.send(
            "POST", "${client.endpoints.api}/files?fields=id", mapOf("Content-Type" to JSON_TYPE), body.toString().toByteArray()
        )
        if (response.code != 200) throw response.failure()
        val id = response.json().getString("id")
        children().add(Child(id, name, isFolder = true, size = null))
        return DriveBackupFolder(client, id)
    }

    internal companion object {
        const val FOLDER_TYPE = "application/vnd.google-apps.folder"
        const val JSON_TYPE = "application/json; charset=UTF-8"
    }
}

/**
 * One resumable upload: 8 MiB at a time, so a dropped connection costs one piece and not the whole video. The file
 * shows up on Drive only when [close] has sent the last piece.
 */
private class DriveUpload(
    private val client: DriveClient,
    private val name: String,
    private val folderId: String,
    private val onDone: (id: String, size: Long) -> Unit
) : OutputStream(), AbortableOutput {
    private val piece = ByteArray(PIECE_BYTES)
    private var filled = 0
    private var sent = 0L
    private var session: String? = null
    private var closed = false

    override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

    override fun write(b: ByteArray, off: Int, len: Int) {
        var from = off
        var left = len
        while (left > 0) {
            // Held back until more comes, so the last piece is never empty.
            if (filled == piece.size) sendPiece(last = false)
            val n = minOf(left, piece.size - filled)
            System.arraycopy(b, from, piece, filled, n)
            filled += n
            from += n
            left -= n
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        val done = sendPiece(last = true) ?: throw IOException("Google Drive did not finish $name")
        val size = done.optString("size").toLongOrNull()
        if (size != null && size != sent) throw IOException("Google Drive kept $size of $sent bytes")
        onDone(done.getString("id"), sent)
    }

    private fun openSession(): String {
        val body = JSONObject().put("name", name).put("parents", JSONArray().put(folderId))
        val response = client.send(
            "POST",
            "${client.endpoints.upload}/files?uploadType=resumable&fields=id,size",
            mapOf("Content-Type" to DriveBackupFolder.JSON_TYPE, "X-Upload-Content-Type" to "application/octet-stream"),
            body.toString().toByteArray()
        )
        if (response.code != 200) throw response.failure()
        return response.header("Location") ?: throw IOException("Google Drive did not start the upload")
    }

    /** Sends what is in [piece]; returns the finished file after the [last] one. */
    private fun sendPiece(last: Boolean): JSONObject? {
        val url = session ?: openSession().also { session = it }
        val end = sent + filled
        val total = if (last) end.toString() else "*"
        var from = sent
        var asked = false
        val response = client.retrying {
            // After a failure, ask how much arrived: sending bytes twice would be refused.
            if (asked) {
                val state = client.send("PUT", url, mapOf("Content-Range" to "bytes */$total"), ByteArray(0))
                if (state.code != 308) return@retrying state
                from = state.keptUntil()
                if (from !in sent..end) throw IOException("Google Drive lost part of $name")
                if (from == end && !last) return@retrying state
            }
            asked = true
            while (true) {
                val part = piece.copyOfRange((from - sent).toInt(), filled)
                val range = if (part.isEmpty()) "bytes */$total" else "bytes $from-${end - 1}/$total"
                val answer = driveRequest("PUT", url, client.bearer() + ("Content-Range" to range), part)
                if (answer.code != 308) return@retrying answer
                // Google may keep only the start of a piece; go on after what it has.
                val kept = answer.keptUntil()
                if (kept == end && !last) return@retrying answer
                if (kept !in from + 1..end) throw IOException("Google Drive lost part of $name")
                from = kept
            }
            @Suppress("UNREACHABLE_CODE") // The compiler wants a value after the loop.
            error("unreachable")
        }
        val finished = when {
            response.code == 200 || response.code == 201 -> response.json()
            response.code == 308 && !last -> null
            else -> throw response.failure()
        }
        sent = end
        filled = 0
        return finished
    }

    private fun DriveResponse.keptUntil(): Long = header("Range")?.substringAfterLast('-')?.toLongOrNull()?.plus(1) ?: 0L

    /** Leaves the upload unfinished; Google drops what it has after a week. */
    override fun abort() {
        closed = true
    }

    private companion object {
        /** A multiple of 256 KiB, as Google asks. */
        const val PIECE_BYTES = 8 * 1024 * 1024
    }
}
