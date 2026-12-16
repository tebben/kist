package io.github.tebben.kist.ui.engine

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.tebben.kist.core.engine.SummaryLanguage
import io.github.tebben.kist.ui.components.KeyCap
import io.github.tebben.kist.ui.theme.LocalKistColors

/**
 * Local Engine **Summary language** card, under the Enrichment Queue: which language the Gemma 4 pass
 * writes captions, summaries and tags in. Notes, OCR and document text are never translated.
 */
@Composable
fun SummaryLanguageCard(
    language: SummaryLanguage,
    onSelect: (SummaryLanguage) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalKistColors.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(colors.card)
            .border(1.dp, colors.border, RoundedCornerShape(8.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("SUMMARY LANGUAGE", style = MaterialTheme.typography.labelSmall, color = colors.ink, fontWeight = FontWeight.Bold)
            Text(
                text = tagFor(language),
                style = MaterialTheme.typography.labelSmall,
                color = colors.muted,
                fontWeight = FontWeight.Bold
            )
        }
        Text(
            text = descriptionFor(language),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.muted
        )
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(
                SummaryLanguage.ENGLISH to "english",
                SummaryLanguage.AUTO to "auto",
                SummaryLanguage.DUTCH to "nederlands"
            ).forEach { (value, label) ->
                KeyCap(
                    color = colors.signal,
                    armed = language == value,
                    onClick = { onSelect(value) },
                    modifier = Modifier.weight(1f).height(40.dp),
                    showLed = false
                ) { ink ->
                    Text(label, style = MaterialTheme.typography.labelMedium, color = ink, fontWeight = FontWeight.Bold)
                }
            }
        }
        Text(
            text = "NOTES, OCR AND FILE TEXT STAY AS WRITTEN · RE-INDEX VAULT TO REWRITE OLDER SUMMARIES",
            style = MaterialTheme.typography.labelSmall,
            color = colors.muted
        )
    }
}

private fun tagFor(language: SummaryLanguage): String = when (language) {
    SummaryLanguage.ENGLISH -> "EN · DEFAULT"
    SummaryLanguage.AUTO -> "FOLLOWS MEMORY"
    SummaryLanguage.DUTCH -> "NL"
}

private fun descriptionFor(language: SummaryLanguage): String = when (language) {
    SummaryLanguage.ENGLISH ->
        "Captions, summaries and tags are written in English, which small local models write best. " +
            "Dutch notes and documents stay searchable as they are."
    SummaryLanguage.AUTO ->
        "Follows your note's language, or the document's text when there is no note. Photos without text get English."
    SummaryLanguage.DUTCH ->
        "Captions, summaries and tags are written in Dutch. Small models make more mistakes in Dutch than in English."
}
