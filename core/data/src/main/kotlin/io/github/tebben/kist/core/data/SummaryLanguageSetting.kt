package io.github.tebben.kist.core.data

import android.content.Context
import io.github.tebben.kist.core.engine.SummaryLanguage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Persists the Local Engine **Summary language** choice ([SummaryLanguage]). The enrichment pass reads
 * [current] per memory, so a change applies to the next AI pass; existing summaries change only after
 * **Re-index vault**.
 */
class SummaryLanguageSetting(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _language = MutableStateFlow(SummaryLanguage.fromStored(prefs.getString(KEY_LANGUAGE, null)))
    val language: StateFlow<SummaryLanguage> = _language.asStateFlow()

    val current: SummaryLanguage get() = _language.value

    fun set(language: SummaryLanguage) {
        if (language == _language.value) return
        prefs.edit().putString(KEY_LANGUAGE, language.storedValue).apply()
        _language.value = language
    }

    private companion object {
        const val PREFS_NAME = "kist_ai_language"
        const val KEY_LANGUAGE = "summary_language"
    }
}
