package io.github.tebben.kist.ui.engine

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.tebben.kist.core.engine.HeavyEnrichmentMode
import io.github.tebben.kist.core.model.EuropeanFormat
import io.github.tebben.kist.core.model.LocalModelInfo
import io.github.tebben.kist.core.model.ModelMemoryTier
import io.github.tebben.kist.core.model.ModelRole
import io.github.tebben.kist.core.model.ModelStatus
import io.github.tebben.kist.core.model.VaultStats
import io.github.tebben.kist.ui.components.CloseGlyph
import io.github.tebben.kist.ui.components.HeaderStyle
import io.github.tebben.kist.ui.components.KeyCap
import io.github.tebben.kist.ui.theme.KistSpacing
import io.github.tebben.kist.ui.theme.LocalKistColors

/**
 * Full-height hardware & FOSS model sheet opened from the top-bar status pill.
 * Groups models by task (Search, Ask/Vision, OCR, Built-in Ranking) with zero cloud/voice UI.
 */
@Composable
fun LocalEngineSheet(
    models: List<LocalModelInfo>,
    stats: VaultStats,
    installedModelsBytes: Long,
    hasHfToken: Boolean,
    isReindexing: Boolean,
    enrichmentQueue: EnrichmentQueueUiState,
    onSelectEnrichmentMode: (HeavyEnrichmentMode) -> Unit,
    onEnrichPending: () -> Unit,
    onDownloadModel: (String) -> Unit,
    onImportModelFiles: (String, List<Uri>) -> Unit,
    onCancelTransfer: (String) -> Unit,
    onSelectModel: (String) -> Unit,
    onLoadModel: (String) -> Unit,
    onUnloadModel: (String) -> Unit,
    onUnloadHeavyModels: () -> Unit,
    onDeleteModel: (String) -> Unit,
    onSaveHfToken: (String) -> Unit,
    onClearHfToken: () -> Unit,
    onReindexVault: () -> Unit,
    onDismiss: () -> Unit,
    headerStyle: HeaderStyle = HeaderStyle.STRIP,
    onSelectHeaderStyle: (HeaderStyle) -> Unit = {},
    securitySection: (@Composable () -> Unit)? = null
) {
    val colors = LocalKistColors.current
    var pendingImportModelId by remember { mutableStateOf<String?>(null) }
    var tokenExpanded by remember { mutableStateOf(false) }

    val hasAuthError = models.any {
        it.status == ModelStatus.ERROR && it.errorMessage?.contains("Hugging Face", ignoreCase = true) == true
    }
    LaunchedEffect(hasAuthError) {
        if (hasAuthError) tokenExpanded = true
    }

    val safLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        val modelId = pendingImportModelId
        pendingImportModelId = null
        if (modelId != null && uris.isNotEmpty()) {
            onImportModelFiles(modelId, uris)
        }
    }

    val hasActiveHeavy = models.any {
        it.memoryTier == ModelMemoryTier.HEAVY && it.status == ModelStatus.ACTIVE
    }
    val embeddingModels = models.filter { it.role == ModelRole.EMBEDDING }
    val visionModels = models.filter { it.role == ModelRole.LLM_VISION }
    val ocrModels = models.filter { it.role == ModelRole.OCR }

    Dialog(
        onDismissRequest = onDismiss,
        // Edge-to-edge so the canvas runs under the status bar instead of leaving a scrim strip at the top.
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Surface(modifier = Modifier.fillMaxSize(), color = colors.canvas) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = KistSpacing.screenPad, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Local Engine", style = MaterialTheme.typography.headlineSmall, color = colors.ink)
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
                        .padding(horizontal = KistSpacing.screenPad, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    HeaderStyleSwitch(headerStyle, onSelectHeaderStyle)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(colors.card)
                            .border(1.dp, colors.border, RoundedCornerShape(8.dp))
                            .padding(horizontal = KistSpacing.cardPadH, vertical = KistSpacing.cardPadV),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Works offline with built-in fallbacks. Download models below to upgrade specific tasks.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.ink
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "HEAVY IDLE UNLOAD: 2 MIN · AUTO-TRIM",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.muted
                            )
                            ModelActionButton(
                                label = "■ FREE HEAVY RAM",
                                action = ModelAction.RELEASE,
                                enabled = hasActiveHeavy,
                                onClick = onUnloadHeavyModels
                            )
                        }
                    }

                    ModelTaskGroup(
                        title = "SEMANTIC SEARCH",
                        requirementTag = "RECOMMENDED",
                        fallbackLabel = "BUILT-IN KEYWORD HASH",
                        description = "Turns notes and queries into meaning vectors for hybrid Vault & Ask search.",
                        roleModels = embeddingModels,
                        onDownload = onDownloadModel,
                        onImportFile = { id -> pendingImportModelId = id; safLauncher.launch(arrayOf("*/*")) },
                        onCancel = onCancelTransfer,
                        onSelect = onSelectModel,
                        onLoad = onLoadModel,
                        onUnload = onUnloadModel,
                        onDelete = onDeleteModel
                    )

                    ModelTaskGroup(
                        title = "ASK & IMAGE VISION",
                        requirementTag = "OPTIONAL · PICK ONE",
                        fallbackLabel = "BUILT-IN EXTRACTIVE RECALL",
                        description = "Writes grounded answers in Ask and describes photos, screenshots, and documents; optional — extractive recall works without it.",
                        roleModels = visionModels,
                        onDownload = onDownloadModel,
                        onImportFile = { id -> pendingImportModelId = id; safLauncher.launch(arrayOf("*/*")) },
                        onCancel = onCancelTransfer,
                        onSelect = onSelectModel,
                        onLoad = onLoadModel,
                        onUnload = onUnloadModel,
                        onDelete = onDeleteModel
                    )

                    ModelTaskGroup(
                        title = "IMAGE OCR",
                        requirementTag = "OPTIONAL",
                        fallbackLabel = "OFF (MANUAL CAPTION ONLY)",
                        description = "Reads text in every image and spots receipts, screenshots, and documents; extracts store names, totals, dates, and serial numbers from receipts.",
                        roleModels = ocrModels,
                        onDownload = onDownloadModel,
                        onImportFile = { id -> pendingImportModelId = id; safLauncher.launch(arrayOf("*/*")) },
                        onCancel = onCancelTransfer,
                        onSelect = onSelectModel,
                        onLoad = onLoadModel,
                        onUnload = onUnloadModel,
                        onDelete = onDeleteModel
                    )

                    BuiltInRankingCard()

                    HuggingFaceTokenCard(
                        expanded = tokenExpanded,
                        hasToken = hasHfToken,
                        onToggle = { tokenExpanded = !tokenExpanded },
                        onSave = onSaveHfToken,
                        onClear = onClearHfToken
                    )

                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "ENRICHMENT QUEUE",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.muted,
                        fontWeight = FontWeight.Bold
                    )
                    EnrichmentQueueCard(
                        state = enrichmentQueue,
                        onSelectMode = onSelectEnrichmentMode,
                        onEnrichPending = onEnrichPending
                    )

                    if (securitySection != null) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "SECURITY",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.muted,
                            fontWeight = FontWeight.Bold
                        )
                        securitySection()
                    }

                    Spacer(Modifier.height(4.dp))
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
                        MetricRow(label = "VAULT SIZE", value = EuropeanFormat.formatBytes(stats.totalSizeBytes))
                        HorizontalDivider(thickness = 1.dp, color = colors.border)
                        MetricRow(label = "MODELS ON DISK", value = EuropeanFormat.formatBytes(installedModelsBytes))
                        HorizontalDivider(thickness = 1.dp, color = colors.border)
                        MetricRow(
                            label = "EMBEDDING",
                            value = stats.activeEmbeddingModelId.ifBlank { "kist-local-hash-256d" }
                        )
                        if (stats.staleVectorCount > 0) {
                            HorizontalDivider(thickness = 1.dp, color = colors.border)
                            MetricRow(
                                label = "INDEX SYNC",
                                value = "${stats.staleVectorCount} / ${stats.memoryCount} NEED RE-INDEX",
                                highlight = true
                            )
                        }
                        val hasInstalledOcr = ocrModels.any {
                            it.status == ModelStatus.DOWNLOADED || it.status == ModelStatus.ACTIVE
                        }
                        if (hasInstalledOcr && stats.pendingImageOcrCount > 0) {
                            HorizontalDivider(thickness = 1.dp, color = colors.border)
                            val plural = if (stats.pendingImageOcrCount == 1) "IMAGE" else "IMAGES"
                            MetricRow(
                                label = "OCR SYNC",
                                value = "${stats.pendingImageOcrCount} $plural NEED OCR",
                                highlight = true
                            )
                        }
                        val hasInstalledLlm = visionModels.any {
                            it.status == ModelStatus.DOWNLOADED || it.status == ModelStatus.ACTIVE
                        }
                        if (hasInstalledLlm && stats.pendingLlmEnrichmentCount > 0) {
                            HorizontalDivider(thickness = 1.dp, color = colors.border)
                            MetricRow(
                                label = "AI SYNC",
                                value = "${stats.pendingLlmEnrichmentCount} / ${stats.memoryCount} NEED AI PASS",
                                highlight = true
                            )
                        }
                        HorizontalDivider(thickness = 1.dp, color = colors.border)
                        MetricRow(label = "PIPELINE", value = "V${stats.pipelineVersion} · FTS4 + ${stats.vectorDimensions}D")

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
                            Box(modifier = Modifier.padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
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
private fun MetricRow(label: String, value: String, highlight: Boolean = false) {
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
            color = if (highlight) colors.signal else colors.ink,
            fontWeight = FontWeight.Bold
        )
    }
}

/** K.01 concept: pick the big display panel or the slim ticker strip (also toggled by tapping the dot matrix). */
@Composable
private fun HeaderStyleSwitch(style: HeaderStyle, onSelect: (HeaderStyle) -> Unit) {
    val colors = LocalKistColors.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "DISPLAY · HEADER STYLE",
            style = MaterialTheme.typography.labelSmall,
            color = colors.muted,
            fontWeight = FontWeight.Bold
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(HeaderStyle.PANEL to "panel", HeaderStyle.STRIP to "strip").forEach { (value, label) ->
                KeyCap(
                    color = colors.signal,
                    armed = style == value,
                    onClick = { onSelect(value) },
                    modifier = Modifier.weight(1f).height(42.dp),
                    showLed = false
                ) { ink ->
                    Text(label, style = MaterialTheme.typography.labelMedium, color = ink, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
