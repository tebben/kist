package io.github.tebben.kist.core.data.drive

import android.content.Context
import android.util.Base64
import io.github.tebben.kist.core.data.SecretWrapper
import java.io.IOException
import java.security.GeneralSecurityException

/** The code the user types on Google's page, and where that page is. */
data class DriveSignInCode(
    val userCode: String,
    val page: String,
    val intervalSeconds: Long,
    val expiresInSeconds: Long,
    internal val deviceCode: String
)

sealed interface DriveSignInStep {
    data object Waiting : DriveSignInStep

    /** Google asks for more time between questions. */
    data object SlowDown : DriveSignInStep
    data object Refused : DriveSignInStep
    data object Expired : DriveSignInStep
    data class Done(val account: String) : DriveSignInStep
}

/**
 * Signs in to Google with a code on Google's own page (OAuth for devices), because that needs neither Play services
 * nor the user's password in Kist. The only access asked for is `drive.file`: files Kist made itself.
 *
 * The refresh token is kept wrapped by the Android Keystore; the access token only in memory.
 */
class DriveAuth(
    context: Context,
    private val clientId: String,
    private val clientSecret: String,
    private val secrets: SecretWrapper,
    private val endpoints: DriveEndpoints = DriveEndpoints(),
    private val now: () -> Long = System::currentTimeMillis
) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private var accessToken: String? = null
    private var accessUntil = 0L

    /** False in a build made without Google's client id. */
    val isConfigured: Boolean get() = clientId.isNotBlank() && clientSecret.isNotBlank()
    val account: String? get() = prefs.getString(KEY_ACCOUNT, null)

    fun startSignIn(): DriveSignInCode {
        val response = post("/device/code", "client_id" to clientId, "scope" to SCOPE)
        if (response.code != 200) throw response.failure()
        val json = response.json()
        return DriveSignInCode(
            userCode = json.getString("user_code"),
            page = json.optString("verification_url").ifEmpty { "https://www.google.com/device" },
            intervalSeconds = json.optLong("interval", 5),
            expiresInSeconds = json.optLong("expires_in", 1800),
            deviceCode = json.getString("device_code")
        )
    }

    /** Asks once whether the user has finished; call again after the interval while it is [DriveSignInStep.Waiting]. */
    fun checkSignIn(code: DriveSignInCode): DriveSignInStep {
        val response = post(
            "/token",
            "client_id" to clientId,
            "client_secret" to clientSecret,
            "device_code" to code.deviceCode,
            "grant_type" to "urn:ietf:params:oauth:grant-type:device_code"
        )
        if (response.code != 200) {
            return when (response.reason) {
                "authorization_pending" -> DriveSignInStep.Waiting
                "slow_down" -> DriveSignInStep.SlowDown
                "access_denied" -> DriveSignInStep.Refused
                "expired_token", "invalid_grant" -> DriveSignInStep.Expired
                else -> throw response.failure()
            }
        }
        val json = response.json()
        // The user can untick the one box on Google's page and still go on.
        if (SCOPE !in json.optString("scope").split(' ')) return DriveSignInStep.Refused
        val access = json.getString("access_token")
        val refresh = json.getString("refresh_token")
        val account = readAccount(access)
        prefs.edit()
            .putString(KEY_REFRESH, Base64.encodeToString(secrets.wrap(refresh.toByteArray()), Base64.NO_WRAP))
            .putString(KEY_ACCOUNT, account)
            .apply()
        remember(access, json.optLong("expires_in", 3600))
        return DriveSignInStep.Done(account)
    }

    /** A token for the next request; [renew] when Google just refused the last one. */
    @Synchronized
    internal fun token(renew: Boolean = false): String {
        accessToken?.takeIf { !renew && now() < accessUntil }?.let { return it }
        val refresh = refreshToken() ?: throw DriveSignedOut()
        val response = post(
            "/token",
            "client_id" to clientId,
            "client_secret" to clientSecret,
            "refresh_token" to refresh,
            "grant_type" to "refresh_token"
        )
        if (response.code != 200) throw if (response.reason == "invalid_grant") DriveSignedOut() else response.failure()
        val json = response.json()
        return json.getString("access_token").also { remember(it, json.optLong("expires_in", 3600)) }
    }

    /** Forgets the account here, and at Google when it can be reached. */
    fun signOut() {
        val refresh = refreshToken()
        prefs.edit().clear().apply()
        accessToken = null
        if (refresh != null) {
            try {
                post("/revoke", "token" to refresh)
            } catch (_: IOException) {
            }
        }
    }

    private fun refreshToken(): String? {
        val wrapped = prefs.getString(KEY_REFRESH, null) ?: return null
        return try {
            secrets.unwrap(Base64.decode(wrapped, Base64.NO_WRAP)).toString(Charsets.UTF_8)
        } catch (_: GeneralSecurityException) {
            null // The Keystore key is gone; signing in again makes a new one.
        }
    }

    private fun remember(token: String, seconds: Long) {
        accessToken = token
        accessUntil = now() + (seconds - 60).coerceAtLeast(0) * 1000
    }

    /** Only for showing which account it is; a sign-in does not fail on it. */
    private fun readAccount(access: String): String = try {
        val response = driveRequest("GET", "${endpoints.api}/about?fields=user(emailAddress)", mapOf("Authorization" to "Bearer $access"))
        if (response.code == 200) response.json().optJSONObject("user")?.optString("emailAddress").orEmpty() else ""
    } catch (_: IOException) {
        ""
    }

    private fun post(path: String, vararg fields: Pair<String, String>): DriveResponse =
        driveRequest("POST", endpoints.oauth + path, mapOf("Content-Type" to "application/x-www-form-urlencoded"), formBody(*fields))

    private companion object {
        const val SCOPE = "https://www.googleapis.com/auth/drive.file"
        const val PREFS_NAME = "kist_drive"
        const val KEY_REFRESH = "refresh_token"
        const val KEY_ACCOUNT = "account"
    }
}
