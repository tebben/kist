package io.github.tebben.kist.reminders

import android.content.Context
import android.content.SharedPreferences
import io.github.tebben.kist.core.engine.ReminderTiming
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalDateTime

/**
 * Reminders switch, timing and the memories the user silenced. Off until the user turns it on in Local Engine, which
 * is also when Android asks for notification permission. Kept in preferences, not the database, so the schema and the
 * derived tables stay untouched; the backup carries these keys.
 */
class ReminderSettings(private val prefs: SharedPreferences) {

    constructor(context: Context) : this(context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE))

    data class State(
        val enabled: Boolean = false,
        val timing: ReminderTiming = ReminderTiming.DEFAULT,
        /** Memories whose reminders the user stopped ("Stop reminding" on a notification, or the inspector key). */
        val muted: Set<Long> = emptySet()
    )

    private val _state = MutableStateFlow(read())
    val state: StateFlow<State> = _state.asStateFlow()
    val current: State get() = _state.value

    /** Reminders at or before this moment were posted (or skipped because they came before the switch went on). */
    var lastRunAt: LocalDateTime?
        get() = prefs.getString(KEY_LAST_RUN, null)?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() }
        set(value) { prefs.edit().putString(KEY_LAST_RUN, value?.toString()).apply() }

    /** Turning on starts from [now]: events that already passed never fire afterwards. */
    fun setEnabled(enabled: Boolean, now: LocalDateTime) {
        val edit = prefs.edit().putBoolean(KEY_ENABLED, enabled)
        if (enabled && !current.enabled) edit.putString(KEY_LAST_RUN, now.toString())
        edit.apply()
        _state.value = current.copy(enabled = enabled)
    }

    fun setTiming(timing: ReminderTiming) {
        prefs.edit().putString(KEY_TIMING, timing.key).apply()
        _state.value = current.copy(timing = timing)
    }

    fun setMuted(memoryId: Long, muted: Boolean) {
        val next = if (muted) current.muted + memoryId else current.muted - memoryId
        prefs.edit().putString(KEY_MUTED, next.sorted().joinToString(",")).apply()
        _state.value = current.copy(muted = next)
    }

    private fun read() = State(
        enabled = prefs.getBoolean(KEY_ENABLED, false),
        timing = ReminderTiming.fromKey(prefs.getString(KEY_TIMING, null)),
        muted = prefs.getString(KEY_MUTED, null).orEmpty().split(',').mapNotNull { it.trim().toLongOrNull() }.toSet()
    )

    companion object {
        const val PREFS_NAME = "kist_reminders"
        const val KEY_ENABLED = "enabled"
        const val KEY_TIMING = "timing"
        const val KEY_MUTED = "muted_memory_ids"
        private const val KEY_LAST_RUN = "last_run_at"
    }
}
