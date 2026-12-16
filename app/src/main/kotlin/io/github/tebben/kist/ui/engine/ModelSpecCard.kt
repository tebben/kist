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
import io.github.tebben.kist.core.engine.Sha256Verifier
import io.github.tebben.kist.core.model.EuropeanFormat
import io.github.tebben.kist.core.model.LocalModelInfo
import io.github.tebben.kist.core.model.ModelInstallSource
import io.github.tebben.kist.core.model.ModelMemoryTier
import io.github.tebben.kist.core.model.ModelStatus
import io.github.tebben.kist.ui.theme.KistSpacing
import io.github.tebben.kist.ui.theme.LocalKistColors

/** Field Index card showing model task description, recommendation, selection vs RAM status, and actions. */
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

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(colors.card)
            .border(1.dp, colors.border, RoundedCornerShape(10.dp))
            .padding(horizontal = KistSpacing.cardPadH, vertical = KistSpacing.cardPadV),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier.weight(1f).padding(end = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(model.displayName, style = MaterialTheme.typography.titleMedium, color = colors.ink)
                model.recommendationBadge?.let { badge ->
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = colors.recessed,
                        border = BorderStroke(1.dp, colors.border)
                    ) {
                        Text(
                            text = badge,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.muted,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }
            ModelStatusBadge(model.status, model.isSelectedForRole)
        }

        Text(model.details, style = MaterialTheme.typography.bodyMedium, color = colors.muted)
        Text(
            text = "${model.runtimeLabel} · ${EuropeanFormat.formatBytes(model.sizeBytes)} · ${model.license.uppercase()} · $tierTag$tokenTag",
            style = MaterialTheme.typography.labelSmall,
            color = colors.muted
        )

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
                text = "SHA-256 · ${Sha256Verifier.shortFingerprint(sha)} · $src (${EuropeanFormat.formatBytes(model.installedBytes)})",
                style = MaterialTheme.typography.labelSmall,
                color = colors.ledGreen,
                fontWeight = FontWeight.SemiBold
            )
        }

        if (model.status == ModelStatus.DOWNLOADING) {
            val progress = model.transferProgress
            if (progress != null && progress.totalBytes > 0L) {
                LinearProgressIndicator(
                    progress = { progress.fraction },
                    modifier = Modifier.fillMaxWidth(),
                    color = colors.signal,
                    trackColor = colors.recessed
                )
                Text(
                    text = "${EuropeanFormat.formatBytes(progress.bytesTransferred)} / ${EuropeanFormat.formatBytes(progress.totalBytes)} · ${progress.currentFileName} (${progress.fileIndex}/${progress.fileCount})",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.ink
                )
            } else {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = colors.signal,
                    trackColor = colors.recessed
                )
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
            Text(err, style = MaterialTheme.typography.labelSmall, color = colors.signal)
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            when (model.status) {
                ModelStatus.NOT_DOWNLOADED, ModelStatus.ERROR -> {
                    ModelActionButton("↓ DOWNLOAD", ModelAction.FETCH, onClick = onDownload)
                    ModelActionButton("IMPORT FILE", ModelAction.SECONDARY, onClick = onImportFile)
                }
                ModelStatus.DOWNLOADING -> ModelActionButton("CANCEL", ModelAction.SECONDARY, onClick = onCancel)
                ModelStatus.DOWNLOADED -> {
                    if (model.isSelectedForRole) {
                        ModelActionButton("▶ LOAD NOW", ModelAction.RUN, onClick = onLoad)
                    } else {
                        ModelActionButton("USE THIS", ModelAction.RUN, onClick = onSelect)
                    }
                    ModelActionButton("DELETE", ModelAction.QUIET, onClick = onDelete)
                }
                ModelStatus.ACTIVE -> {
                    ModelActionButton("■ FREE RAM", ModelAction.RELEASE, onClick = onUnload)
                    ModelActionButton("DELETE", ModelAction.QUIET, onClick = onDelete)
                }
            }
        }
    }
}

@Composable
private fun ModelStatusBadge(status: ModelStatus, isSelectedForRole: Boolean) {
    val colors = LocalKistColors.current
    val (label, dotColor, inkHighlight) = when {
        status == ModelStatus.ACTIVE -> Triple("IN USE · IN RAM", colors.ledGreen, true)
        status == ModelStatus.DOWNLOADED && isSelectedForRole -> Triple("IN USE · STANDBY", null, true)
        status == ModelStatus.DOWNLOADED -> Triple("INSTALLED", null, false)
        status == ModelStatus.DOWNLOADING -> Triple("DOWNLOADING", colors.signal, true)
        status == ModelStatus.ERROR -> Triple("ERROR", colors.signal, true)
        else -> Triple("NOT INSTALLED", null, false)
    }
    Surface(
        shape = RoundedCornerShape(5.dp),
        color = colors.recessed,
        border = BorderStroke(1.dp, colors.border)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            if (dotColor != null) {
                Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(dotColor))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = if (inkHighlight) colors.ink else colors.muted,
                fontWeight = FontWeight.Bold
            )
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
    val (fill, ink, edge) = when {
        !enabled -> Triple(colors.recessed, colors.muted, colors.border)
        action == ModelAction.FETCH -> Triple(colors.signal, colors.onSignal, colors.signal)
        action == ModelAction.RUN -> Triple(colors.chipActiveBg, colors.chipActiveInk, colors.chipActiveBg)
        action == ModelAction.RELEASE -> Triple(colors.recessed, colors.ledGreen, colors.ledGreen)
        action == ModelAction.SECONDARY -> Triple(colors.recessed, colors.ink, colors.border)
        else -> Triple(colors.card, colors.muted, colors.border)
    }
    Surface(
        modifier = Modifier.clickable(enabled = enabled, onClick = onClick),
        shape = RoundedCornerShape(7.dp),
        color = fill,
        border = BorderStroke(1.dp, edge)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = ink,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
        )
    }
}
