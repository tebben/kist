package io.github.tebben.kist.ui.index

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.tebben.kist.KistContainer
import io.github.tebben.kist.core.data.models.MemorySnapshot
import io.github.tebben.kist.core.engine.HeavyEnrichmentMode
import io.github.tebben.kist.core.engine.HeavyQueueState
import io.github.tebben.kist.core.engine.IdleUnloadOption
import io.github.tebben.kist.core.engine.Sha256Verifier
import io.github.tebben.kist.core.engine.SummaryLanguage
import io.github.tebben.kist.core.engine.SummaryLanguages
import io.github.tebben.kist.core.model.EuropeanFormat
import io.github.tebben.kist.core.model.LocalModelInfo
import io.github.tebben.kist.core.model.ModelInstallSource
import io.github.tebben.kist.core.model.ModelMemoryTier
import io.github.tebben.kist.core.model.ModelRole
import io.github.tebben.kist.core.model.ModelStatus
import io.github.tebben.kist.ui.KistAppState
import io.github.tebben.kist.ui.engine.descriptionFor
import io.github.tebben.kist.ui.engine.modelMemoryRows
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun LocalModelInfo.installed(): Boolean = status == ModelStatus.DOWNLOADED || status == ModelStatus.ACTIVE

/** The model a task runs on: the chosen one, else one that is loaded. */
private fun List<LocalModelInfo>.inUse(): LocalModelInfo? =
    firstOrNull { it.isSelectedForRole } ?: firstOrNull { it.status == ModelStatus.ACTIVE }

/** One line for the settings list: which models search and answer, or that the built-in fallbacks do. */
internal fun aiStatus(models: List<LocalModelInfo>, pendingAi: Int): String {
    if (models.any { it.status == ModelStatus.DOWNLOADING }) return "Downloading a model…"
    val search = models.filter { it.role == ModelRole.EMBEDDING }.inUse()
    val ask = models.filter { it.role == ModelRole.LLM_VISION }.inUse()
    val names = listOfNotNull(search?.displayName, ask?.displayName)
    val line = if (names.isEmpty()) "Built-in search only, no models" else names.joinToString(" · ")
    return if (pendingAi > 0 && ask != null) "$line · $pendingAi waiting" else line
}

private fun queueWords(queueState: HeavyQueueState, runningNow: Boolean): String = when {
    runningNow -> "Running now"
    queueState == HeavyQueueState.RUNNING -> "Running in the background"
    queueState == HeavyQueueState.WAITING_FOR_CHARGING_IDLE -> "Waiting for the charger"
    queueState == HeavyQueueState.QUEUED -> "Queued"
    else -> "Idle"
}

private fun languageWords(language: SummaryLanguage): String = when (language) {
    SummaryLanguage.Auto -> "follows the memory"
    is SummaryLanguage.Fixed -> language.option.nativeName
}

/** Mixed-case reading of a capitals readout (`IN RAM · IDLE 2 MIN` → `In RAM · idle 2 min`). */
private fun readoutWords(text: String): String =
    text.lowercase().replace("ram", "RAM").replace(" gb", " GB").replace(" mb", " MB").replace(" kb", " KB")
        .replaceFirstChar { it.uppercase() }

/**
 * The On-device AI group: the three model tasks, the download token, when the AI pass runs, model memory and the
 * archive index. One section is open at a time.
 */
@Composable
internal fun AiSettings(container: KistContainer, state: KistAppState) {
    val scope = state.scope
    val models by container.modelManager.models.collectAsStateWithLifecycle()
    val installedModelsBytes by container.modelManager.installedModelsBytes.collectAsStateWithLifecycle()
    val hasHfToken by container.modelManager.hasHfToken.collectAsStateWithLifecycle()
    val enrichmentMode by container.enrichmentQueue.mode.collectAsStateWithLifecycle()
    val summaryLanguage by container.summaryLanguage.language.collectAsStateWithLifecycle()
    val isEnrichingNow by container.enrichmentQueue.isEnrichingNow.collectAsStateWithLifecycle()
    val heavyQueueState by container.enrichmentQueue.heavyQueueState.collectAsStateWithLifecycle(initialValue = HeavyQueueState.IDLE)
    val vectorUpdate by container.vectorUpdate.collectAsStateWithLifecycle()
    val idleOption by container.modelIdleSetting.option.collectAsStateWithLifecycle()
    val loadStats by container.modelLifecycleManager.loadStats.collectAsStateWithLifecycle()
    val stats = state.vaultStats

    var open by remember { mutableStateOf<String?>(null) }
    fun toggle(key: String) {
        open = if (open == key) null else key
    }

    // A download refused for want of a token opens the token section.
    val hasAuthError = models.any {
        it.status == ModelStatus.ERROR && it.errorMessage?.contains("Hugging Face", ignoreCase = true) == true
    }
    LaunchedEffect(hasAuthError) { if (hasAuthError) open = "token" }

    var pendingImportModelId by remember { mutableStateOf<String?>(null) }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val modelId = pendingImportModelId
        pendingImportModelId = null
        if (modelId != null && uris.isNotEmpty()) container.modelManager.startSafImport(modelId, uris)
    }
    val actions = ModelActions(
        onDownload = { container.modelManager.startDownload(it) },
        onImport = { id ->
            pendingImportModelId = id
            importLauncher.launch(arrayOf("*/*"))
        },
        onCancel = { container.modelManager.cancelTransfer(it) },
        onSelect = { id ->
            scope.launch {
                container.modelManager.selectModel(id)
                state.refreshStats()
            }
        },
        onLoad = { id ->
            scope.launch {
                container.modelManager.loadModel(id)
                state.refreshStats()
            }
        },
        onUnload = { id ->
            scope.launch {
                container.modelManager.unloadModel(id)
                state.refreshStats()
            }
        },
        onDelete = { id ->
            scope.launch {
                container.modelManager.deleteModel(id)
                state.refreshStats()
            }
        }
    )

    val searchModels = models.filter { it.role == ModelRole.EMBEDDING }
    val askModels = models.filter { it.role == ModelRole.LLM_VISION }
    val ocrModels = models.filter { it.role == ModelRole.OCR }

    Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        ModelTask(
            title = "Search by meaning",
            fallback = "Built-in keyword search",
            about = "Turns notes, questions and photos into meaning, so search also finds things that use other words. Recommended.",
            models = searchModels,
            open = open == "search",
            onToggle = { toggle("search") },
            actions = actions
        )
        SetHair()
        ModelTask(
            title = "Answers and photo descriptions",
            fallback = "Built-in, quotes your memories",
            about = "Writes the answers in Find and describes photos, screenshots and documents. Optional, pick one: " +
                "without it Kist answers by quoting what you saved.",
            models = askModels,
            open = open == "ask",
            onToggle = { toggle("ask") },
            actions = actions
        )
        SetHair()
        ModelTask(
            title = "Text in images",
            fallback = "Off, your own caption only",
            about = "Reads the text in every image and spots receipts, screenshots and documents: shop names, totals, " +
                "dates and serial numbers. Optional.",
            models = ocrModels,
            open = open == "ocr",
            onToggle = { toggle("ocr") },
            actions = actions
        )
        SetHair()

        SetRow("Download token", if (hasHfToken) "Hugging Face token saved" else "None", { toggle("token") }, open = open == "token", alert = hasAuthError && !hasHfToken)
        if (open == "token") {
            SetBody {
                var draft by remember { mutableStateOf("") }
                SetNote(
                    "Needed only to download the gated Gemma 4 files straight from Hugging Face. Importing a file " +
                        "you already have never needs a token."
                )
                SetField(draft, { draft = it }, if (hasHfToken) "•••••••• (token saved)" else "hf_…", secret = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    IxKey(
                        "Save token",
                        {
                            container.modelManager.saveHfToken(draft)
                            draft = ""
                        },
                        Modifier.weight(1f),
                        style = if (draft.isNotBlank()) IxKeyStyle.PRIMARY else IxKeyStyle.OFF
                    )
                    if (hasHfToken) {
                        IxKey(
                            "Remove",
                            {
                                draft = ""
                                container.modelManager.clearHfToken()
                            },
                            Modifier.weight(1f),
                            icon = IxGlyph.TRASH
                        )
                    }
                }
            }
        }
        SetHair()

        val hasInstalledLlm = askModels.any { it.installed() }
        val pendingAi = stats.pendingLlmEnrichmentCount
        val queueBusy = isEnrichingNow || heavyQueueState == HeavyQueueState.RUNNING
        SetRow(
            "AI pass",
            buildString {
                append(queueWords(heavyQueueState, isEnrichingNow))
                if (hasInstalledLlm && pendingAi > 0 && !queueBusy) append(" · $pendingAi waiting")
                append(" · writes in ${languageWords(summaryLanguage)}")
            },
            { toggle("pass") },
            open = open == "pass",
            alert = queueBusy
        )
        if (open == "pass") {
            SetBody {
                SetNote(
                    "What you save is searchable right away. The heavier pass that writes captions, summaries and " +
                        "tags and picks a Space can wait until the phone is charging and idle."
                )
                SetLabel("Run it")
                SetChoice(
                    options = listOf(
                        HeavyEnrichmentMode.IMMEDIATE to "Right away",
                        HeavyEnrichmentMode.CHARGING_AND_IDLE to "Charging and idle"
                    ),
                    selected = enrichmentMode,
                    onSelect = { container.enrichmentQueue.setMode(it) }
                )
                SetFact("Waiting", if (hasInstalledLlm) countWords(pendingAi, "memory", "memories") else "No answer model installed")
                if (queueBusy) SetProgress(null)
                IxKey(
                    if (queueBusy) "Working…" else "Run it now",
                    { container.enrichmentQueue.enrichPendingNow() },
                    Modifier.fillMaxWidth(),
                    style = if (hasInstalledLlm && pendingAi > 0 && !queueBusy) IxKeyStyle.PRIMARY else IxKeyStyle.OFF
                )

                SetSubhead("Language of summaries", languageWords(summaryLanguage))
                SummaryLanguagePicker(summaryLanguage, container.summaryLanguage::set)
                SetNote(descriptionFor(summaryLanguage))
                SetNote("Notes and the text read from images and files stay as written. Re-index to rewrite older summaries.")
            }
        }
        SetHair()

        val memoryOpen = open == "memory"
        var snapshot by remember { mutableStateOf<MemorySnapshot?>(null) }
        var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }
        LaunchedEffect(memoryOpen) {
            do {
                snapshot = withContext(Dispatchers.IO) { container.processMemory.snapshot() }
                nowMs = System.currentTimeMillis()
                if (memoryOpen) delay(MEMORY_REFRESH_MS)
            } while (memoryOpen)
        }
        val memoryRows = modelMemoryRows(models, loadStats, nowMs)
        val inRam = memoryRows.count { it.inRam }
        val hasActiveHeavy = models.any { it.memoryTier == ModelMemoryTier.HEAVY && it.status == ModelStatus.ACTIVE }
        SetRow(
            "Memory",
            listOfNotNull(
                if (inRam == 0) "No model loaded" else countWords(inRam, "model") + " loaded",
                snapshot?.let { "Kist uses ${EuropeanFormat.formatBytes(it.appPssBytes)}" }
            ).joinToString(" · "),
            { toggle("memory") },
            open = memoryOpen
        )
        if (memoryOpen) {
            SetBody {
                SetLabel("Unload a model when unused for")
                SetChoice(
                    options = IdleUnloadOption.entries.map { it to it.label.replaceFirstChar { ch -> ch.uppercase() } },
                    selected = idleOption,
                    onSelect = container.modelIdleSetting::set
                )
                SetNote(descriptionFor(idleOption))
                IxKey(
                    "Free the memory now",
                    { scope.launch { container.modelManager.unloadHeavyModels() } },
                    Modifier.fillMaxWidth(),
                    style = if (hasActiveHeavy) IxKeyStyle.OUTLINE else IxKeyStyle.OFF
                )
                Column {
                    snapshot?.let { snap ->
                        SetFact("Kist uses", EuropeanFormat.formatBytes(snap.appPssBytes))
                        snap.graphicsBytes?.takeIf { it > 0L }?.let { SetFact("Of which graphics", EuropeanFormat.formatBytes(it)) }
                        SetFact(
                            "Phone free",
                            "${EuropeanFormat.formatBytes(snap.phoneAvailableBytes)} of ${EuropeanFormat.formatBytes(snap.phoneTotalBytes)}" +
                                if (snap.phoneLowMemory) " · low" else "",
                            alert = snap.phoneLowMemory
                        )
                    }
                    memoryRows.forEach { row ->
                        SetFact(
                            readoutWords(row.name),
                            readoutWords(row.state) + "\n" + (row.lastLoad?.let { "last load " + it.lowercase().replace(" gb", " GB").replace(" mb", " MB") } ?: "not loaded since start"),
                            alert = row.state == "IN USE"
                        )
                    }
                }
                SetNote(
                    "Measured the way Android's own memory report does. The cost of a load is Kist's memory just " +
                        "after it minus just before, so it can include other work that ran at the same moment."
                )
            }
        }
        SetHair()

        val updatingVectors = vectorUpdate != null
        val needs = listOfNotNull(
            stats.staleVectorCount.takeIf { it > 0 }?.let { "$it need search data" },
            stats.pendingImageOcrCount.takeIf { it > 0 && ocrModels.any { m -> m.installed() } }?.let { countWords(it, "image") + " to read" },
            stats.failedCount.takeIf { it > 0 }?.let { "$it failed" }
        )
        SetRow(
            "Archive index",
            when {
                state.isReindexing -> "Re-indexing…"
                updatingVectors -> "Updating search data…"
                needs.isNotEmpty() -> needs.joinToString(" · ")
                else -> countWords(stats.memoryCount, "memory", "memories") + ", all indexed"
            },
            { toggle("archive") },
            open = open == "archive",
            alert = state.isReindexing || updatingVectors || needs.isNotEmpty()
        )
        if (open == "archive") {
            SetBody {
                Column {
                    SetFact("Memories", stats.memoryCount.toString())
                    SetFact("Vault size", EuropeanFormat.formatBytes(stats.totalSizeBytes))
                    SetFact("Models on disk", EuropeanFormat.formatBytes(installedModelsBytes))
                    SetFact("Search model", stats.activeEmbeddingModelId.ifBlank { "kist-local-hash-256d" })
                    if (stats.staleVectorCount > 0) {
                        SetFact("Search data", "${stats.staleVectorCount} of ${stats.memoryCount} missing", alert = true)
                    }
                    if (ocrModels.any { it.installed() } && stats.pendingImageOcrCount > 0) {
                        SetFact("Images", countWords(stats.pendingImageOcrCount, "image") + " still to read", alert = true)
                    }
                    if (hasInstalledLlm && pendingAi > 0) {
                        SetFact("AI pass", "$pendingAi of ${stats.memoryCount} waiting", alert = true)
                    }
                    if (stats.failedCount > 0) {
                        SetFact("Failed", "${stats.failedCount} of ${stats.memoryCount} need a retry", alert = true)
                    }
                    SetFact("Pipeline", "v${stats.pipelineVersion} · FTS4 + ${stats.vectorDimensions}D")
                }
                if (state.isReindexing || updatingVectors) SetProgress(vectorUpdate?.let { (done, total) -> if (total > 0) done.toFloat() / total else null })
                if (stats.failedCount > 0) {
                    IxKey(
                        "Retry the failed ones",
                        state::startRetryFailed,
                        Modifier.fillMaxWidth(),
                        style = if (state.isReindexing) IxKeyStyle.OFF else IxKeyStyle.PRIMARY
                    )
                    SetNote("Reads only the memories whose last read or AI pass failed. Each one says why on its own page.")
                }
                if (stats.staleVectorCount > 0 || updatingVectors) {
                    IxKey(
                        vectorUpdate?.let { (done, total) -> "Updating… $done of $total" } ?: "Update search data",
                        container::updateSearchVectors,
                        Modifier.fillMaxWidth(),
                        style = if (state.isReindexing || updatingVectors) IxKeyStyle.OFF else IxKeyStyle.PRIMARY
                    )
                    SetNote("Adds only what the search model is missing, from stored text and photos, without reading images or running the AI pass again.")
                }
                IxKey(
                    if (state.isReindexing) "Re-indexing…" else "Re-index everything",
                    state::startReindex,
                    Modifier.fillMaxWidth(),
                    style = if (state.isReindexing) IxKeyStyle.OFF else IxKeyStyle.OUTLINE
                )
                SetNote("Reads every memory again with the models you have now. Your notes, photos and edits are never changed.")
            }
        }
        SetHair()

        SetBody(Modifier.padding(top = 14.dp)) {
            SetNote(
                "Ranking and date maths are built in: Kist merges keyword and meaning results and works out exact " +
                    "dates and ages itself, so there is nothing to download for those. Everything here runs on this phone."
            )
        }
    }
}

private class ModelActions(
    val onDownload: (String) -> Unit,
    val onImport: (String) -> Unit,
    val onCancel: (String) -> Unit,
    val onSelect: (String) -> Unit,
    val onLoad: (String) -> Unit,
    val onUnload: (String) -> Unit,
    val onDelete: (String) -> Unit
)

/** One task (search, answers, text in images) with the models that can do it. */
@Composable
private fun ModelTask(
    title: String,
    fallback: String,
    about: String,
    models: List<LocalModelInfo>,
    open: Boolean,
    onToggle: () -> Unit,
    actions: ModelActions
) {
    val inUse = models.inUse()
    val downloading = models.any { it.status == ModelStatus.DOWNLOADING }
    SetRow(
        title,
        when {
            inUse != null -> inUse.displayName + if (inUse.status == ModelStatus.ACTIVE) " · loaded" else " · ready"
            downloading -> "Downloading…"
            else -> fallback
        },
        onToggle,
        open = open,
        alert = downloading
    )
    if (open) {
        SetBody {
            SetNote(about)
            models.forEach { model -> ModelCard(model, actions) }
        }
    }
}

/** A model you can download or import: what it is, where it stands, and what you can do with it now. */
@Composable
private fun ModelCard(model: LocalModelInfo, actions: ModelActions) {
    val c = LocalIndexColors.current
    val live = model.status == ModelStatus.ACTIVE || (model.status == ModelStatus.DOWNLOADED && model.isSelectedForRole)
    Column(
        modifier = Modifier.fillMaxWidth().border(1.5.dp, if (live) c.line else c.hair).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(model.displayName, style = Ix.title, color = c.ink, modifier = Modifier.weight(1f))
            IxLabel(
                when {
                    model.status == ModelStatus.ACTIVE -> "Loaded"
                    model.status == ModelStatus.DOWNLOADED && model.isSelectedForRole -> "In use"
                    model.status == ModelStatus.DOWNLOADED -> "On this phone"
                    model.status == ModelStatus.DOWNLOADING -> "Downloading"
                    model.status == ModelStatus.ERROR -> "Failed"
                    else -> "Not downloaded"
                },
                color = when (model.status) {
                    ModelStatus.ACTIVE, ModelStatus.DOWNLOADING, ModelStatus.ERROR -> c.accentInk
                    else -> c.ink3
                }
            )
        }
        IxLabel(
            listOfNotNull(
                model.recommendationBadge,
                EuropeanFormat.formatBytes(model.sizeBytes),
                model.runtimeLabel,
                model.license,
                if (model.memoryTier == ModelMemoryTier.WARM) "light" else "heavy",
                "needs token".takeIf { model.requiresHfToken }
            ).joinToString(" · "),
            maxLines = 2
        )
        SetNote(model.details)
        if (!model.isRuntimeWired) SetNote("The files can be put in place already. Kist cannot run this model yet.")

        model.verifiedSha256?.let { sha ->
            val source = when (model.installSource) {
                ModelInstallSource.HUGGING_FACE -> "Hugging Face"
                ModelInstallSource.SIDELOAD -> "imported file"
                ModelInstallSource.NONE -> "local"
            }
            IxLabel(
                "Checked · SHA-256 ${Sha256Verifier.shortFingerprint(sha)} · $source · ${EuropeanFormat.formatBytes(model.installedBytes)}",
                maxLines = 2
            )
        }

        if (model.status == ModelStatus.DOWNLOADING) {
            val progress = model.transferProgress
            if (progress != null && progress.totalBytes > 0L) {
                SetProgress(progress.fraction)
                IxLabel(
                    "${(progress.fraction * 100).toInt()} % · ${EuropeanFormat.formatBytes(progress.bytesTransferred)} of " +
                        "${EuropeanFormat.formatBytes(progress.totalBytes)} · ${progress.currentFileName} (${progress.fileIndex}/${progress.fileCount})",
                    color = c.ink,
                    maxLines = 2
                )
            } else {
                SetProgress(null)
            }
        }
        if (model.partialArtifactNames.isNotEmpty() && model.status != ModelStatus.DOWNLOADING) {
            IxLabel(
                "Partly here (${model.partialArtifactNames.size}/${model.artifacts.size}): ${model.partialArtifactNames.joinToString(", ")}",
                maxLines = 3
            )
        }
        model.errorMessage?.let { SetNote(it, alert = true) }

        Row(Modifier.fillMaxWidth().padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            when (model.status) {
                ModelStatus.NOT_DOWNLOADED, ModelStatus.ERROR -> {
                    IxKey("Download", { actions.onDownload(model.id) }, Modifier.weight(1f), style = IxKeyStyle.PRIMARY)
                    IxKey("Import file", { actions.onImport(model.id) }, Modifier.weight(1f), icon = IxGlyph.FILE)
                }
                ModelStatus.DOWNLOADING -> IxKey("Cancel", { actions.onCancel(model.id) }, Modifier.weight(1f), icon = IxGlyph.STOP)
                ModelStatus.DOWNLOADED -> {
                    if (model.isSelectedForRole) {
                        IxKey("Load now", { actions.onLoad(model.id) }, Modifier.weight(1f), style = IxKeyStyle.FILLED)
                    } else {
                        IxKey("Use this one", { actions.onSelect(model.id) }, Modifier.weight(1f), style = IxKeyStyle.PRIMARY)
                    }
                    IxKey("Delete", { actions.onDelete(model.id) }, Modifier.weight(1f), icon = IxGlyph.TRASH)
                }
                ModelStatus.ACTIVE -> {
                    IxKey("Free its memory", { actions.onUnload(model.id) }, Modifier.weight(1f))
                    IxKey("Delete", { actions.onDelete(model.id) }, Modifier.weight(1f), icon = IxGlyph.TRASH)
                }
            }
        }
    }
}

/** English, follow the memory, or one language from a list that folds open under the keys. */
@Composable
private fun SummaryLanguagePicker(language: SummaryLanguage, onSelect: (SummaryLanguage) -> Unit) {
    val c = LocalIndexColors.current
    var listOpen by remember { mutableStateOf(false) }
    val other = (language as? SummaryLanguage.Fixed)?.option?.takeIf { it != SummaryLanguages.ENGLISH }
    val choice = when {
        other != null || listOpen -> "other"
        language == SummaryLanguage.Auto -> "auto"
        else -> "english"
    }
    SetChoice(
        options = listOf("english" to "English", "auto" to "Follow memory", "other" to (other?.nativeName ?: "Other…")),
        selected = choice,
        onSelect = { picked ->
            when (picked) {
                "english" -> {
                    listOpen = false
                    onSelect(SummaryLanguage.DEFAULT)
                }
                "auto" -> {
                    listOpen = false
                    onSelect(SummaryLanguage.Auto)
                }
                else -> listOpen = !listOpen
            }
        }
    )
    if (listOpen) {
        Column(Modifier.fillMaxWidth().border(1.5.dp, c.line)) {
            SummaryLanguages.ALL.filter { it != SummaryLanguages.ENGLISH }.forEachIndexed { index, option ->
                if (index > 0) IxRule(thick = 1.dp, color = c.hair)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(role = Role.RadioButton) {
                            listOpen = false
                            onSelect(SummaryLanguage.Fixed(option))
                        }
                        .padding(horizontal = 12.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(option.nativeName, style = Ix.title, color = c.ink, modifier = Modifier.weight(1f))
                    IxLabel(option.code)
                    if (option == other) IxIcon(IxGlyph.CHECK, c.accentInk, 16.dp)
                }
            }
        }
    }
}

private const val MEMORY_REFRESH_MS = 2_000L
