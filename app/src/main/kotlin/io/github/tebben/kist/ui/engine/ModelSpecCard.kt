package io.github.tebben.kist.ui.engine

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.unit.sp
import io.github.tebben.kist.ui.components.ActivityMeter
import io.github.tebben.kist.ui.components.KeyCap
import io.github.tebben.kist.ui.components.Led
import io.github.tebben.kist.ui.components.SegmentMeter
import io.github.tebben.kist.core.engine.Sha256Verifier
import io.github.tebben.kist.core.model.EuropeanFormat
import io.github.tebben.kist.core.model.LocalModelInfo
import io.github.tebben.kist.core.model.ModelInstallSource
import io.github.tebben.kist.core.model.ModelMemoryTier
import io.github.tebben.kist.core.model.ModelStatus
import io.github.tebben.kist.ui.theme.KistSpacing
import io.github.tebben.kist.ui.theme.LocalKistColors

/** K.01 module slot showing model task description, recommendation, selection vs RAM status, and actions. */
@Composable
fun ModelSpecCard(
    model: LocalModelInfo,
    onDownload: () -> Unit,
    onImportFile: () -> Unit,
    onCancel: () -> Unit,
    onSelect: () -> Unit,
    onLoad: () -> Unit,
    onUnload: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalKistColors.current
    val tierTag = if (model.memoryTier == ModelMemoryTier.WARM) "WARM" else "HEAVY"
    val tokenTag = if (model.requiresHfToken) " · HF TOKEN" else ""

    val (code, led, codeInk) = when {
        model.status == ModelStatus.ACTIVE -> Triple("RAM", colors.ledGreen, colors.ledGreen)
        model.status == ModelStatus.DOWNLOADED && model.isSelectedForRole -> Triple("RDY", colors.ledGreen, colors.ink)
        model.status == ModelStatus.DOWNLOADED -> Triple("INST", colors.muted, colors.ink)
        model.status == ModelStatus.DOWNLOADING -> Triple("DL", colors.signal, colors.signal)
        model.status == ModelStatus.ERROR -> Triple("ERR", colors.danger, colors.danger)
        else -> Triple("OFF", colors.border, colors.muted)
    }
    // K.01 module slot: status column (LED + code) | hairline | name, specs, progress and keys.
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .clip(RoundedCornerShape(5.dp))
            .background(colors.card)
            .border(
                1.dp,
                when (model.status) {
                    ModelStatus.ACTIVE -> colors.ledGreen.copy(alpha = 0.6f)
                    ModelStatus.DOWNLOADING -> colors.signal.copy(alpha = 0.6f)
                    else -> colors.border
                },
                RoundedCornerShape(5.dp)
            )
    ) {
        Column(
            modifier = Modifier.width(64.dp).padding(start = 10.dp, top = 11.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Led(color = led, blinking = model.status == ModelStatus.DOWNLOADING)
            Text(
                text = code,
                style = MaterialTheme.typography.titleLarge.copy(fontSize = 15.sp),
                color = codeInk
            )
        }
        Box(Modifier.width(1.dp).fillMaxHeight().background(colors.border))
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 11.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = model.displayName,
                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 14.sp),
                    color = colors.ink,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f, fill = false)
                )
                model.recommendationBadge?.let { badge ->
                    Text(
                        text = badge,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.muted,
                        modifier = Modifier
                            .border(1.dp, colors.border, RoundedCornerShape(3.dp))
                            .padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                }
            }
            Text(
                text = "${model.runtimeLabel} · ${EuropeanFormat.formatBytes(model.sizeBytes)} · ${model.license.uppercase()} · $tierTag$tokenTag".uppercase(),
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, letterSpacing = 0.7.sp),
                color = colors.muted
            )
            Text(model.details, style = MaterialTheme.typography.bodyMedium, color = colors.muted)

            if (!model.isRuntimeWired) {
                Text(
                    text = "WEIGHTS READY TO STAGE · ENGINE RUNNER COMING NEXT",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.muted
                )
            }

            model.verifiedSha256?.let { sha ->
                val src = when (model.installSource) {
                    ModelInstallSource.HUGGING_FACE -> "HUGGING FACE"
                    ModelInstallSource.SIDELOAD -> "SIDELOAD"
                    ModelInstallSource.NONE -> "LOCAL"
                }
                Text(
                    text = "SHA-256 ${Sha256Verifier.shortFingerprint(sha)} · $src · ${EuropeanFormat.formatBytes(model.installedBytes)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.ledGreen
                )
            }

            if (model.status == ModelStatus.DOWNLOADING) {
                val progress = model.transferProgress
                if (progress != null && progress.totalBytes > 0L) {
                    SegmentMeter(fraction = progress.fraction, color = colors.signal)
                    Text(
                        text = "${(progress.fraction * 100).toInt()}% · ${EuropeanFormat.formatBytes(progress.bytesTransferred)} / " +
                            "${EuropeanFormat.formatBytes(progress.totalBytes)} · ${progress.currentFileName} (${progress.fileIndex}/${progress.fileCount})",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.ink
                    )
                } else {
                    ActivityMeter(busy = true, color = colors.signal, bars = 32)
                }
            }

            if (model.partialArtifactNames.isNotEmpty() && model.status != ModelStatus.DOWNLOADING) {
                Text(
                    text = "PARTIAL (${model.partialArtifactNames.size}/${model.artifacts.size}): ${model.partialArtifactNames.joinToString(", ")}",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.muted
                )
            }

            model.errorMessage?.let { err ->
                Text(err, style = MaterialTheme.typography.labelSmall, color = colors.danger)
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                when (model.status) {
                    ModelStatus.NOT_DOWNLOADED, ModelStatus.ERROR -> {
                        ModelActionButton("↓ download", ModelAction.FETCH, onClick = onDownload)
                        ModelActionButton("import", ModelAction.SECONDARY, onClick = onImportFile)
                    }
                    ModelStatus.DOWNLOADING -> ModelActionButton("cancel", ModelAction.SECONDARY, onClick = onCancel)
                    ModelStatus.DOWNLOADED -> {
                        if (model.isSelectedForRole) {
                            ModelActionButton("▶ load", ModelAction.RUN, onClick = onLoad)
                        } else {
                            ModelActionButton("use this", ModelAction.RUN, onClick = onSelect)
                        }
                        ModelActionButton("delete", ModelAction.QUIET, onClick = onDelete)
                    }
                    ModelStatus.ACTIVE -> {
                        ModelActionButton("■ free ram", ModelAction.RELEASE, onClick = onUnload)
                        ModelActionButton("delete", ModelAction.QUIET, onClick = onDelete)
                    }
                }
            }
        }
    }
}

/**
 * Hardware-key tiers so each action reads differently at a glance: FETCH (download, orange key),
 * RUN (load / select, solid ink key), RELEASE (free RAM, green outline), SECONDARY (outlined), QUIET (delete).
 */
enum class ModelAction { FETCH, RUN, RELEASE, SECONDARY, QUIET }

@Composable
fun ModelActionButton(label: String, action: ModelAction, enabled: Boolean = true, onClick: () -> Unit) {
    val colors = LocalKistColors.current
    // K.01 keycaps: download = orange (write), load / use = green (engine), free RAM = green LED,
    // import / cancel = plain, delete = red LED.
    val (color, armed) = when (action) {
        ModelAction.FETCH -> colors.signal to true
        ModelAction.RUN -> colors.ledGreen to true
        ModelAction.RELEASE -> colors.ledGreen to false
        ModelAction.SECONDARY -> colors.ink to false
        ModelAction.QUIET -> colors.danger to false
    }
    KeyCap(
        color = color,
        armed = armed && enabled,
        enabled = enabled,
        onClick = onClick,
        showLed = action == ModelAction.RELEASE || action == ModelAction.QUIET,
        modifier = Modifier.height(38.dp)
    ) { ink ->
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (action == ModelAction.QUIET && enabled) colors.danger else ink,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 16.dp)
        )
    }
}
