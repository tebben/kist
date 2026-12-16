package io.github.tebben.kist.ui.engine

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.tebben.kist.core.model.EuropeanFormat
import io.github.tebben.kist.core.model.LocalModelInfo
import io.github.tebben.kist.core.model.ModelStatus
import io.github.tebben.kist.core.model.VaultStats
import io.github.tebben.kist.ui.components.CloseGlyph
import io.github.tebben.kist.ui.theme.KistSpacing
import io.github.tebben.kist.ui.theme.LocalKistColors

/**
 * Full-height hardware & FOSS model sheet opened from the top-bar status pill.
 * Contains zero cloud backup or voice controls in v1.
 */
@Composable
fun LocalEngineSheet(
    models: List<LocalModelInfo>,
    stats: VaultStats,
    isReindexing: Boolean,
    onReindexVault: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalKistColors.current

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = colors.canvas
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Local Engine",
                            style = MaterialTheme.typography.headlineSmall,
                            color = colors.ink
                        )
                        Text(
                            text = "OFFLINE · FOSS · PIXEL 8 PRO TARGET",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.muted
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(colors.recessed)
                            .border(1.dp, colors.border, RoundedCornerShape(7.dp))
                            .clickable(onClick = onDismiss),
                        contentAlignment = Alignment.Center
                    ) {
                        CloseGlyph(color = colors.ink, size = 14.dp)
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = colors.border)

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = KistSpacing.screenPad, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "RUNTIME & MODELS",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.muted,
                        fontWeight = FontWeight.Bold
                    )

                    models.forEach { model ->
                        ModelSpecCard(model = model)
                    }

                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "ARCHIVE INDEX",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.muted,
                        fontWeight = FontWeight.Bold
                    )

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(colors.card)
                            .border(1.dp, colors.border, RoundedCornerShape(10.dp))
                            .padding(12.dp)
                    ) {
                        MetricRow(label = "MEMORIES", value = "${stats.memoryCount}")
                        HorizontalDivider(thickness = 1.dp, color = colors.border)
                        MetricRow(
                            label = "VAULT SIZE",
                            value = EuropeanFormat.formatBytes(stats.totalSizeBytes)
                        )
                        HorizontalDivider(thickness = 1.dp, color = colors.border)
                        MetricRow(
                            label = "PIPELINE",
                            value = "V${stats.pipelineVersion} · FTS4 + ${stats.vectorDimensions}D"
                        )

                        if (isReindexing) {
                            Spacer(Modifier.height(10.dp))
                            LinearProgressIndicator(
                                modifier = Modifier.fillMaxWidth(),
                                color = colors.signal,
                                trackColor = colors.recessed
                            )
                        }

                        Spacer(Modifier.height(10.dp))
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = !isReindexing, onClick = onReindexVault),
                            shape = RoundedCornerShape(8.dp),
                            color = colors.card,
                            border = BorderStroke(1.dp, colors.signal)
                        ) {
                            Box(
                                modifier = Modifier.padding(vertical = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (isReindexing) "RE-INDEXING VAULT..." else "RE-INDEX VAULT",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colors.signal,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ModelSpecCard(model: LocalModelInfo) {
    val colors = LocalKistColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(colors.card)
            .border(1.dp, colors.border, RoundedCornerShape(10.dp))
            .padding(11.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = model.displayName,
                style = MaterialTheme.typography.titleMedium,
                color = colors.ink
            )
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
                    if (model.status == ModelStatus.ACTIVE) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(colors.ledGreen)
                        )
                    }
                    Text(
                        text = when (model.status) {
                            ModelStatus.ACTIVE -> "ACTIVE"
                            ModelStatus.DOWNLOADED -> "DOWNLOADED"
                            ModelStatus.NOT_DOWNLOADED -> "OPTIONAL"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (model.status == ModelStatus.ACTIVE) colors.ink else colors.muted,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        Text(
            text = "${model.details} · ${model.runtimeLabel}",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.muted
        )
        Text(
            text = "${EuropeanFormat.formatBytes(model.sizeBytes)} · ${model.license.uppercase()}",
            style = MaterialTheme.typography.labelSmall,
            color = colors.muted
        )
    }
}

@Composable
private fun MetricRow(label: String, value: String) {
    val colors = LocalKistColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 7.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = colors.muted)
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            color = colors.ink,
            fontWeight = FontWeight.Bold
        )
    }
}
