package io.github.tebben.kist.backup

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import kotlin.concurrent.thread

/** A small stand-in for Google's sign-in and Drive on this machine: just the requests Kist makes, as documented. */
class FakeDrive : AutoCloseable {
    class Stored(val id: String, val name: String, val parent: String, val isFolder: Boolean, val bytes: ByteArray)
    class Request(val method: String, val path: String, val query: Map<String, String>, val headers: Map<String, String>, val body: ByteArray)
    class Answer(val code: Int, val body: ByteArray = ByteArray(0), val headers: Map<String, String> = emptyMap())
    private class Session(val name: String, val parent: String, val received: ByteArrayOutputStream = ByteArrayOutputStream(), var done: Answer? = null)

    private val server = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
    val url = "http://127.0.0.1:${server.localPort}"
    val files = LinkedHashMap<String, Stored>()
    private val sessions = HashMap<String, Session>()
    private var nextId = 1
    val requests = ArrayList<Request>()

    /** Sign-in answers to give, in order; after them the user has said yes. */
    val pending = ArrayDeque<String>()
    var grantedScope = "https://www.googleapis.com/auth/drive.file"
    var validToken = "access-1"
    var revoked = false

    /** Answers or drops a request instead of handling it; `null` handles it as usual. */
    var intercept: (Request) -> Answer? = { null }

    /** The request is handled, but its answer gets lost on the way. */
    var loseAnswer: (Request) -> Boolean = { false }

    /** Keeps only this much of the next piece of an upload. */
    var keepOnly: Int? = null
    var pageSize = 1000

    init {
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                socket.use { runCatching { serve(it) } }
            }
        }
    }

    override fun close() = server.close()

    private fun InputStream.line(): String {
        val out = StringBuilder()
        while (true) {
            val b = read()
            if (b == -1 || b == '\n'.code) return out.toString().trimEnd('\r')
            out.append(b.toChar())
        }
    }

    private fun params(text: String): Map<String, String> = text.split('&').filter { it.isNotEmpty() }
        .associate { URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('='), "UTF-8") }

    private fun serve(socket: Socket) {
        val input = socket.getInputStream().buffered()
        val (method, target) = input.line().split(' ')
        val headers = HashMap<String, String>()
        while (true) {
            val line = input.line()
            if (line.isEmpty()) break
            headers[line.substringBefore(':').lowercase()] = line.substringAfter(':').trim()
        }
        val body = input.readNBytes(headers["content-length"]?.toInt() ?: 0)
        val request = Request(method, target.substringBefore('?'), params(target.substringAfter('?', "")), headers, body)
        synchronized(this) {
            requests += request
            val answer = intercept(request) ?: handle(request)
            if (answer.code == DROP || loseAnswer(request)) return
            socket.getOutputStream().run {
                val extra = answer.headers.map { "${it.key}: ${it.value}\r\n" }.joinToString("")
                write("HTTP/1.1 ${answer.code} X\r\nConnection: close\r\nContent-Length: ${answer.body.size}\r\n$extra\r\n".toByteArray())
                write(answer.body)
                flush()
            }
        }
    }

    private fun json(code: Int, vararg fields: Pair<String, Any>) =
        Answer(code, JSONObject().apply { fields.forEach { put(it.first, it.second) } }.toString().toByteArray())

    private fun handle(r: Request): Answer = when {
        r.path == "/device/code" -> json(200, "device_code" to "dc", "user_code" to "GQVQ-JKEC", "verification_url" to "https://www.google.com/device", "expires_in" to 1800, "interval" to 5)
        r.path == "/token" -> token(params(r.body.toString(Charsets.UTF_8)))
        r.path == "/revoke" -> Answer(200).also { revoked = true }
        r.headers["authorization"] != "Bearer $validToken" -> error(401, "authError")
        r.path == "/about" -> json(200, "user" to JSONObject().put("emailAddress", "someone@example.com"))
        r.path == "/upload/files" -> openSession(JSONObject(r.body.toString(Charsets.UTF_8)))
        r.path.startsWith("/session/") -> upload(r, r.path.substringAfterLast('/'))
        r.method == "GET" && r.path == "/files" -> list(r)
        r.method == "POST" && r.path == "/files" -> JSONObject(r.body.toString(Charsets.UTF_8)).let {
            json(200, "id" to add(it.getString("name"), it.getJSONArray("parents").getString(0), true, ByteArray(0)))
        }
        r.method == "GET" -> files[r.path.substringAfterLast('/')]?.let { Answer(200, it.bytes) } ?: error(404, "notFound")
        r.method == "DELETE" -> if (files.remove(r.path.substringAfterLast('/')) != null) Answer(204) else error(404, "notFound")
        else -> error(400, "badRequest")
    }

    fun error(code: Int, reason: String) =
        json(code, "error" to JSONObject().put("code", code).put("errors", JSONArray().put(JSONObject().put("reason", reason))))

    private fun token(p: Map<String, String>): Answer {
        if (p["client_id"] != "id" || p["client_secret"] != "secret") return json(401, "error" to "invalid_client")
        if (p["grant_type"] == "refresh_token") {
            return if (revoked || p["refresh_token"] != "refresh") json(400, "error" to "invalid_grant")
            else json(200, "access_token" to validToken, "expires_in" to 3600)
        }
        pending.removeFirstOrNull()?.let { return json(if (it == "authorization_pending") 428 else 403, "error" to it) }
        return json(200, "access_token" to validToken, "refresh_token" to "refresh", "expires_in" to 3600, "scope" to grantedScope)
    }

    fun add(name: String, parent: String, isFolder: Boolean, bytes: ByteArray): String {
        val id = "f${nextId++}"
        files[id] = Stored(id, name, parent, isFolder, bytes)
        return id
    }

    private fun list(r: Request): Answer {
        val parent = r.query.getValue("q").substringAfter('\'').substringBefore('\'')
        val all = files.values.filter { it.parent == parent }
        val from = r.query["pageToken"]?.toInt() ?: 0
        val found = JSONArray()
        all.drop(from).take(pageSize).forEach {
            val type = if (it.isFolder) "application/vnd.google-apps.folder" else "application/octet-stream"
            found.put(JSONObject().put("id", it.id).put("name", it.name).put("mimeType", type).apply { if (!it.isFolder) put("size", "${it.bytes.size}") })
        }
        val body = JSONObject().put("files", found)
        if (from + pageSize < all.size) body.put("nextPageToken", "${from + pageSize}")
        return Answer(200, body.toString().toByteArray())
    }

    private fun openSession(meta: JSONObject): Answer {
        val id = "s${nextId++}"
        sessions[id] = Session(meta.getString("name"), meta.getJSONArray("parents").getString(0))
        return Answer(200, headers = mapOf("Location" to "$url/session/$id"))
    }

    private fun upload(r: Request, id: String): Answer {
        val session = sessions[id] ?: return error(404, "notFound")
        session.done?.let { return it }
        val range = r.headers.getValue("content-range").removePrefix("bytes ")
        if (!range.startsWith("*")) {
            val from = range.substringBefore('-').toInt()
            if (from != session.received.size()) return error(400, "badRange")
            if (r.body.size % (256 * 1024) != 0 && range.endsWith("/*")) return error(400, "badChunk")
            session.received.write(r.body, 0, minOf(r.body.size, keepOnly ?: r.body.size))
            keepOnly = null
        }
        val total = range.substringAfter('/').toIntOrNull()
        val size = session.received.size()
        if (total == size) {
            val file = add(session.name, session.parent, false, session.received.toByteArray())
            return json(200, "id" to file, "size" to "$size").also { session.done = it }
        }
        return Answer(308, headers = if (size > 0) mapOf("Range" to "bytes=0-${size - 1}") else emptyMap())
    }

    companion object {
        /** An answer that never comes: the connection drops. */
        const val DROP = -1
    }
}
