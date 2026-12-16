package io.github.tebben.kist.core.data

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.tebben.kist.core.engine.EnrichmentQueuePolicy
import io.github.tebben.kist.core.engine.HeavyPassAction
import kotlinx.coroutines.CancellationException

/** Implemented by `KistApplication` so background workers avoid reflection/Hilt wiring. */
interface KistRepositoryProvider {
    fun provideRepository(): KistRepository
    fun provideEnrichmentQueue(): EnrichmentQueue
}

/**
 * Background fast pass (OCR + embeddings + FTS) over `PENDING` raw memories, so capture never waits on
 * inference. The heavy LLM pass then runs inline or is deferred per the user's [EnrichmentQueue] mode.
 */
class EnrichmentWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val provider = applicationContext as? KistRepositoryProvider ?: return Result.failure()
        return try {
            val indexedIds = provider.provideRepository().enrichPendingMemories(runLlm = false)
            if (indexedIds.isNotEmpty()) provider.provideEnrichmentQueue().afterBackgroundFastPass(indexedIds)
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            Result.retry()
        }
    }

    companion object {
        internal const val UNIQUE_WORK_NAME = "kist-enrichment-queue"

        fun enqueue(context: Context) {
            val request = OneTimeWorkRequestBuilder<EnrichmentWorker>().build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_WORK_NAME,
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                request
            )
        }
    }
}

/**
 * Background heavy pass: local LLM/VLM caption, summary, tags, and Space routing over the whole backlog.
 * When scheduled for charging + idle, WorkManager stops it as soon as the phone is unplugged or woken and
 * re-runs it the next time both constraints hold; already-enriched memories are skipped.
 */
class HeavyEnrichmentWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val provider = applicationContext as? KistRepositoryProvider ?: return Result.failure()
        // Idle-mode jobs may not use retry/backoff; a failed pass simply waits for the next capture/toggle.
        // Cancellation (charger unplugged / device woken) propagates so WorkManager re-runs the job later.
        try {
            provider.provideRepository().enrichPendingLlmMemories()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Swallowed: memories stay in the AI backlog for the next pass or manual Enrich pending.
        }
        return Result.success()
    }

    companion object {
        const val UNIQUE_WORK_NAME = "kist-heavy-enrichment"

        /**
         * Enqueues a run for [HeavyPassAction.SCHEDULE_NOW] or `SCHEDULE_CHARGING_IDLE`. [replace] swaps the
         * constraints of a queued run (mode change); otherwise an existing queued or running pass is kept,
         * since every pass sweeps the whole backlog, including memories captured while it runs.
         */
        fun schedule(context: Context, action: HeavyPassAction, replace: Boolean) {
            val spec = EnrichmentQueuePolicy.constraintsFor(action)
            val constraints = Constraints.Builder()
                .setRequiresCharging(spec.requiresCharging)
                .setRequiresDeviceIdle(spec.requiresDeviceIdle)
                .setRequiresBatteryNotLow(spec.requiresBatteryNotLow)
                .build()
            val request = OneTimeWorkRequestBuilder<HeavyEnrichmentWorker>()
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_WORK_NAME,
                if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
                request
            )
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_WORK_NAME)
        }
    }
}
