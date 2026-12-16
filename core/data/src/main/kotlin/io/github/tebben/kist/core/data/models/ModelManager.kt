package io.github.tebben.kist.core.data.models

import android.content.Context
import android.net.Uri
import io.github.tebben.kist.core.engine.DefaultModelLifecycleManager
import io.github.tebben.kist.core.engine.ModelCatalog
import io.github.tebben.kist.core.model.LocalModelInfo
import io.github.tebben.kist.core.model.MemoryPressureLevel
import io.github.tebben.kist.core.model.ModelRole
import io.github.tebben.kist.core.model.ModelStatus
import io.github.tebben.kist.core.model.ModelTransferFailure
import io.github.tebben.kist.core.model.ModelTransferResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * Coordinates Android storage, Hugging Face downloads, SAF sideload imports,
 * optional HF access token persistence, and [DefaultModelLifecycleManager] state.
 */
class ModelManager(
    context: Context,
    private val fileStore: ModelFileStore,
    private val downloader: HuggingFaceModelDownloader,
    private val lifecycleManager: DefaultModelLifecycleManager,
    private val scope: CoroutineScope
) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val activeTransfers = ConcurrentHashMap<String, Job>()
    private val autoLoadSuppressed = ConcurrentHashMap.newKeySet<String>()

    val models: StateFlow<List<LocalModelInfo>> = lifecycleManager.models

    private val _installedModelsBytes = MutableStateFlow(fileStore.totalInstalledModelBytes())
    val installedModelsBytes: StateFlow<Long> = _installedModelsBytes.asStateFlow()

    private val _hasHfToken = MutableStateFlow(!readHfToken().isNullOrBlank())
    val hasHfToken: StateFlow<Boolean> = _hasHfToken.asStateFlow()

    fun startDownload(modelId: String) {
        val model = ModelCatalog.findById(modelId) ?: return
        if (activeTransfers[modelId]?.isActive == true) return

        val job = scope.launch {
            try {
                val firstFile = model.artifacts.firstOrNull()?.localFileName ?: model.displayName
                lifecycleManager.markTransferStarted(
                    modelId = modelId,
                    firstFileName = firstFile,
                    totalBytes = model.artifacts.sumOf { it.expectedBytes },
                    fileCount = model.artifacts.size
                )
                val result = downloader.downloadModel(model, readHfToken()) { progress ->
                    lifecycleManager.updateTransferProgress(modelId, progress)
                }
                handleTransferResult(modelId, result)
            } catch (_: CancellationException) {
                withContext(NonCancellable) {
                    lifecycleManager.clearTransferState(modelId)
                }
            } finally {
                activeTransfers.remove(modelId)
                refreshDiskUsage()
            }
        }
        activeTransfers[modelId] = job
    }

    fun startSafImport(modelId: String, uris: List<Uri>) {
        if (uris.isEmpty()) return
        val model = ModelCatalog.findById(modelId) ?: return
        if (activeTransfers[modelId]?.isActive == true) return

        val job = scope.launch {
            try {
                val firstFile = model.artifacts.firstOrNull()?.localFileName ?: model.displayName
                lifecycleManager.markTransferStarted(
                    modelId = modelId,
                    firstFileName = firstFile,
                    totalBytes = model.sizeBytes,
                    fileCount = uris.size
                )
                val result = fileStore.importFromUris(model, uris) { progress ->
                    lifecycleManager.updateTransferProgress(modelId, progress)
                }
                handleTransferResult(modelId, result)
            } catch (_: CancellationException) {
                withContext(NonCancellable) {
                    lifecycleManager.clearTransferState(modelId)
                }
            } finally {
                activeTransfers.remove(modelId)
                refreshDiskUsage()
            }
        }
        activeTransfers[modelId] = job
    }

    fun cancelTransfer(modelId: String) {
        activeTransfers.remove(modelId)?.cancel()
        scope.launch {
            lifecycleManager.clearTransferState(modelId)
            refreshDiskUsage()
        }
    }

    suspend fun loadModel(modelId: String): Boolean {
        autoLoadSuppressed.remove(modelId)
        val ok = lifecycleManager.ensureLoaded(modelId)
        persistSelections()
        return ok
    }

    suspend fun selectModel(modelId: String): Boolean {
        autoLoadSuppressed.remove(modelId)
        val ok = lifecycleManager.selectModelForRole(modelId)
        persistSelections()
        return ok
    }

    suspend fun ensureAutoLoaded(modelId: String): Boolean {
        if (modelId in autoLoadSuppressed) return false
        return lifecycleManager.ensureLoaded(modelId)
    }

    /**
     * True when [ensureAutoLoaded] is expected to succeed for [modelId]: weights installed, not unloaded
     * by the user, and no recorded load failure. Cheap and non-loading, safe to call from UI stats.
     */
    fun canAutoLoad(modelId: String): Boolean {
        if (modelId in autoLoadSuppressed) return false
        val info = models.value.firstOrNull { it.id == modelId } ?: return false
        return when (info.status) {
            ModelStatus.ACTIVE -> true
            ModelStatus.DOWNLOADED -> info.errorMessage == null
            else -> false
        }
    }

    suspend fun unloadModel(modelId: String) {
        autoLoadSuppressed.add(modelId)
        lifecycleManager.unloadModel(modelId)
    }

    suspend fun unloadHeavyModels() = lifecycleManager.unloadHeavyModels()

    suspend fun deleteModel(modelId: String) {
        autoLoadSuppressed.remove(modelId)
        activeTransfers.remove(modelId)?.cancel()
        lifecycleManager.deleteModel(modelId)
        persistSelections()
        refreshDiskUsage()
    }

    suspend fun onMemoryPressure(level: MemoryPressureLevel) =
        lifecycleManager.onMemoryPressure(level)

    fun saveHfToken(token: String) {
        val cleaned = token.trim()
        if (cleaned.isEmpty()) {
            clearHfToken()
            return
        }
        prefs.edit().putString(KEY_HF_TOKEN, cleaned).apply()
        _hasHfToken.value = true
    }

    fun clearHfToken() {
        prefs.edit().remove(KEY_HF_TOKEN).apply()
        _hasHfToken.value = false
    }

    private suspend fun handleTransferResult(modelId: String, result: ModelTransferResult) {
        when (result) {
            is ModelTransferResult.Success -> {
                autoLoadSuppressed.remove(modelId)
                lifecycleManager.markTransferCompleted(modelId)
                persistSelections()
            }
            is ModelTransferResult.PartialImport -> lifecycleManager.clearTransferState(modelId)
            is ModelTransferResult.Failure -> {
                if (result.failure is ModelTransferFailure.Cancelled) {
                    lifecycleManager.clearTransferState(modelId)
                } else {
                    lifecycleManager.markTransferError(modelId, result.failure.userMessage)
                }
            }
        }
    }

    private fun refreshDiskUsage() {
        _installedModelsBytes.value = fileStore.totalInstalledModelBytes()
    }

    private fun readHfToken(): String? = prefs.getString(KEY_HF_TOKEN, null)

    private fun persistSelections() {
        val editor = prefs.edit()
        for (role in ModelRole.entries) {
            val selectedId = lifecycleManager.selectedModelId(role)
            val key = "$KEY_SELECTED_ROLE_PREFIX${role.name}"
            if (selectedId != null) {
                editor.putString(key, selectedId)
            } else {
                editor.remove(key)
            }
        }
        editor.apply()
    }

    companion object {
        private const val PREFS_NAME = "kist_model_prefs"
        private const val KEY_HF_TOKEN = "hf_access_token"
        private const val KEY_SELECTED_ROLE_PREFIX = "selected_role_"

        fun readSavedSelections(context: Context): Map<ModelRole, String> {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            return buildMap {
                for (role in ModelRole.entries) {
                    val id = prefs.getString("$KEY_SELECTED_ROLE_PREFIX${role.name}", null)
                    if (!id.isNullOrBlank()) put(role, id)
                }
            }
        }
    }
}
