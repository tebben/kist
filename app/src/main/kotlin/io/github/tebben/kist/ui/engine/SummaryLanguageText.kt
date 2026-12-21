package io.github.tebben.kist.ui.engine

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import io.github.tebben.kist.core.engine.SummaryLanguage

internal fun descriptionFor(language: SummaryLanguage): String = when (language) {
    SummaryLanguage.Auto ->
        "Follows your note's language, or the text in the image or document when there is no note. " +
            "Photos without text get English."
    SummaryLanguage.DEFAULT ->
        "Captions, summaries and tags are written in English, which small local models write best. " +
            "Notes and documents in other languages stay searchable as they are."
    is SummaryLanguage.Fixed ->
        "Captions, summaries and tags are written in ${language.option.nativeName}. " +
            "Small models make more mistakes in other languages than in English."
}
