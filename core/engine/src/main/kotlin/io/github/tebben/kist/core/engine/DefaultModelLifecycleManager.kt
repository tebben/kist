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
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Pure-JVM lifecycle coordinator enforcing Pixel 8 Pro RAM discipline:
 * - Mutual exclusion across [ModelMemoryTier.HEAVY] models (Gemma 4 `E2B` vs `E4B`)
 * - Warm retention for lightweight [ModelMemoryTier.WARM] weights (EmbeddingGemma, PaddleOCR) alongside a heavy VLM
 * - Automatic idle eviction of heavy models after [heavyIdleTimeoutMs]
 * - Explicit memory-pressure trim handling (`BACKGROUND` / `MODERATE` / `CRITICAL`)
 */
class DefaultModelLifecycleManager(
    private val catalog: List<LocalModelInfo> = ModelCatalog.defaultModels,
    private val storage: ModelStorageBackend,
    private val runtimes: Map<String, ManagedModelRuntime>,
    private val scope: CoroutineScope,
    private val heavyIdleTimeoutMs: Long = DEFAULT_HEAVY_IDLE_TIMEOUT_MS,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val delayFn: suspend (Long) -> Unit = { delay(it) },
    initialSelectedByRole: Map<ModelRole, String> = emptyMap()
) : ModelLifecycleManager {

    private val catalogById = catalog.associateBy { it.id }
    private val stateMutex = Mutex()
    private val loadedIds = linkedSetOf<String>()
    private val lastUsedMs = mutableMapOf<String, Long>()
    private val idleJobs = mutableMapOf<String, Job>()
    private val transferProgressById = mutableMapOf<String, ModelTransferProgress>()
    private val errorById = mutableMapOf<String, String>()
    private val selectedByRole = mutableMapOf<ModelRole, String>().apply { putAll(initialSelectedByRole) }

    private val _models = MutableStateFlow(buildSnapshotLocked())
    override val models: StateFlow<List<LocalModelInfo>> = _models.asStateFlow()

    override suspend fun listModels(): List<LocalModelInfo> = models.value

    override suspend fun ensureLoaded(modelId: String): Boolean = stateMutex.withLock {
        val spec = catalogById[modelId] ?: return@withLock false
        val runtime = runtimes[modelId] ?: return@withLock false
        storage.getInstalledRecord(modelId) ?: return@withLock false
        val dirPath = storage.resolveModelDirPath(modelId) ?: return@withLock false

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

        val ok = runCatching { runtime.load(dirPath) }.getOrDefault(false)
        if (!ok) {
            errorById[modelId] = "Failed to load ${spec.displayName} runtime."
            _models.value = buildSnapshotLocked()
            return@withLock false
        }

        loadedIds += modelId
        selectedByRole[spec.role] = modelId
        lastUsedMs[modelId] = clockMs()
        errorById.remove(modelId)
        if (spec.memoryTier == ModelMemoryTier.HEAVY && heavyIdleTimeoutMs > 0L) {
            scheduleIdleEvictionLocked(modelId)
        }
        _models.value = buildSnapshotLocked()
        true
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

    /**
     * Runs [block] with [modelId]'s runtime loaded next to whatever its role has selected, without changing the
     * selection or unloading the selected model (the Kist Dev search compare, ADR 0016). Only for
     * [ModelMemoryTier.WARM] models. A runtime that was not loaded before is unloaded again afterwards.
     * Returns `null` when the model is not installed or fails to load.
     */
    suspend fun <T> withSideLoaded(modelId: String, block: suspend () -> T): T? {
        val runtime = runtimes[modelId] ?: return null
        val loadedHere = stateMutex.withLock {
            val spec = catalogById[modelId] ?: return null
            if (spec.memoryTier != ModelMemoryTier.WARM) return null
            if (modelId in loadedIds) return@withLock false
            val dirPath = storage.resolveModelDirPath(modelId) ?: return null
            if (!runCatching { runtime.load(dirPath) }.getOrDefault(false)) return null
            true
        }
        return try {
            block()
        } finally {
            if (loadedHere) {
                stateMutex.withLock {
                    // Selected and loaded through ensureLoaded meanwhile: it is the role's model now, keep it.
                    if (modelId !in loadedIds) runCatching { runtime.unload() }
                }
            }
        }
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
        lastUsedMs.remove(modelId)
        loadedIds.remove(modelId)
        runCatching { runtimes[modelId]?.unload() }
    }

    private fun scheduleIdleEvictionLocked(modelId: String) {
        idleJobs.remove(modelId)?.cancel()
        idleJobs[modelId] = scope.launch {
            while (currentCoroutineContext().isActive) {
                val remaining = stateMutex.withLock {
                    if (modelId !in loadedIds) {
                        null
                    } else {
                        val usedAt = lastUsedMs[modelId]
                        if (usedAt == null) null else heavyIdleTimeoutMs - (clockMs() - usedAt)
                    }
                } ?: return@launch

                if (remaining <= 0L) {
                    val didUnload = stateMutex.withLock {
                        val usedAt = lastUsedMs[modelId] ?: return@withLock false
                        if (modelId in loadedIds && (clockMs() - usedAt) >= heavyIdleTimeoutMs) {
                            unloadLocked(modelId)
                            _models.value = buildSnapshotLocked()
                            true
                        } else {
                            false
                        }
                    }
                    if (didUnload) return@launch
                } else {
                    delayFn(remaining)
                }
            }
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
