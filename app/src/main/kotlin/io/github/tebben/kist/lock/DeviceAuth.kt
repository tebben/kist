package io.github.tebben.kist.lock

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal

/**
 * Platform `android.hardware.biometrics.BiometricPrompt` (API 29+, matches minSdk), so the lock adds no
 * dependency and works from a plain `ComponentActivity`. Fingerprint or face when enrolled, with the phone's
 * PIN, pattern or password as fallback; phones without biometrics go straight to the PIN screen.
 */
object DeviceAuth {

    /** A PIN, pattern or password is set. Without one there is nothing to unlock with, so the lock stays off. */
    fun isDeviceSecure(context: Context): Boolean =
        context.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true

    fun authenticate(activity: Activity, onResult: (AuthResult) -> Unit): CancellationSignal {
        val builder = BiometricPrompt.Builder(activity)
            .setTitle("Unlock Kist")
            .setSubtitle("Your vault stays on this phone")
            .setConfirmationRequired(false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.setAllowedAuthenticators(Authenticators.BIOMETRIC_WEAK or Authenticators.DEVICE_CREDENTIAL)
        } else {
            @Suppress("DEPRECATION")
            builder.setDeviceCredentialAllowed(true)
        }
        val cancel = CancellationSignal()
        builder.build().authenticate(
            cancel,
            activity.mainExecutor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    onResult(AuthResult.Success)
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    onResult(
                        when (errorCode) {
                            BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED,
                            BiometricPrompt.BIOMETRIC_ERROR_CANCELED -> AuthResult.Cancelled
                            else -> AuthResult.Error(errString.toString())
                        }
                    )
                }
                // onAuthenticationFailed (finger not recognised) is not final: the prompt stays open to retry.
            }
        )
        return cancel
    }
}
