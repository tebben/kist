package io.github.tebben.kist.core.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Location switches (ADR 0013). Both are off until the user turns them on. Only booleans live here; coordinates
 * of known places are in the database so backups can strip them with the other location tables.
 */
class LocationSettings(context: Context) {

    data class State(
        /** Record where the phone is when a note or camera photo is saved in Kist. */
        val recordCaptureLocation: Boolean = false,
        /** The user has answered the in-context "save where you are?" question once. */
        val askedAboutCaptureLocation: Boolean = false,
        /** Name places street-level with the Android Geocoder; sends only coordinates to its provider. */
        val geocoderEnabled: Boolean = false
    )

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(read())
    val state: StateFlow<State> = _state.asStateFlow()

    val current: State get() = _state.value

    fun setRecordCaptureLocation(enabled: Boolean) = update {
        it.copy(recordCaptureLocation = enabled, askedAboutCaptureLocation = true)
    }

    fun setGeocoderEnabled(enabled: Boolean) = update { it.copy(geocoderEnabled = enabled) }

    private fun update(change: (State) -> State) {
        val next = change(_state.value)
        prefs.edit()
            .putBoolean(KEY_RECORD, next.recordCaptureLocation)
            .putBoolean(KEY_ASKED, next.askedAboutCaptureLocation)
            .putBoolean(KEY_GEOCODER, next.geocoderEnabled)
            .apply()
        _state.value = next
    }

    private fun read() = State(
        recordCaptureLocation = prefs.getBoolean(KEY_RECORD, false),
        askedAboutCaptureLocation = prefs.getBoolean(KEY_ASKED, false),
        geocoderEnabled = prefs.getBoolean(KEY_GEOCODER, false)
    )

    companion object {
        const val PREFS_NAME = "kist_location"
        private const val KEY_RECORD = "record_capture_location"
        private const val KEY_ASKED = "asked_capture_location"
        private const val KEY_GEOCODER = "geocoder_enabled"
    }
}
