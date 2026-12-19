package io.github.tebben.kist.ui.engine

import androidx.compose.runtime.CompositionLocalProvider
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.tebben.kist.core.engine.HeavyEnrichmentMode
import io.github.tebben.kist.core.engine.SummaryLanguage
import io.github.tebben.kist.core.model.EuropeanFormat
import io.github.tebben.kist.core.model.LocalModelInfo
import io.github.tebben.kist.core.model.ModelMemoryTier
import io.github.tebben.kist.core.model.ModelRole
import io.github.tebben.kist.core.model.ModelStatus
import io.github.tebben.kist.core.model.VaultStats
import io.github.tebben.kist.ui.components.FieldNote
import io.github.tebben.kist.ui.components.ActivityMeter
import io.github.tebben.kist.ui.components.CloseGlyph
import io.github.tebben.kist.ui.components.DotMatrixText
import androidx.compose.ui.unit.sp
import io.github.tebben.kist.ui.components.HeaderStyle
import io.github.tebben.kist.ui.components.KeyCap
import io.github.tebben.kist.ui.components.Led
import androidx.compose.ui.graphics.luminance
import io.github.tebben.kist.ui.components.op1TopCatchlight
import io.github.tebben.kist.ui.components.Op1CircleKey
import io.github.tebben.kist.ui.components.Op1OledModeGlyph
import io.github.tebben.kist.ui.components.Op1SeamWidth
import io.github.tebben.kist.ui.components.Op1TileCorner
import io.github.tebben.kist.ui.components.Op1UnibodySideRail
import io.github.tebben.kist.ui.components.op1MicroGrain
import io.github.tebben.kist.ui.components.op1OledGlass
import io.github.tebben.kist.ui.components.op1Palette
import io.github.tebben.kist.ui.components.op1RecessedBezel
import io.github.tebben.kist.ui.components.rememberKistHaptics
import io.github.tebben.kist.ui.theme.KistSpacing
import io.github.tebben.kist.ui.theme.LocalKistColors
import io.github.tebben.kist.ui.theme.ThemeMode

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
    /** Reads every memory with a recorded failure again. */
    onRetryFailed: () -> Unit = {},
    headerStyle: HeaderStyle = HeaderStyle.STRIP,
    onSelectHeaderStyle: (HeaderStyle) -> Unit = {},
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    onSelectThemeMode: (ThemeMode) -> Unit = {},
    securitySection: (@Composable () -> Unit)? = null,
    /** Places (ADR 0013); like [securitySection] the caller draws its own numbered header. */
    placesSection: (@Composable () -> Unit)? = null,
    summaryLanguage: SummaryLanguage = SummaryLanguage.DEFAULT,
    onSelectSummaryLanguage: (SummaryLanguage) -> Unit = {},
    /** Encrypted backup (ADR 0014), drawn by the caller, which owns the file pickers and dialogs. */
    backupSection: (@Composable () -> Unit)? = null,
    /** Local reminders for memory events, drawn by the caller with the [number] it is given; after Backup. */
    remindersSection: (@Composable (number: String) -> Unit)? = null,
    /** ADR 0016: embed-only pass for vectors the search model is missing; `null` progress when idle. */
    vectorUpdateProgress: Pair<Int, Int>? = null,
    onUpdateSearchVectors: () -> Unit = {},
    /** **Unload after idle** choice, for the note under the display (e.g. `5 min`, `never`). */
    idleUnloadLabel: String = "5 min",
    /** Model memory readout and idle setting, drawn by the caller with the [number] it is given; last section. */
    modelMemorySection: (@Composable (number: String) -> Unit)? = null
) {
    val colors = LocalKistColors.current
    var pendingImportModelId by remember { mutableStateOf<String?>(null) }
    var tokenExpanded by remember { mutableStateOf(false) }
    // The sheet opens as an index of closed rows with live values; one section is open at a time.
    val index = remember { EngineIndexState() }

    val hasAuthError = models.any {
        it.status == ModelStatus.ERROR && it.errorMessage?.contains("Hugging Face", ignoreCase = true) == true
    }
    LaunchedEffect(hasAuthError) {
        if (hasAuthError) {
            tokenExpanded = true
            index.open = "06"
        }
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

    val palette = op1Palette()
    val engineBusy = models.any { it.status == ModelStatus.DOWNLOADING }
    val engineHasRam = models.any { it.status == ModelStatus.ACTIVE }
    val engineAccent = when {
        engineBusy -> colors.signal
        engineHasRam -> colors.ledGreen
        else -> colors.signal
    }

    Dialog(
        onDismissRequest = onDismiss,
        // Edge-to-edge so the anodized unibody runs under the status bar cleanly.
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(palette.chassis)
                .op1MicroGrain(0.048f, coarse = true)
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 7.dp, end = 5.dp, top = 4.dp, bottom = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxSize()
                        .op1RecessedBezel(palette, cornerRadius = 6.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(palette.seam)
                        .padding(Op1SeamWidth),
                    verticalArrangement = Arrangement.spacedBy(Op1SeamWidth)
                ) {
                    EngineDisplay(
                        models = models,
                        installedModelsBytes = installedModelsBytes,
                        onDismiss = onDismiss
                    )

                    val isLightTile = palette.tileFlat.luminance() > 0.5f
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(Op1TileCorner))
                            .background(palette.tileFlat)
                            .op1TopCatchlight(isLightTile)
                            .verticalScroll(rememberScrollState())
                            .padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 24.dp),
                    ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FieldNote(
                            text = if (idleUnloadLabel == "never") {
                                "Works offline with built-in fallbacks. Models stay loaded until Android needs the RAM."
                            } else {
                                "Works offline with built-in fallbacks. Models unload after $idleUnloadLabel idle."
                            },
                            modifier = Modifier.weight(1f)
                        )
                        ModelActionButton(
                            label = "■ free ram",
                            action = ModelAction.RELEASE,
                            enabled = hasActiveHeavy,
                            onClick = onUnloadHeavyModels
                        )
                    }

                    CompositionLocalProvider(LocalEngineIndex provides index) {
                    EngineSection(
                        number = "01",
                        title = "DISPLAY",
                        led = colors.signal,
                        value = "${if (headerStyle == HeaderStyle.STRIP) "STRIP" else "BIG"} · ${themeMode.label}"
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            HeaderStyleSwitch(headerStyle, onSelectHeaderStyle)
                            ThemeModeSwitch(themeMode, onSelectThemeMode)
                        }
                    }

                    ModelTaskGroup(
                        number = "02",
                        title = "SEMANTIC SEARCH",
                        requirementTag = "RECOMMENDED",
                        fallbackLabel = "BUILT-IN KEYWORD HASH",
                        description = "Turns notes, queries, and photos into meaning vectors for hybrid Vault & Ask search.",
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
                        number = "03",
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
                        number = "04",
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

                    EngineSection(
                        number = "06",
                        title = "HUGGING FACE TOKEN",
                        led = if (hasHfToken) colors.ledGreen else colors.muted,
                        value = if (hasHfToken) "SAVED" else "NONE"
                    ) {
                        HuggingFaceTokenCard(
                            expanded = tokenExpanded,
                            hasToken = hasHfToken,
                            onToggle = { tokenExpanded = !tokenExpanded },
                            onSave = onSaveHfToken,
                            onClear = onClearHfToken
                        )
                    }

                    val queueBusy = enrichmentQueue.isEnrichingNow ||
                        enrichmentQueue.queueState == io.github.tebben.kist.core.engine.HeavyQueueState.RUNNING
                    EngineSection(
                        number = "07",
                        title = "ENRICHMENT QUEUE",
                        led = if (queueBusy) colors.signal else colors.muted,
                        value = when {
                            queueBusy -> "RUNNING"
                            enrichmentQueue.pendingAiCount > 0 -> "${enrichmentQueue.pendingAiCount} PENDING"
                            else -> "IDLE"
                        },
                        valueColor = if (queueBusy) colors.signal else null
                    ) {
                        EnrichmentQueueCard(
                            state = enrichmentQueue,
                            onSelectMode = onSelectEnrichmentMode,
                            onEnrichPending = onEnrichPending
                        )
                        SummaryLanguageCard(language = summaryLanguage, onSelect = onSelectSummaryLanguage)
                    }

                    // 08 SECURITY: the caller draws its own section header so the LED can follow the lock state.
                    securitySection?.invoke()

                    // 09 PLACES: also drawn by the caller, after Security.
                    placesSection?.invoke()

                    // 10 BACKUP (roadmap 4.2): drawn by the caller, after Places.
                    backupSection?.invoke()

                    val beforeReminders = 8 + listOfNotNull(securitySection, placesSection, backupSection).size
                    remindersSection?.invoke("%02d".format(beforeReminders))

                    val archiveNumber = beforeReminders + if (remindersSection != null) 1 else 0
                    EngineSection(
                        number = "%02d".format(archiveNumber),
                        title = "ARCHIVE INDEX",
                        led = if (isReindexing) colors.signal else colors.ledGreen,
                        value = if (isReindexing) "RE-INDEXING" else "${stats.memoryCount} MEM · V${stats.pipelineVersion}",
                        valueColor = if (isReindexing) colors.signal else null
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            MetricRow(label = "MEMORIES", value = "${stats.memoryCount}")
                            MetricRow(label = "VAULT SIZE", value = EuropeanFormat.formatBytes(stats.totalSizeBytes))
                            MetricRow(label = "MODELS ON DISK", value = EuropeanFormat.formatBytes(installedModelsBytes))
                            MetricRow(
                                label = "EMBEDDING",
                                value = stats.activeEmbeddingModelId.ifBlank { "kist-local-hash-256d" }
                            )
                            if (stats.staleVectorCount > 0) {
                                MetricRow(
                                    label = "INDEX SYNC",
                                    value = "${stats.staleVectorCount} / ${stats.memoryCount} NEED VECTORS",
                                    highlight = true
                                )
                            }
                            val hasInstalledOcr = ocrModels.any {
                                it.status == ModelStatus.DOWNLOADED || it.status == ModelStatus.ACTIVE
                            }
                            if (hasInstalledOcr && stats.pendingImageOcrCount > 0) {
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
                                MetricRow(
                                    label = "AI SYNC",
                                    value = "${stats.pendingLlmEnrichmentCount} / ${stats.memoryCount} NEED AI PASS",
                                    highlight = true
                                )
                            }
                            if (stats.failedCount > 0) {
                                MetricRow(
                                    label = "FAILED",
                                    value = "${stats.failedCount} / ${stats.memoryCount} NEED RETRY",
                                    highlight = true
                                )
                            }
                            MetricRow(label = "PIPELINE", value = "V${stats.pipelineVersion} · FTS4 + ${stats.vectorDimensions}D")
                        }

                        if (stats.failedCount > 0) {
                            KeyCap(
                                color = colors.signal,
                                armed = false,
                                enabled = !isReindexing,
                                onClick = onRetryFailed,
                                modifier = Modifier.fillMaxWidth().height(42.dp)
                            ) { _ ->
                                Text(
                                    text = "↻ retry failed",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (isReindexing) colors.muted else colors.signal,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Text(
                                text = "Reads only the memories whose last read or AI pass failed. Each one shows why under DETAILS.",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.muted
                            )
                        }

                        val updatingVectors = vectorUpdateProgress != null
                        if (stats.staleVectorCount > 0 || updatingVectors) {
                            KeyCap(
                                color = colors.signal,
                                armed = false,
                                enabled = !isReindexing && !updatingVectors,
                                onClick = onUpdateSearchVectors,
                                modifier = Modifier.fillMaxWidth().height(42.dp)
                            ) { _ ->
                                Text(
                                    text = vectorUpdateProgress?.let { (done, total) -> "updating vectors… $done / $total" }
                                        ?: "↻ update search vectors",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (updatingVectors) colors.muted else colors.signal,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Text(
                                text = "Embeds only what the search model is missing, from stored text and photos, without re-running OCR or the AI pass.",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.muted
                            )
                        }
                        if (isReindexing || updatingVectors) {
                            ActivityMeter(busy = true, color = colors.signal)
                        }
                        KeyCap(
                            color = colors.signal,
                            armed = false,
                            enabled = !isReindexing,
                            onClick = onReindexVault,
                            modifier = Modifier.fillMaxWidth().height(42.dp)
                        ) { _ ->
                            Text(
                                text = if (isReindexing) "re-indexing…" else "↻ re-index vault",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (isReindexing) colors.muted else colors.signal,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    // Last: model RAM readout and the Unload after idle keys, drawn by the caller.
                    modelMemorySection?.invoke("%02d".format(archiveNumber + 1))
                    }
                    }
                }
                Op1UnibodySideRail(
                    accentColor = engineAccent,
                    busy = engineBusy
                )
            }
        }
    }
}

/**
 * Unibody OP-1 engine header: flush inlaid pitch-black OLED glass (`ENGINE` dot-matrix + status LED +
 * live stats ticker + bottom-right 3×3 matrix) paired with a circular OP-1 `×` key in the exact `ENG` slot.
 */
@Composable
private fun EngineDisplay(
    models: List<LocalModelInfo>,
    installedModelsBytes: Long,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalKistColors.current
    val palette = op1Palette()
    val oledShape = RoundedCornerShape(topStart = 4.dp, topEnd = Op1TileCorner, bottomStart = Op1TileCorner, bottomEnd = Op1TileCorner)
    val inRam = models.count { it.status == ModelStatus.ACTIVE }
    val installed = models.count { it.status == ModelStatus.DOWNLOADED || it.status == ModelStatus.ACTIVE }
    val busy = models.any { it.status == ModelStatus.DOWNLOADING }
    val led = when {
        busy -> colors.signal
        inRam > 0 -> colors.ledGreen
        else -> colors.displayMuted
    }
    Row(
        modifier = modifier.fillMaxWidth().height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(Op1SeamWidth)
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .clip(oledShape)
                .background(colors.display)
                .op1OledGlass()
                .border(1.dp, palette.oledRim, oledShape)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                DotMatrixText(
                    text = "ENGINE",
                    lit = if (busy || inRam > 0) led else colors.displayInk,
                    unlit = colors.displayDim,
                    pitch = 2.6.dp
                )
                Spacer(Modifier.weight(1f))
                Led(color = led, blinking = busy)
                Text(
                    text = if (busy) "FETCHING" else if (inRam > 0) "READY" else "FALLBACK",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp),
                    color = colors.displayMuted,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(colors.displayDim))
            Row(
                modifier = Modifier.fillMaxWidth().height(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(Modifier.width(2.dp).height(9.dp).clip(RoundedCornerShape(1.dp)).background(if (busy || inRam > 0) led else colors.signal))
                Text(
                    text = "RAM $inRam · INST $installed · DISK ${EuropeanFormat.formatBytes(installedModelsBytes)} · OFFLINE",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                    color = colors.displayInk,
                    maxLines = 1,
                    modifier = Modifier.weight(1f)
                )
                Op1OledModeGlyph(
                    modeIndex = 1,
                    accentColor = if (busy || inRam > 0) led else colors.signal,
                    busy = busy,
                    size = 13.dp
                )
            }
        }
        Op1CircleKey(
            onClick = onDismiss,
            description = "Close Local Engine",
            diameter = 38.dp,
            cornerShape = RoundedCornerShape(topStart = Op1TileCorner, topEnd = 4.dp, bottomStart = Op1TileCorner, bottomEnd = Op1TileCorner),
            modifier = Modifier.width(54.dp).fillMaxHeight()
        ) { ink ->
            CloseGlyph(color = ink, size = 14.dp)
        }
    }
}

@Composable
internal fun MetricRow(label: String, value: String, highlight: Boolean = false) {
    val colors = LocalKistColors.current
    val border = colors.border
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .drawBehind {
                drawLine(border, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
            }
            .padding(vertical = 8.dp),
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
    val haptics = rememberKistHaptics()
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = "HEADER READOUT",
            style = MaterialTheme.typography.labelSmall,
            color = colors.muted
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(HeaderStyle.PANEL to "panel", HeaderStyle.STRIP to "strip").forEach { (value, label) ->
                KeyCap(
                    color = colors.signal,
                    armed = style == value,
                    onClick = {
                        haptics.tick()
                        onSelect(value)
                    },
                    modifier = Modifier.weight(1f).height(42.dp),
                    showLed = false
                ) { ink ->
                    Text(label, style = MaterialTheme.typography.labelMedium, color = ink, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

/** Finish override: follow Android system setting, or force OP-1 Field Light / Anodized Dark. */
@Composable
private fun ThemeModeSwitch(mode: ThemeMode, onSelect: (ThemeMode) -> Unit) {
    val colors = LocalKistColors.current
    val haptics = rememberKistHaptics()
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = "CHASSIS FINISH",
            style = MaterialTheme.typography.labelSmall,
            color = colors.muted
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(
                ThemeMode.SYSTEM to "system",
                ThemeMode.LIGHT to "light",
                ThemeMode.DARK to "dark"
            ).forEach { (value, label) ->
                KeyCap(
                    color = colors.signal,
                    armed = mode == value,
                    onClick = {
                        haptics.tick()
                        onSelect(value)
                    },
                    modifier = Modifier.weight(1f).height(42.dp),
                    showLed = false
                ) { ink ->
                    Text(label, style = MaterialTheme.typography.labelMedium, color = ink, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
