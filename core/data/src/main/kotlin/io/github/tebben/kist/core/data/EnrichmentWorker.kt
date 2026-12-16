package io.github.tebben.kist.core.data

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters

/** Implemented by `KistApplication` so background workers avoid reflection/Hilt wiring. */
interface KistRepositoryProvider {
    fun provideRepository(): KistRepository
}

/** Background worker enriching `PENDING` raw memories without blocking capture UI. */
class EnrichmentWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val provider = applicationContext as? KistRepositoryProvider ?: return Result.failure()
        return runCatching {
            provider.provideRepository().enrichPendingMemories()
            Result.success()
        }.getOrElse { Result.retry() }
    }

    companion object {
        private const val UNIQUE_WORK_NAME = "kist-enrichment-queue"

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
