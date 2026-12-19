package io.github.tebben.kist.core.data

import android.content.Context
import androidx.work.WorkInfo
import androidx.work.WorkManager
import io.github.tebben.kist.core.engine.EnrichmentQueuePolicy
import io.github.tebben.kist.core.engine.HeavyEnrichmentMode
import io.github.tebben.kist.core.engine.HeavyPassAction
import io.github.tebben.kist.core.engine.HeavyQueueState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Enrichment queue controls (roadmap 3.4): decides whether the heavy local LLM/VLM pass runs right after
 * capture or waits for charging + idle in `WorkManager`, persists the user's choice, and offers a manual
 * **Enrich pending** trigger. The fast OCR/embedding pass is never deferred.
 */
class EnrichmentQueue(
    context: Context,
    private val repository: KistRepository,
    private val isLlmAvailable: () -> Boolean,
    private val scope: CoroutineScope
) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _mode = MutableStateFlow(readMode())
    val mode: StateFlow<HeavyEnrichmentMode> = _mode.asStateFlow()

    private val _isEnrichingNow = MutableStateFlow(false)

    /** True while a manual **Enrich pending** run is in progress. */
    val isEnrichingNow: StateFlow<Boolean> = _isEnrichingNow.asStateFlow()

    val heavyQueueState: Flow<HeavyQueueState> =
        WorkManager.getInstance(appContext)
            .getWorkInfosForUniqueWorkFlow(HeavyEnrichmentWorker.UNIQUE_WORK_NAME)
            .map { infos -> infos.firstOrNull { !it.state.isFinished }?.toQueueState() ?: HeavyQueueState.IDLE }

    /**
     * True while ingest still has work: the background fast pass or heavy pass is running, or a manual
     * **Enrich pending** run is. Idle model eviction waits for this to turn false, so a batch of photo uploads
     * never reloads a model between items.
     */
    val isWorking: Flow<Boolean> = combine(
        runningFlow(EnrichmentWorker.UNIQUE_WORK_NAME),
        runningFlow(HeavyEnrichmentWorker.UNIQUE_WORK_NAME),
        _isEnrichingNow
    ) { fastPass, heavyPass, manual -> fastPass || heavyPass || manual }

    private fun runningFlow(uniqueWorkName: String): Flow<Boolean> =
        WorkManager.getInstance(appContext)
            .getWorkInfosForUniqueWorkFlow(uniqueWorkName)
            .map { infos -> infos.any { it.state == WorkInfo.State.RUNNING } }

    fun setMode(newMode: HeavyEnrichmentMode) {
        if (newMode == _mode.value) return
        prefs.edit().putString(KEY_HEAVY_MODE, newMode.name).apply()
        _mode.value = newMode
        scope.launch {
            val pending = repository.getVaultStats().pendingLlmEnrichmentCount
            apply(EnrichmentQueuePolicy.onModeChanged(newMode, isLlmAvailable(), pending), ids = emptyList(), replace = true)
        }
    }

    /**
     * Foreground follow-up after capture/edit of [memoryId] (fast pass already done). Runs the heavy pass
     * inline or defers it. Returns `true` when the memory was AI-enriched now.
     */
    suspend fun afterFastPass(memoryId: Long): Boolean =
        apply(EnrichmentQueuePolicy.afterFastPass(_mode.value, isLlmAvailable()), listOf(memoryId), replace = false) > 0

    /** Called by [EnrichmentWorker] once its background fast pass has indexed [ids]. */
    suspend fun afterBackgroundFastPass(ids: List<Long>) {
        apply(EnrichmentQueuePolicy.afterFastPass(_mode.value, isLlmAvailable()), ids, replace = false)
    }

    /**
     * Manual **Enrich pending**: runs the fast pass on unindexed captures and the heavy pass on the whole AI
     * backlog now, ignoring the charging/idle restriction. Runs in the app scope so closing the sheet does
     * not cancel it; observe [isEnrichingNow] for completion.
     */
    fun enrichPendingNow() {
        if (_isEnrichingNow.value) return
        _isEnrichingNow.value = true
        scope.launch {
            try {
                repository.enrichPendingMemories(runLlm = false)
                repository.enrichPendingLlmMemories()
                // The backlog is cleared; a parked charging/idle run would only find leftovers.
                HeavyEnrichmentWorker.cancel(appContext)
            } finally {
                _isEnrichingNow.value = false
            }
        }
    }

    private suspend fun apply(action: HeavyPassAction, ids: List<Long>, replace: Boolean): Int {
        when (action) {
            HeavyPassAction.RUN_INLINE -> return repository.enrichWithLlm(ids)
            HeavyPassAction.SCHEDULE_NOW,
            HeavyPassAction.SCHEDULE_CHARGING_IDLE -> HeavyEnrichmentWorker.schedule(appContext, action, replace)
            HeavyPassAction.CANCEL_QUEUED -> HeavyEnrichmentWorker.cancel(appContext)
            HeavyPassAction.NONE -> Unit
        }
        return 0
    }

    private fun readMode(): HeavyEnrichmentMode =
        prefs.getString(KEY_HEAVY_MODE, null)
            ?.let { name -> HeavyEnrichmentMode.entries.firstOrNull { it.name == name } }
            ?: HeavyEnrichmentMode.IMMEDIATE

    private fun WorkInfo.toQueueState(): HeavyQueueState = when {
        state == WorkInfo.State.RUNNING -> HeavyQueueState.RUNNING
        constraints.requiresCharging() -> HeavyQueueState.WAITING_FOR_CHARGING_IDLE
        else -> HeavyQueueState.QUEUED
    }

    companion object {
        const val PREFS_NAME = "kist_enrichment_queue"
        const val KEY_HEAVY_MODE = "heavy_enrichment_mode"
    }
}
