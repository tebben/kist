package io.github.tebben.kist.lock

/** How long Kist may sit in the background before it asks for the fingerprint, face or screen lock again. */
enum class LockTimeout(val millis: Long, val label: String) {
    IMMEDIATELY(0L, "now"),
    ONE_MINUTE(60_000L, "1 min"),
    FIVE_MINUTES(5 * 60_000L, "5 min"),
    FIFTEEN_MINUTES(15 * 60_000L, "15 min");

    companion object {
        val DEFAULT = IMMEDIATELY

        fun fromName(name: String?): LockTimeout = entries.firstOrNull { it.name == name } ?: DEFAULT
    }
}

/** Pure decision rules for the app lock, kept free of Android types so they run as plain JVM tests. */
object AppLockPolicy {

    /**
     * Grace period when Kist itself opened another app (camera, gallery, file picker, PDF viewer, calendar),
     * so coming back with the photo or file does not ask to unlock again straight away.
     */
    const val HANDOFF_GRACE_MS: Long = 5 * 60_000L

    /** The lock only does something when the user wants it and the phone has a screen lock to check against. */
    fun isActive(enabled: Boolean, deviceSecure: Boolean): Boolean = enabled && deviceSecure

    /**
     * Whether returning to Kist must show the lock screen. [backgroundedAtMs] and [nowMs] come from a monotonic
     * clock (`SystemClock.elapsedRealtime`), so changing the phone's time cannot skip the lock.
     */
    fun shouldLockOnReturn(
        backgroundedAtMs: Long?,
        nowMs: Long,
        timeout: LockTimeout,
        handoff: Boolean
    ): Boolean {
        if (backgroundedAtMs == null) return false
        val away = nowMs - backgroundedAtMs
        if (away < 0) return true
        val allowed = if (handoff) maxOf(timeout.millis, HANDOFF_GRACE_MS) else timeout.millis
        return away >= allowed
    }
}
