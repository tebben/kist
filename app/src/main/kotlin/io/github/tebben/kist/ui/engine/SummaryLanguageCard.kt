package io.github.tebben.kist.ui.engine

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.tebben.kist.core.engine.SummaryLanguage
import io.github.tebben.kist.core.engine.SummaryLanguages
import io.github.tebben.kist.ui.components.KeyCap
import io.github.tebben.kist.ui.theme.LocalKistColors

/**
 * Local Engine **Summary language** card, under the Enrichment Queue: which language the Gemma 4 pass
 * writes captions, summaries and tags in: English, Auto, or any language from the ▾ list. Notes, OCR and
 * document text are never translated.
 */
@Composable
fun SummaryLanguageCard(
    language: SummaryLanguage,
    onSelect: (SummaryLanguage) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalKistColors.current
    var menuOpen by remember { mutableStateOf(false) }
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
            LanguageKey("english", armed = language == SummaryLanguage.DEFAULT, onClick = { onSelect(SummaryLanguage.DEFAULT) })
            LanguageKey("auto", armed = language == SummaryLanguage.Auto, onClick = { onSelect(SummaryLanguage.Auto) })
            Box(modifier = Modifier.weight(1f)) {
                val other = (language as? SummaryLanguage.Fixed)?.option?.takeIf { it != SummaryLanguages.ENGLISH }
                LanguageKey(
                    label = "${other?.nativeName?.lowercase() ?: "other"} ▾",
                    armed = other != null,
                    onClick = { menuOpen = true },
                    modifier = Modifier.fillMaxWidth()
                )
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    SummaryLanguages.ALL.filter { it != SummaryLanguages.ENGLISH }.forEach { option ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = "${option.nativeName} · ${option.code.uppercase()}",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            },
                            onClick = {
                                menuOpen = false
                                onSelect(SummaryLanguage.Fixed(option))
                            }
                        )
                    }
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

@Composable
private fun RowScope.LanguageKey(label: String, armed: Boolean, onClick: () -> Unit) =
    LanguageKey(label, armed, onClick, Modifier.weight(1f))

@Composable
private fun LanguageKey(label: String, armed: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val colors = LocalKistColors.current
    KeyCap(
        color = colors.signal,
        armed = armed,
        onClick = onClick,
        modifier = modifier.height(40.dp),
        showLed = false
    ) { ink ->
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = ink,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun tagFor(language: SummaryLanguage): String = when (language) {
    SummaryLanguage.Auto -> "FOLLOWS MEMORY"
    SummaryLanguage.DEFAULT -> "EN · DEFAULT"
    is SummaryLanguage.Fixed -> language.option.code.uppercase()
}

private fun descriptionFor(language: SummaryLanguage): String = when (language) {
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
