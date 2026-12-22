package io.github.tebben.kist.core.data

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import io.github.tebben.kist.core.data.drive.DriveFull
import io.github.tebben.kist.core.data.drive.DriveSignedOut
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Implemented by `KistApplication` so the worker reaches the backup manager. */
interface FolderBackupProvider {
    fun provideFolderBackupManager(): FolderBackupManager
}

/**
 * One run of the backup: the automatic one, once a day on Wi-Fi while charging, or one the user asked for, which goes
 * on when they leave Kist. Android stops a worker after about ten minutes and runs it again later; the files written
 * so far stay, so a long run ends in pieces.
 */
class FolderBackupWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val provider = applicationContext as? FolderBackupProvider ?: return Result.failure()
        val manager = provider.provideFolderBackupManager()
        val byHand = inputData.getBoolean(KEY_BY_HAND, false)
        // Turned off or disconnected just as the run began.
        val status = manager.status.value
        if (status == null || !byHand && !status.automatic) return Result.success()
        return try {
            manager.run(byHand)
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            // Only the user can solve these two; anything else may pass. After a few tries it waits for the next day.
            val hopeless = e is DriveSignedOut || e is DriveFull
            if (!hopeless && runAttemptCount < MAX_RETRIES) Result.retry() else Result.failure()
        } catch (_: Exception) {
            Result.failure()
        }
    }

    companion object {
        const val DAILY_WORK_NAME = "kist-folder-backup"
        const val BY_HAND_WORK_NAME = "kist-folder-backup-by-hand"
        private const val KEY_BY_HAND = "by_hand"
        private const val MAX_RETRIES = 3

        /** Keeps a schedule that is already there. */
        fun schedule(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiresCharging(true)
                .setRequiredNetworkType(NetworkType.UNMETERED)
                .build()
            val request = PeriodicWorkRequestBuilder<FolderBackupWorker>(1, TimeUnit.DAYS)
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(DAILY_WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }

        fun unschedule(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(DAILY_WORK_NAME)
        }

        /** "Back up now": on any network, because the user asked for it. */
        fun runNow(context: Context) {
            val request = OneTimeWorkRequestBuilder<FolderBackupWorker>()
                .setInputData(workDataOf(KEY_BY_HAND to true))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(BY_HAND_WORK_NAME, ExistingWorkPolicy.KEEP, request)
        }

        /** True while a run by hand waits for internet or for another try. */
        fun isWaiting(context: Context): Flow<Boolean> =
            WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(BY_HAND_WORK_NAME)
                .map { infos -> infos.any { it.state == WorkInfo.State.ENQUEUED } }

        fun cancelAll(context: Context) {
            unschedule(context)
            WorkManager.getInstance(context).cancelUniqueWork(BY_HAND_WORK_NAME)
        }
    }
}
