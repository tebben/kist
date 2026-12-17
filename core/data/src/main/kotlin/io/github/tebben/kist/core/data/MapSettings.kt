package io.github.tebben.kist.core.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Map switches (ADR 0017). Online tiles are off until the user turns them on: with them off the map draws
 * only the coastlines and borders built into Kist, plus any area the user saved for offline use.
 */
class MapSettings(context: Context) {

    data class State(
        /** Fetch map tiles from OpenFreeMap. It then sees which area is on screen, never memories or pins. */
        val onlineTiles: Boolean = false,
        /** At least one area is saved for offline use (MapLibre's database lives outside the backup). */
        val hasSavedAreas: Boolean = false
    )

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(
        State(
            onlineTiles = prefs.getBoolean(KEY_ONLINE_TILES, false),
            hasSavedAreas = prefs.getBoolean(KEY_SAVED_AREAS, false)
        )
    )
    val state: StateFlow<State> = _state.asStateFlow()

    val current: State get() = _state.value

    fun setOnlineTiles(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ONLINE_TILES, enabled).apply()
        _state.value = _state.value.copy(onlineTiles = enabled)
    }

    fun setHasSavedAreas(saved: Boolean) {
        prefs.edit().putBoolean(KEY_SAVED_AREAS, saved).apply()
        _state.value = _state.value.copy(hasSavedAreas = saved)
    }

    companion object {
        const val PREFS_NAME = "kist_map"
        const val KEY_ONLINE_TILES = "online_tiles"
        const val KEY_SAVED_AREAS = "has_saved_areas"
    }
}
