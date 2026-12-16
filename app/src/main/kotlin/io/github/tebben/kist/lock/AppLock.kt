package io.github.tebben.kist.lock

import android.content.SharedPreferences
import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** What the lock screen and the Local Engine **App lock** card show. */
data class AppLockState(
    val enabled: Boolean,
    val timeout: LockTimeout,
    val deviceSecure: Boolean,
    val locked: Boolean,
    val authenticating: Boolean = false,
    val message: String? = null
) {
    val active: Boolean get() = AppLockPolicy.isActive(enabled, deviceSecure)
}

/**
 * Process-scoped app lock (backlog "App Lock"). It lives in [io.github.tebben.kist.KistContainer] rather than
 * the activity, so rotating the phone keeps Kist unlocked while a fresh process always starts locked.
 *
 * [MainActivity][io.github.tebben.kist.MainActivity] reports `onStop` / `onStart` and its own hand-offs to other
 * apps; [DeviceAuth] does the platform prompt and reports back through [onAuthStarted] / [onAuthResult].
 */
class AppLock(
    private val prefs: SharedPreferences,
    private val defaultEnabled: Boolean,
    private val isDeviceSecure: () -> Boolean,
    private val clock: () -> Long = SystemClock::elapsedRealtime
) {
    private val _state: MutableStateFlow<AppLockState>
    val state: StateFlow<AppLockState>

    private var backgroundedAtMs: Long? = null
    private var handoff = false
    private var autoPromptPending: Boolean

    init {
        val enabled = prefs.getBoolean(KEY_ENABLED, defaultEnabled)
        val secure = isDeviceSecure()
        val active = AppLockPolicy.isActive(enabled, secure)
        _state = MutableStateFlow(
            AppLockState(
                enabled = enabled,
                timeout = LockTimeout.fromName(prefs.getString(KEY_TIMEOUT, null)),
                deviceSecure = secure,
                locked = active
            )
        )
        state = _state.asStateFlow()
        autoPromptPending = active
    }

    val isLocked: Boolean get() = _state.value.locked

    /** Kist is about to open another app on purpose (camera, picker, viewer); see [AppLockPolicy.HANDOFF_GRACE_MS]. */
    fun markHandoff() {
        handoff = true
    }

    /** Activity `onStop` (not for rotation). The PIN screen of the prompt itself also stops Kist, so it is ignored. */
    fun onBackgrounded() {
        val current = _state.value
        if (current.authenticating || current.locked) return
        backgroundedAtMs = clock()
        if (current.active && current.timeout == LockTimeout.IMMEDIATELY && !handoff) engage()
    }

    /** Activity `onStart`: re-check the phone's screen lock and lock if Kist was away too long. */
    fun onForegrounded() {
        val secure = isDeviceSecure()
        _state.update { it.copy(deviceSecure = secure) }
        val current = _state.value
        when {
            // Screen lock removed in Android settings: there is nothing to check against, so never lock the user out.
            !current.active -> _state.update { it.copy(locked = false, message = null) }
            !current.locked && AppLockPolicy.shouldLockOnReturn(backgroundedAtMs, clock(), current.timeout, handoff) ->
                engage()
        }
        backgroundedAtMs = null
        handoff = false
    }

    /** True once per lock: the activity opens the prompt by itself the first time the lock screen shows. */
    fun consumeAutoPrompt(): Boolean {
        val pending = autoPromptPending && _state.value.locked && !_state.value.authenticating
        if (pending) autoPromptPending = false
        return pending
    }

    fun onAuthStarted() {
        _state.update { it.copy(authenticating = true, message = null) }
    }

    fun onAuthResult(result: AuthResult) {
        when (result) {
            AuthResult.Success -> {
                backgroundedAtMs = null
                handoff = false
                _state.update { it.copy(locked = false, authenticating = false, message = null) }
            }
            AuthResult.Cancelled -> _state.update { it.copy(authenticating = false, message = null) }
            is AuthResult.Error -> _state.update { it.copy(authenticating = false, message = result.message) }
        }
    }

    fun setEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ENABLED, enabled).apply()
        // Switching it on never locks the current session; it takes effect the next time Kist is left.
        _state.update { it.copy(enabled = enabled, locked = false, message = null) }
    }

    fun setTimeout(timeout: LockTimeout) {
        prefs.edit().putString(KEY_TIMEOUT, timeout.name).apply()
        _state.update { it.copy(timeout = timeout) }
    }

    private fun engage() {
        autoPromptPending = true
        _state.update { it.copy(locked = true, message = null) }
    }

    companion object {
        const val PREFS_NAME = "kist_app_lock"
        private const val KEY_ENABLED = "enabled"
        private const val KEY_TIMEOUT = "timeout"
    }
}

sealed interface AuthResult {
    data object Success : AuthResult
    data object Cancelled : AuthResult
    data class Error(val message: String) : AuthResult
}
