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
import io.github.tebben.kist.ui.theme.LocalKistColors

/** Field Index card showing model runtime metadata, SHA-256 verification, transfer progress, and actions. */
@Composable
fun ModelSpecCard(
    model: LocalModelInfo,
    onDownload: () -> Unit,
    onImportFile: () -> Unit,
    onCancel: () -> Unit,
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
            .padding(11.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(model.displayName, style = MaterialTheme.typography.titleMedium, color = colors.ink)
            ModelStatusBadge(model.status)
        }

        Text("${model.details} · ${model.runtimeLabel}", style = MaterialTheme.typography.bodyMedium, color = colors.muted)
        Text(
            text = "${EuropeanFormat.formatBytes(model.sizeBytes)} · ${model.license.uppercase()} · $tierTag$tokenTag",
            style = MaterialTheme.typography.labelSmall,
            color = colors.muted
        )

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
            modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            when (model.status) {
                ModelStatus.NOT_DOWNLOADED, ModelStatus.ERROR -> {
                    ModelActionButton("DOWNLOAD", accent = true, onClick = onDownload)
                    ModelActionButton("IMPORT FILE", accent = false, onClick = onImportFile)
                }
                ModelStatus.DOWNLOADING -> ModelActionButton("CANCEL", accent = false, onClick = onCancel)
                ModelStatus.DOWNLOADED -> {
                    ModelActionButton("LOAD", accent = true, onClick = onLoad)
                    ModelActionButton("DELETE", accent = false, onClick = onDelete)
                }
                ModelStatus.ACTIVE -> {
                    ModelActionButton("UNLOAD", accent = false, onClick = onUnload)
                    ModelActionButton("DELETE", accent = false, onClick = onDelete)
                }
            }
        }
    }
}

@Composable
private fun ModelStatusBadge(status: ModelStatus) {
    val colors = LocalKistColors.current
    val (label, dotColor) = when (status) {
        ModelStatus.ACTIVE -> "ACTIVE" to colors.ledGreen
        ModelStatus.DOWNLOADED -> "DOWNLOADED" to null
        ModelStatus.DOWNLOADING -> "DOWNLOADING" to colors.signal
        ModelStatus.NOT_DOWNLOADED -> "NOT INSTALLED" to null
        ModelStatus.ERROR -> "ERROR" to colors.signal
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
                color = if (status == ModelStatus.ACTIVE || status == ModelStatus.ERROR) colors.ink else colors.muted,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun ModelActionButton(label: String, accent: Boolean, onClick: () -> Unit) {
    val colors = LocalKistColors.current
    Surface(
        modifier = Modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(7.dp),
        color = colors.recessed,
        border = BorderStroke(1.dp, if (accent) colors.signal else colors.border)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (accent) colors.signal else colors.ink,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
        )
    }
}
