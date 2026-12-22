package io.github.tebben.kist.core.data

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Implemented by `KistApplication` so the worker reaches the backup manager. */
interface FolderBackupProvider {
    fun provideFolderBackupManager(): FolderBackupManager
}

/**
 * The automatic backup, once a day while charging. Android stops a worker after about ten minutes and runs it again
 * later; the files written so far stay, so a long run ends in pieces.
 */
class FolderBackupWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val provider = applicationContext as? FolderBackupProvider ?: return Result.failure()
        val manager = provider.provideFolderBackupManager()
        // Turned off just as the run began.
        if (!manager.isOn) return Result.success()
        return try {
            manager.run()
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (_: IOException) {
            retry()
        } catch (_: Exception) {
            Result.failure()
        }
    }

    /** A full disk or a drive that is away may pass; after a few tries it waits for the next day. */
    private fun retry(): Result = if (runAttemptCount < MAX_RETRIES) Result.retry() else Result.failure()

    companion object {
        const val UNIQUE_WORK_NAME = "kist-folder-backup"
        private const val MAX_RETRIES = 3

        /** Keeps a schedule that is already there. The first run is a day away; turning the backup on makes one itself. */
        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<FolderBackupWorker>(1, TimeUnit.DAYS)
                .setInitialDelay(1, TimeUnit.DAYS)
                .setConstraints(Constraints.Builder().setRequiresCharging(true).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(UNIQUE_WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_WORK_NAME)
        }
    }
}
