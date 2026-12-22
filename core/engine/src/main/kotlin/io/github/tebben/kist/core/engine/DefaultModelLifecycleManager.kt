package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.LocalModelInfo
import io.github.tebben.kist.core.model.MemoryPressureLevel
import io.github.tebben.kist.core.model.ModelInstallSource
import io.github.tebben.kist.core.model.ModelMemoryTier
import io.github.tebben.kist.core.model.ModelRole
import io.github.tebben.kist.core.model.ModelStatus
import io.github.tebben.kist.core.model.ModelTransferProgress
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

/**
 * Pure-JVM lifecycle coordinator enforcing Pixel 7 Pro RAM discipline:
 * - Mutual exclusion across [ModelMemoryTier.HEAVY] models (Gemma 4 `E2B` vs `E4B`)
 * - Warm retention for lightweight [ModelMemoryTier.WARM] weights (EmbeddingGemma, PaddleOCR) alongside a heavy VLM
 * - Automatic idle eviction after [idleTimeoutMs] per tier (heavy only by default; the app passes the user's
 *   **Unload after idle** choice for every tier). A model inside an inference ([ModelUseTracker]) or held by
 *   [evictionHold] (the ingest queue is working) is never evicted; the check runs again a little later.
 * - Explicit memory-pressure trim handling (`BACKGROUND` / `MODERATE` / `CRITICAL`)
 * - Load cost readout ([loadStats]): duration and the app's RAM before and after each load via [memoryProbe]
 */
class DefaultModelLifecycleManager(
    private val catalog: List<LocalModelInfo> = ModelCatalog.defaultModels,
    private val storage: ModelStorageBackend,
    private val runtimes: Map<String, ManagedModelRuntime>,
    private val scope: CoroutineScope,
    heavyIdleTimeoutMs: Long = DEFAULT_HEAVY_IDLE_TIMEOUT_MS,
    /** Idle time before a loaded model of this tier is unloaded; `0` or less keeps it until memory pressure. */
    private val idleTimeoutMs: (ModelMemoryTier) -> Long = { tier ->
        if (tier == ModelMemoryTier.HEAVY) heavyIdleTimeoutMs else 0L
    },
    /** True while background ingest still has work; idle eviction waits until it is false. */
    private val evictionHold: () -> Boolean = { false },
    /** The app's current RAM use in bytes, or `null`; read just before and after each load. */
    private val memoryProbe: () -> Long? = { null },
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val delayFn: suspend (Long) -> Unit = { delay(it) },
    initialSelectedByRole: Map<ModelRole, String> = emptyMap()
) : ModelLifecycleManager, ModelUseTracker {

    private val catalogById = catalog.associateBy { it.id }
    private val stateMutex = Mutex()
    private val loadedIds = linkedSetOf<String>()
    private val lastUsedMs = ConcurrentHashMap<String, Long>()
    private val inUseCounts = ConcurrentHashMap<String, Int>()
    private val idleJobs = mutableMapOf<String, Job>()
    private val transferProgressById = mutableMapOf<String, ModelTransferProgress>()
    private val errorById = mutableMapOf<String, String>()
    private val selectedByRole = mutableMapOf<ModelRole, String>().apply { putAll(initialSelectedByRole) }

    private val _models = MutableStateFlow(buildSnapshotLocked())
    override val models: StateFlow<List<LocalModelInfo>> = _models.asStateFlow()

    private val _loadStats = MutableStateFlow<Map<String, ModelLoadStats>>(emptyMap())

    /** Per-model load cost and idle-unload history since the app started; keyed by model id. */
    val loadStats: StateFlow<Map<String, ModelLoadStats>> = _loadStats.asStateFlow()

    override suspend fun listModels(): List<LocalModelInfo> = models.value

    override suspend fun ensureLoaded(modelId: String): Boolean = stateMutex.withLock {
        val spec = catalogById[modelId] ?: return@withLock false
        val runtime = runtimes[modelId] ?: return@withLock false
        storage.getInstalledRecord(modelId) ?: return@withLock false
        val dirPath = storage.resolveModelDirPath(modelId) ?: return@withLock false

        // A runtime can let go of its own weights (out of memory), so ask it rather than trusting the list.
        if (modelId in loadedIds && !runtime.isLoaded) unloadLocked(modelId)
        if (modelId in loadedIds) {
            selectedByRole[spec.role] = modelId
            lastUsedMs[modelId] = clockMs()
            _models.value = buildSnapshotLocked()
            return@withLock true
        }

        // Unload conflicting models before allocating new weights to prevent LMK spikes.
        val conflicts = loadedIds.filter { otherId ->
            val otherSpec = catalogById[otherId] ?: return@filter false
            otherId != modelId && (
                (spec.memoryTier == ModelMemoryTier.HEAVY && otherSpec.memoryTier == ModelMemoryTier.HEAVY) ||
                    otherSpec.role == spec.role
                )
        }
        for (conflictId in conflicts) {
            unloadLocked(conflictId)
        }

        val ramBefore = probeMemory()
        val loadStartedMs = clockMs()
        val ok = runCatching { runtime.load(dirPath) }.getOrDefault(false)
        val loadedAt = clockMs()
        if (!ok) {
            errorById[modelId] = "Failed to load ${spec.displayName} runtime."
            _models.value = buildSnapshotLocked()
            return@withLock false
        }

        loadedIds += modelId
        selectedByRole[spec.role] = modelId
        lastUsedMs[modelId] = loadedAt
        errorById.remove(modelId)
        val ramAfter = probeMemory()
        updateStats(modelId) {
            it.copy(
                loadCount = it.loadCount + 1,
                lastLoadDurationMs = loadedAt - loadStartedMs,
                lastLoadRamDeltaBytes = if (ramBefore != null && ramAfter != null) ramAfter - ramBefore else null,
                ramAfterLastLoadBytes = ramAfter,
                loadedAtMs = loadedAt,
                lastUsedAtMs = loadedAt
            )
        }
        scheduleIdleEvictionLocked(modelId)
        _models.value = buildSnapshotLocked()
        true
    }

    override fun beginUse(modelId: String) {
        inUseCounts.merge(modelId, 1, Int::plus)
        markUsed(modelId)
    }

    override fun endUse(modelId: String) {
        inUseCounts.computeIfPresent(modelId) { _, count -> (count - 1).takeIf { it > 0 } }
        markUsed(modelId)
    }

    /** Re-reads [idleTimeoutMs] for every loaded model, e.g. after the user changed **Unload after idle**. */
    suspend fun rescheduleIdleEviction() {
        stateMutex.withLock {
            for (id in loadedIds.toList()) {
                scheduleIdleEvictionLocked(id)
            }
        }
    }

    override suspend fun selectModelForRole(modelId: String): Boolean {
        stateMutex.withLock {
            val spec = catalogById[modelId] ?: return@selectModelForRole false
            storage.getInstalledRecord(modelId) ?: return@selectModelForRole false
            selectedByRole[spec.role] = modelId
            val sameRoleLoaded = loadedIds.filter { otherId ->
                otherId != modelId && catalogById[otherId]?.role == spec.role
            }
            for (otherId in sameRoleLoaded) {
                unloadLocked(otherId)
            }
            _models.value = buildSnapshotLocked()
        }
        return ensureLoaded(modelId)
    }

    override fun selectedModelId(role: ModelRole): String? =
        models.value.firstOrNull { it.role == role && it.isSelectedForRole }?.id

    override suspend fun unloadModel(modelId: String) {
        stateMutex.withLock {
            unloadLocked(modelId)
            _models.value = buildSnapshotLocked()
        }
    }

    override suspend fun unloadHeavyModels() {
        stateMutex.withLock {
            val heavyLoaded = loadedIds.filter { catalogById[it]?.memoryTier == ModelMemoryTier.HEAVY }
            for (id in heavyLoaded) {
                unloadLocked(id)
            }
            _models.value = buildSnapshotLocked()
        }
    }

    override suspend fun unloadAllModels() {
        stateMutex.withLock {
            for (id in loadedIds.toList()) {
                unloadLocked(id)
            }
            _models.value = buildSnapshotLocked()
        }
    }

    override suspend fun onMemoryPressure(level: MemoryPressureLevel) {
        when (level) {
            MemoryPressureLevel.BACKGROUND,
            MemoryPressureLevel.MODERATE -> unloadHeavyModels()
            MemoryPressureLevel.CRITICAL -> unloadAllModels()
        }
    }

    override suspend fun touchModel(modelId: String) {
        stateMutex.withLock {
            if (modelId in loadedIds) {
                lastUsedMs[modelId] = clockMs()
            }
        }
        updateStats(modelId) { it.copy(lastUsedAtMs = clockMs()) }
    }

    override suspend fun refreshCatalog() {
        stateMutex.withLock {
            _models.value = buildSnapshotLocked()
        }
    }

    override fun statusPillLabel(): String = computeStatusPillLabel(models.value)

    suspend fun markTransferStarted(
        modelId: String,
        firstFileName: String,
        totalBytes: Long,
        fileCount: Int
    ) {
        stateMutex.withLock {
            errorById.remove(modelId)
            transferProgressById[modelId] = ModelTransferProgress(
                bytesTransferred = 0L,
                totalBytes = totalBytes,
                currentFileName = firstFileName,
                fileIndex = 1,
                fileCount = fileCount.coerceAtLeast(1)
            )
            _models.value = buildSnapshotLocked()
        }
    }

    suspend fun updateTransferProgress(modelId: String, progress: ModelTransferProgress) {
        stateMutex.withLock {
            transferProgressById[modelId] = progress
            _models.value = buildSnapshotLocked()
        }
    }

    suspend fun markTransferCompleted(modelId: String) {
        stateMutex.withLock {
            transferProgressById.remove(modelId)
            errorById.remove(modelId)
            _models.value = buildSnapshotLocked()
        }
    }

    suspend fun markTransferError(modelId: String, message: String) {
        stateMutex.withLock {
            transferProgressById.remove(modelId)
            errorById[modelId] = message
            _models.value = buildSnapshotLocked()
        }
    }

    suspend fun clearTransferState(modelId: String) {
        stateMutex.withLock {
            transferProgressById.remove(modelId)
            errorById.remove(modelId)
            _models.value = buildSnapshotLocked()
        }
    }

    suspend fun deleteModel(modelId: String): Boolean = stateMutex.withLock {
        if (modelId in loadedIds) {
            unloadLocked(modelId)
        }
        transferProgressById.remove(modelId)
        errorById.remove(modelId)
        val deleted = storage.deleteModel(modelId)
        _models.value = buildSnapshotLocked()
        deleted
    }

    private suspend fun unloadLocked(modelId: String) {
        idleJobs.remove(modelId)?.cancel()
        releaseLocked(modelId)
    }

    /** Unloads without touching [idleJobs]; the idle job itself calls this so it does not cancel its own unload. */
    private suspend fun releaseLocked(modelId: String) {
        lastUsedMs.remove(modelId)
        loadedIds.remove(modelId)
        runCatching { runtimes[modelId]?.unload() }
        updateStats(modelId) { it.copy(loadedAtMs = null) }
    }

    private fun scheduleIdleEvictionLocked(modelId: String) {
        idleJobs.remove(modelId)?.cancel()
        val tier = catalogById[modelId]?.memoryTier ?: return
        if (idleTimeoutMs(tier) <= 0L) return
        idleJobs[modelId] = scope.launch {
            while (currentCoroutineContext().isActive) {
                val wait = stateMutex.withLock {
                    val timeout = idleTimeoutMs(tier)
                    if (modelId !in loadedIds || timeout <= 0L) {
                        idleJobs.remove(modelId)
                        return@launch
                    }
                    val usedAt = lastUsedMs[modelId] ?: clockMs().also { lastUsedMs[modelId] = it }
                    val remaining = timeout - (clockMs() - usedAt)
                    when {
                        remaining > 0L -> remaining
                        isInUse(modelId) || runCatching(evictionHold).getOrDefault(false) ->
                            minOf(timeout, HOLD_RECHECK_MS)
                        else -> {
                            idleJobs.remove(modelId)
                            releaseLocked(modelId)
                            updateStats(modelId) {
                                it.copy(idleUnloadCount = it.idleUnloadCount + 1, lastIdleUnloadAtMs = clockMs())
                            }
                            _models.value = buildSnapshotLocked()
                            return@launch
                        }
                    }
                }
                delayFn(wait)
            }
        }
    }

    private fun isInUse(modelId: String): Boolean = (inUseCounts[modelId] ?: 0) > 0

    private fun markUsed(modelId: String) {
        val now = clockMs()
        lastUsedMs.computeIfPresent(modelId) { _, _ -> now }
        updateStats(modelId) { it.copy(lastUsedAtMs = now, inUse = isInUse(modelId)) }
    }

    private fun probeMemory(): Long? = runCatching(memoryProbe).getOrNull()

    private inline fun updateStats(modelId: String, crossinline change: (ModelLoadStats) -> ModelLoadStats) {
        _loadStats.update { current ->
            current + (modelId to change(current[modelId] ?: ModelLoadStats(modelId)))
        }
    }

    private fun buildSnapshotLocked(): List<LocalModelInfo> {
        val installedById = storage.listInstalledRecords()
        reconcileSelectionsLocked(installedById)
        return catalog.map { spec ->
            val installed = installedById[spec.id]
            val progress = transferProgressById[spec.id]
            val error = errorById[spec.id]
            val isLoaded = spec.id in loadedIds

            val status = when {
                progress != null -> ModelStatus.DOWNLOADING
                isLoaded -> ModelStatus.ACTIVE
                installed != null -> ModelStatus.DOWNLOADED
                error != null -> ModelStatus.ERROR
                else -> ModelStatus.NOT_DOWNLOADED
            }
            val partial = if (installed == null) storage.listPartialArtifacts(spec.id) else emptyList()

            spec.copy(
                status = status,
                installedBytes = installed?.totalBytes ?: 0L,
                verifiedSha256 = installed?.primarySha256,
                installSource = installed?.source ?: ModelInstallSource.NONE,
                transferProgress = progress,
                errorMessage = error,
                partialArtifactNames = partial,
                isSelectedForRole = installed != null && selectedByRole[spec.role] == spec.id
            )
        }
    }

    private fun reconcileSelectionsLocked(installedById: Map<String, io.github.tebben.kist.core.model.InstalledModelRecord>) {
        val iterator = selectedByRole.entries.iterator()
        while (iterator.hasNext()) {
            val (role, modelId) = iterator.next()
            val spec = catalogById[modelId]
            if (spec == null || spec.role != role || modelId !in installedById) {
                iterator.remove()
            }
        }
        for (spec in catalog) {
            if (spec.id in installedById && spec.role !in selectedByRole) {
                selectedByRole[spec.role] = spec.id
            }
        }
    }

    companion object {
        const val DEFAULT_HEAVY_IDLE_TIMEOUT_MS = 120_000L

        /** How soon a model that was due to unload but was busy or held gets checked again. */
        const val HOLD_RECHECK_MS = 30_000L

        fun computeStatusPillLabel(models: List<LocalModelInfo>): String {
            if (models.any { it.status == ModelStatus.DOWNLOADING }) {
                return "LOCAL · DOWNLOADING"
            }
            val activeLlm = models.firstOrNull {
                it.status == ModelStatus.ACTIVE && it.role == ModelRole.LLM_VISION
            }
            if (activeLlm != null) {
                return "LOCAL · ${activeLlm.displayName.uppercase()}"
            }
            val anyActive = models.firstOrNull { it.status == ModelStatus.ACTIVE }
            if (anyActive != null) {
                return "LOCAL · ${anyActive.displayName.uppercase()}"
            }
            if (models.any { it.status == ModelStatus.DOWNLOADED }) {
                return "LOCAL · STANDBY"
            }
            return "LOCAL · FALLBACK"
        }
    }
}
