package io.github.tebben.kist.core.data.models

import android.content.Context
import io.github.tebben.kist.core.engine.IdleUnloadOption
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Persists the Local Engine **Unload after idle** choice ([IdleUnloadOption], default 5 min). The lifecycle
 * manager reads [current] on every idle check, so a change applies to models already in RAM.
 */
class ModelIdleSetting(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _option = MutableStateFlow(IdleUnloadOption.fromStored(prefs.getString(KEY_IDLE_UNLOAD, null)))
    val option: StateFlow<IdleUnloadOption> = _option.asStateFlow()

    val current: IdleUnloadOption get() = _option.value

    fun set(option: IdleUnloadOption) {
        if (option == _option.value) return
        prefs.edit().putString(KEY_IDLE_UNLOAD, option.name).apply()
        _option.value = option
    }

    companion object {
        const val PREFS_NAME = "kist_model_idle"
        const val KEY_IDLE_UNLOAD = "idle_unload"
    }
}
