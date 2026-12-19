package io.github.tebben.kist.ui.engine

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.tebben.kist.KistContainer
import io.github.tebben.kist.core.data.models.MemorySnapshot
import io.github.tebben.kist.core.engine.IdleUnloadOption
import io.github.tebben.kist.core.engine.ModelLoadStats
import io.github.tebben.kist.core.model.EuropeanFormat
import io.github.tebben.kist.core.model.LocalModelInfo
import io.github.tebben.kist.core.model.ModelStatus
import io.github.tebben.kist.ui.components.FieldNote
import io.github.tebben.kist.ui.components.KeyCap
import io.github.tebben.kist.ui.components.rememberKistHaptics
import io.github.tebben.kist.ui.theme.LocalKistColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** One installed model in the **Model memory** readout. */
@Immutable
data class ModelMemoryRow(
    val name: String,
    /** `IN USE`, `IN RAM · IDLE 2 MIN` or `UNLOADED`. */
    val state: String,
    val inRam: Boolean,
    /** `4,2 s · +1,9 GB · 3× LOADED`, or `null` before the first load since the app started. */
    val lastLoad: String?
)

@Immutable
data class ModelMemoryUiState(
    val option: IdleUnloadOption,
    val snapshot: MemorySnapshot?,
    val rows: List<ModelMemoryRow>
)

/**
 * Local Engine **Model memory**: the **Unload after idle** keys and a live RAM readout (the app's total, the
 * phone's free RAM) with what each model's last load cost, so the idle trade-off can be measured on the phone.
 */
@Composable
fun ModelMemorySection(container: KistContainer, number: String) {
    val colors = LocalKistColors.current
    val option by container.modelIdleSetting.option.collectAsStateWithLifecycle()
    val models by container.modelManager.models.collectAsStateWithLifecycle()
    val stats by container.modelLifecycleManager.loadStats.collectAsStateWithLifecycle()
    val open = LocalEngineIndex.current?.open?.let { it == number } ?: true
    var snapshot by remember { mutableStateOf<MemorySnapshot?>(null) }
    var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }

    LaunchedEffect(open) {
        do {
            snapshot = withContext(Dispatchers.IO) { container.processMemory.snapshot() }
            nowMs = System.currentTimeMillis()
            if (open) delay(REFRESH_MS)
        } while (open)
    }

    val state = ModelMemoryUiState(
        option = option,
        snapshot = snapshot,
        rows = modelMemoryRows(models, stats, nowMs)
    )
    val inRam = state.rows.count { it.inRam }
    EngineSection(
        number = number,
        title = "MODEL MEMORY",
        led = if (inRam > 0) colors.ledGreen else colors.muted,
        value = listOfNotNull(
            snapshot?.let { "APP ${EuropeanFormat.formatBytes(it.appPssBytes)}" },
            "$inRam IN RAM"
        ).joinToString(" · ")
    ) {
        ModelMemoryCard(state = state, onSelect = container.modelIdleSetting::set)
    }
}

@Composable
fun ModelMemoryCard(state: ModelMemoryUiState, onSelect: (IdleUnloadOption) -> Unit) {
    val colors = LocalKistColors.current
    val haptics = rememberKistHaptics()
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("UNLOAD AFTER IDLE", style = MaterialTheme.typography.labelSmall, color = colors.muted)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            IdleUnloadOption.entries.forEach { value ->
                KeyCap(
                    color = colors.signal,
                    armed = state.option == value,
                    onClick = {
                        haptics.tick()
                        onSelect(value)
                    },
                    modifier = Modifier.weight(1f).height(42.dp),
                    showLed = false
                ) { ink ->
                    Text(value.label, style = MaterialTheme.typography.labelMedium, color = ink, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
    Text(
        text = descriptionFor(state.option),
        style = MaterialTheme.typography.bodyMedium,
        color = colors.muted
    )
    Column(modifier = Modifier.fillMaxWidth()) {
        state.snapshot?.let { snap ->
            MetricRow(label = "APP RAM", value = EuropeanFormat.formatBytes(snap.appPssBytes))
            snap.graphicsBytes?.takeIf { it > 0L }?.let {
                MetricRow(label = "  OF WHICH GPU", value = EuropeanFormat.formatBytes(it))
            }
            MetricRow(
                label = "PHONE FREE",
                value = "${EuropeanFormat.formatBytes(snap.phoneAvailableBytes)} / ${EuropeanFormat.formatBytes(snap.phoneTotalBytes)}" +
                    if (snap.phoneLowMemory) " · LOW" else "",
                highlight = snap.phoneLowMemory
            )
        }
        state.rows.forEach { row ->
            MetricRow(label = row.name, value = row.state, highlight = row.state == STATE_IN_USE)
            MetricRow(label = "  LAST LOAD", value = row.lastLoad ?: "NOT SINCE START")
        }
    }
    FieldNote(
        "App RAM is measured like dumpsys meminfo. A load's cost is the app's RAM just after it minus just before, " +
            "so it can include other work that ran at the same moment."
    )
}

private fun descriptionFor(option: IdleUnloadOption): String = when (option) {
    IdleUnloadOption.NEVER ->
        "Models stay in RAM until Android asks for memory back. Fastest, but the phone keeps gigabytes less free."
    else ->
        "A model frees its RAM after ${option.label} unused, but never while a save, AI pass or answer is running. " +
            "The first save or question after that waits a few seconds while it loads."
}

/** Rows for every installed model, in catalog order. */
fun modelMemoryRows(models: List<LocalModelInfo>, stats: Map<String, ModelLoadStats>, nowMs: Long): List<ModelMemoryRow> =
    models.filter { it.status == ModelStatus.ACTIVE || it.status == ModelStatus.DOWNLOADED }.map { model ->
        val stat = stats[model.id]
        val inRam = model.status == ModelStatus.ACTIVE
        val state = when {
            inRam && stat?.inUse == true -> STATE_IN_USE
            inRam -> stat?.lastUsedAtMs?.let { "IN RAM · IDLE ${formatIdle(nowMs - it)}" } ?: "IN RAM"
            else -> "UNLOADED"
        }
        val lastLoad = stat?.lastLoadDurationMs?.let { duration ->
            listOfNotNull(
                EuropeanFormat.formatSeconds(duration),
                stat.lastLoadRamDeltaBytes?.let { delta ->
                    (if (delta >= 0) "+" else "−") + EuropeanFormat.formatBytes(kotlin.math.abs(delta))
                },
                "${stat.loadCount}× LOADED"
            ).joinToString(" · ")
        }
        ModelMemoryRow(name = model.displayName.uppercase(), state = state, inRam = inRam, lastLoad = lastLoad)
    }

private fun formatIdle(ms: Long): String {
    val seconds = (ms / 1_000L).coerceAtLeast(0L)
    return if (seconds < 60L) "$seconds S" else "${seconds / 60L} MIN"
}

private const val STATE_IN_USE = "IN USE"
private const val REFRESH_MS = 2_000L
