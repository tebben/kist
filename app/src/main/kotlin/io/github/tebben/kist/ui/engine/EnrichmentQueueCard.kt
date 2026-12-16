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
import io.github.tebben.kist.core.engine.HeavyEnrichmentMode
import io.github.tebben.kist.core.engine.HeavyQueueState
import io.github.tebben.kist.ui.components.ActivityMeter
import io.github.tebben.kist.ui.components.KeyCap
import io.github.tebben.kist.ui.components.Led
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
            .clip(RoundedCornerShape(8.dp))
            .background(colors.card)
            .border(1.dp, colors.border, RoundedCornerShape(8.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Led(color = if (isBusy) colors.signal else colors.muted, blinking = isBusy)
            Text(
                text = queueLabel(state),
                style = MaterialTheme.typography.labelSmall,
                color = if (isBusy) colors.signal else colors.ink,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = if (state.hasInstalledLlm) "PENDING ${state.pendingAiCount}" else "NO LOCAL LLM",
                style = MaterialTheme.typography.labelSmall,
                color = if (state.hasInstalledLlm && state.pendingAiCount > 0) colors.signal else colors.muted,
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
            listOf(
                HeavyEnrichmentMode.IMMEDIATE to "immediate",
                HeavyEnrichmentMode.CHARGING_AND_IDLE to "charging + idle"
            ).forEach { (mode, label) ->
                KeyCap(
                    color = colors.signal,
                    armed = state.mode == mode,
                    onClick = { onSelectMode(mode) },
                    modifier = Modifier.weight(1f).height(40.dp),
                    showLed = false
                ) { ink ->
                    Text(label, style = MaterialTheme.typography.labelMedium, color = ink, fontWeight = FontWeight.Bold)
                }
            }
        }
        if (isBusy) {
            ActivityMeter(busy = true, color = colors.signal)
        }
        KeyCap(
            color = colors.signal,
            armed = false,
            enabled = canEnrich,
            onClick = onEnrichPending,
            modifier = Modifier.fillMaxWidth().height(40.dp)
        ) { _ ->
            Text(
                text = if (isBusy) "enriching…" else "▶ enrich pending now",
                style = MaterialTheme.typography.labelMedium,
                color = if (canEnrich) colors.signal else colors.muted,
                fontWeight = FontWeight.Bold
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
