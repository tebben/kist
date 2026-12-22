package io.github.tebben.kist

import android.app.Application
import io.github.tebben.kist.core.data.EnrichmentQueue
import io.github.tebben.kist.core.data.FolderBackupManager
import io.github.tebben.kist.core.data.FolderBackupProvider
import io.github.tebben.kist.core.data.FolderBackupWorker
import io.github.tebben.kist.core.data.KistRepository
import io.github.tebben.kist.core.data.KistRepositoryProvider
import io.github.tebben.kist.core.data.LocationSettings
import io.github.tebben.kist.core.data.PlaceResolveWorker
import io.github.tebben.kist.core.data.PlaceServicesProvider
import io.github.tebben.kist.core.data.PlatformGeocoder
import io.github.tebben.kist.diagnostics.CrashLog

/** Application entry holding the single app-scoped [KistContainer]. Open so JVM screenshot tests can set up WorkManager first. */
open class KistApplication : Application(), KistRepositoryProvider, PlaceServicesProvider, FolderBackupProvider {

    lateinit var container: KistContainer
        private set

    override fun onCreate() {
        super.onCreate()
        // First, so a crash while the container starts (database upgrade, settings) is saved too.
        CrashLog.install(this)
        container = KistContainer(this)
        // Names new, migrated and imported locations offline; a no-op once everything is resolved.
        PlaceResolveWorker.enqueue(this)
        // Android drops the schedule in some cases (cleared work, a restored phone); keeps the one that is there.
        if (container.folderBackupStore.status.value?.automatic == true) FolderBackupWorker.schedule(this)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (::container.isInitialized) {
            container.onTrimMemory(level)
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        if (::container.isInitialized) {
            container.onLowMemory()
        }
    }

    override fun provideRepository(): KistRepository = container.repository

    override fun provideEnrichmentQueue(): EnrichmentQueue = container.enrichmentQueue

    override fun provideGeocoder(): PlatformGeocoder = container.geocoder

    override fun provideFolderBackupManager(): FolderBackupManager = container.folderBackupManager

    override fun provideLocationSettings(): LocationSettings = container.locationSettings
}
