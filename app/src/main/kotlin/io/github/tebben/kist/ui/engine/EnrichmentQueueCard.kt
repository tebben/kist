package io.github.tebben.kist.ui.engine

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.tebben.kist.core.engine.HeavyEnrichmentMode
import io.github.tebben.kist.core.engine.HeavyQueueState
import io.github.tebben.kist.ui.theme.LocalKistColors

/** UI state for the **Enrichment Queue** card in Local Engine (roadmap 3.4). */
data class EnrichmentQueueUiState(
    val mode: HeavyEnrichmentMode,
    val queueState: HeavyQueueState,
    val pendingAiCount: Int,
    val hasInstalledLlm: Boolean,
    val isEnrichingNow: Boolean
)

/**
 * Chooses when the heavy Gemma 4 pass runs (right after capture vs. only while charging & idle) and offers
 * a manual **Enrich pending** trigger. Fast OCR/embedding indexing is never deferred.
 */
@Composable
fun EnrichmentQueueCard(
    state: EnrichmentQueueUiState,
    onSelectMode: (HeavyEnrichmentMode) -> Unit,
    onEnrichPending: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalKistColors.current
    val isBusy = state.isEnrichingNow || state.queueState == HeavyQueueState.RUNNING
    val canEnrich = state.hasInstalledLlm && state.pendingAiCount > 0 && !isBusy

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(colors.card)
            .border(1.dp, colors.border, RoundedCornerShape(10.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "AI PASS SCHEDULE",
                style = MaterialTheme.typography.labelSmall,
                color = colors.ink,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = queueLabel(state),
                style = MaterialTheme.typography.labelSmall,
                color = if (isBusy) colors.signal else colors.muted,
                fontWeight = FontWeight.Bold
            )
        }
        Text(
            text = "Captures are searchable right away. The heavier Gemma 4 pass (captions, summaries, tags, " +
                "Space routing) can wait until the phone is charging and idle.",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.muted
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            ModeChip(
                label = "IMMEDIATE",
                selected = state.mode == HeavyEnrichmentMode.IMMEDIATE,
                onClick = { onSelectMode(HeavyEnrichmentMode.IMMEDIATE) },
                modifier = Modifier.weight(1f)
            )
            ModeChip(
                label = "CHARGING + IDLE",
                selected = state.mode == HeavyEnrichmentMode.CHARGING_AND_IDLE,
                onClick = { onSelectMode(HeavyEnrichmentMode.CHARGING_AND_IDLE) },
                modifier = Modifier.weight(1f)
            )
        }

        HorizontalDivider(thickness = 1.dp, color = colors.border)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = "PENDING AI PASS", style = MaterialTheme.typography.labelSmall, color = colors.muted)
            Text(
                text = if (state.hasInstalledLlm) "${state.pendingAiCount}" else "NO LOCAL LLM",
                style = MaterialTheme.typography.labelMedium,
                color = if (state.hasInstalledLlm && state.pendingAiCount > 0) colors.signal else colors.ink,
                fontWeight = FontWeight.Bold
            )
        }
        if (isBusy) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth(),
                color = colors.signal,
                trackColor = colors.recessed
            )
        }
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = canEnrich, onClick = onEnrichPending),
            shape = RoundedCornerShape(8.dp),
            color = colors.card,
            border = BorderStroke(1.dp, if (canEnrich) colors.signal else colors.border)
        ) {
            Box(modifier = Modifier.padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                Text(
                    text = if (isBusy) "ENRICHING…" else "ENRICH PENDING NOW",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (canEnrich || isBusy) colors.signal else colors.muted,
                    fontWeight = FontWeight.ExtraBold
                )
            }
        }
    }
}

@Composable
private fun ModeChip(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalKistColors.current
    Surface(
        modifier = modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(7.dp),
        color = if (selected) colors.chipActiveBg else colors.recessed,
        border = BorderStroke(1.dp, if (selected) colors.chipActiveBg else colors.border)
    ) {
        Box(modifier = Modifier.padding(vertical = 7.dp), contentAlignment = Alignment.Center) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = if (selected) colors.chipActiveInk else colors.muted
            )
        }
    }
}

private fun queueLabel(state: EnrichmentQueueUiState): String = when {
    state.isEnrichingNow -> "RUNNING NOW"
    state.queueState == HeavyQueueState.RUNNING -> "RUNNING IN BACKGROUND"
    state.queueState == HeavyQueueState.WAITING_FOR_CHARGING_IDLE -> "WAITING FOR CHARGER"
    state.queueState == HeavyQueueState.QUEUED -> "QUEUED"
    else -> "IDLE"
}
