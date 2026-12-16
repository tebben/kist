package io.github.tebben.kist.core.data

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import io.github.tebben.kist.core.engine.GeocodePacing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Implemented by `KistApplication` so the place workers reach the repository, geocoder and settings. */
interface PlaceServicesProvider {
    fun provideRepository(): KistRepository
    fun provideGeocoder(): PlatformGeocoder
    fun provideLocationSettings(): LocationSettings
}

/**
 * Local place resolution: known places and offline town names for new, migrated, or re-zoned memories, then
 * a targeted re-embed of the ones whose searchable place changed. No network.
 */
class PlaceResolveWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val provider = applicationContext as? PlaceServicesProvider ?: return Result.failure()
        return try {
            provider.provideRepository().resolvePlaces(inputData.getBoolean(KEY_RECHECK, false))
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            Result.retry()
        }
    }

    companion object {
        private const val UNIQUE_WORK_NAME = "kist-place-resolve"
        private const val KEY_RECHECK = "recheck_known_places"

        /** [recheckKnownPlaces] after a known place changed; otherwise only unresolved memories are visited. */
        fun enqueue(context: Context, recheckKnownPlaces: Boolean = false) {
            val request = OneTimeWorkRequestBuilder<PlaceResolveWorker>()
                .setInputData(workDataOf(KEY_RECHECK to recheckKnownPlaces))
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_WORK_NAME,
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                request
            )
        }
    }
}

/**
 * Opt-in street names from the Android Geocoder, one memory at a time and slowly: at most one request per
 * [MIN_INTERVAL_MS], doubling pauses on errors, and WorkManager backoff after repeated failures. Every answer is
 * stored as it arrives, so a cancelled or killed run resumes where it stopped. Only coordinates are sent.
 *
 * Runs for the **Name places** backfill ([enqueueBackfill]) and for single new captures ([enqueueNew]).
 */
class GeocodeWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val provider = applicationContext as? PlaceServicesProvider ?: return Result.failure()
        val settings = provider.provideLocationSettings()
        val geocoder = provider.provideGeocoder()
        // Respect the opt-in at every step: turning it off stops the run.
        if (!settings.current.geocoderEnabled || !geocoder.isAvailable) return Result.success()
        val repository = provider.provideRepository()
        repository.resolvePlaces()
        val onlyIds = inputData.getLongArray(KEY_IDS)?.toSet()
        val todo = repository.geocodeCandidates().filter { onlyIds == null || it.first in onlyIds }
        var done = 0
        var failures = 0
        setProgress(workDataOf(KEY_DONE to 0, KEY_TOTAL to todo.size))
        for ((memoryId, location) in todo) {
            if (!settings.current.geocoderEnabled) return Result.success()
            while (true) {
                try {
                    // Only the two numbers leave the phone.
                    val label = geocoder.streetLabel(location.latitude, location.longitude)
                    repository.storeGeocodedLabel(memoryId, label)
                    failures = 0
                    break
                } catch (e: CancellationException) {
                    throw e
                } catch (_: IOException) {
                    failures++
                    if (failures >= MAX_CONSECUTIVE_FAILURES) return Result.retry()
                    delay(GeocodePacing.backoffMs(failures))
                } catch (_: IllegalArgumentException) {
                    repository.storeGeocodedLabel(memoryId, null)
                    break
                }
            }
            done++
            setProgress(workDataOf(KEY_DONE to done, KEY_TOTAL to todo.size))
            delay(GeocodePacing.MIN_INTERVAL_MS)
        }
        return Result.success()
    }

    /** Backfill progress for Local Engine. */
    data class Progress(val running: Boolean, val done: Int, val total: Int)

    companion object {
        const val BACKFILL_WORK_NAME = "kist-geocode-backfill"
        private const val NEW_WORK_NAME = "kist-geocode-new"
        private const val KEY_IDS = "memory_ids"
        private const val KEY_DONE = "done"
        private const val KEY_TOTAL = "total"
        private const val MAX_CONSECUTIVE_FAILURES = 6

        private val networkConstraint = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        fun enqueueBackfill(context: Context) {
            val request = OneTimeWorkRequestBuilder<GeocodeWorker>()
                .setConstraints(networkConstraint)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(BACKFILL_WORK_NAME, ExistingWorkPolicy.KEEP, request)
        }

        fun cancelBackfill(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(BACKFILL_WORK_NAME)
        }

        /** Names freshly captured memories when the opt-in is on; skips anything inside a known place. */
        fun enqueueNew(context: Context, memoryIds: List<Long>) {
            if (memoryIds.isEmpty()) return
            val request = OneTimeWorkRequestBuilder<GeocodeWorker>()
                .setConstraints(networkConstraint)
                .setInputData(workDataOf(KEY_IDS to memoryIds.toLongArray()))
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(NEW_WORK_NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
        }

        fun backfillProgress(context: Context): Flow<Progress> =
            WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(BACKFILL_WORK_NAME).map { infos ->
                val info = infos.lastOrNull { !it.state.isFinished }
                if (info == null) {
                    Progress(running = false, done = 0, total = 0)
                } else {
                    Progress(
                        running = info.state == WorkInfo.State.RUNNING || info.state == WorkInfo.State.ENQUEUED ||
                            info.state == WorkInfo.State.BLOCKED,
                        done = info.progress.getInt(KEY_DONE, 0),
                        total = info.progress.getInt(KEY_TOTAL, 0)
                    )
                }
            }
    }
}
