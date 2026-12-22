package io.github.tebben.kist.core.data.drive

import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Google no longer accepts Kist's sign-in: access was taken back, or not used for half a year. */
class DriveSignedOut : IOException("Google signed Kist out")

/** The Google account has no room left. */
class DriveFull : IOException("Google Drive is full")

/** Google's three addresses; tests point them at a stand-in. */
data class DriveEndpoints(
    val oauth: String = "https://oauth2.googleapis.com",
    val api: String = "https://www.googleapis.com/drive/v3",
    val upload: String = "https://www.googleapis.com/upload/drive/v3"
)

internal class DriveResponse(val code: Int, private val connection: HttpURLConnection, val errorBody: String) {
    fun header(name: String): String? = connection.getHeaderField(name)
    fun stream(): InputStream = connection.inputStream

    fun json(): JSONObject = try {
        JSONObject(stream().use { it.readBytes() }.toString(Charsets.UTF_8))
    } catch (e: JSONException) {
        throw IOException("Google sent an answer Kist does not understand", e)
    }

    /** Google's word for what went wrong, such as `storageQuotaExceeded` or `authorization_pending`. */
    val reason: String by lazy {
        runCatching {
            val body = JSONObject(errorBody)
            body.optString("error").takeIf { body.optJSONObject("error") == null }
                ?: body.getJSONObject("error").optJSONArray("errors")?.optJSONObject(0)?.optString("reason").orEmpty()
        }.getOrDefault("")
    }

    fun failure(): IOException = if (reason == "storageQuotaExceeded") DriveFull() else IOException("Google Drive answered $code")
}

/** One request without any library: [body] is sent as is. Never follows a redirect, so a token stays with Google. */
internal fun driveRequest(
    method: String,
    url: String,
    headers: Map<String, String> = emptyMap(),
    body: ByteArray? = null,
    length: Int = body?.size ?: 0
): DriveResponse {
    val connection = URL(url).openConnection() as HttpURLConnection
    connection.connectTimeout = 20_000
    connection.readTimeout = 60_000
    connection.instanceFollowRedirects = false
    connection.requestMethod = method
    headers.forEach(connection::setRequestProperty)
    if (body != null) {
        connection.doOutput = true
        connection.setFixedLengthStreamingMode(length)
        connection.outputStream.use { it.write(body, 0, length) }
    }
    val code = connection.responseCode
    val error = if (code >= 400) connection.errorStream?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty() else ""
    return DriveResponse(code, connection, error)
}

internal fun formBody(vararg fields: Pair<String, String>): ByteArray =
    fields.joinToString("&") { (key, value) -> "$key=${urlEncode(value)}" }.toByteArray(Charsets.US_ASCII)

internal fun urlEncode(value: String): String = URLEncoder.encode(value, "UTF-8")
