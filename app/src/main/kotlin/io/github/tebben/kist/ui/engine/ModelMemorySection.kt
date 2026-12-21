package io.github.tebben.kist.ui.engine

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import io.github.tebben.kist.core.engine.IdleUnloadOption
import io.github.tebben.kist.core.engine.ModelLoadStats
import io.github.tebben.kist.core.model.EuropeanFormat
import io.github.tebben.kist.core.model.LocalModelInfo
import io.github.tebben.kist.core.model.ModelStatus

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

internal fun descriptionFor(option: IdleUnloadOption): String = when (option) {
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
