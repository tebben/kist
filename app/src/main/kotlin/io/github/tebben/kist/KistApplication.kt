package io.github.tebben.kist

import android.app.Application
import io.github.tebben.kist.core.data.EnrichmentQueue
import io.github.tebben.kist.core.data.KistRepository
import io.github.tebben.kist.core.data.KistRepositoryProvider
import io.github.tebben.kist.core.data.LocationSettings
import io.github.tebben.kist.core.data.PlaceResolveWorker
import io.github.tebben.kist.core.data.PlaceServicesProvider
import io.github.tebben.kist.core.data.PlatformGeocoder
import io.github.tebben.kist.diagnostics.CrashLog

/** Application entry holding the single app-scoped [KistContainer]. Open so JVM screenshot tests can set up WorkManager first. */
open class KistApplication : Application(), KistRepositoryProvider, PlaceServicesProvider {

    lateinit var container: KistContainer
        private set

    override fun onCreate() {
        super.onCreate()
        // First, so a crash while the container starts (database upgrade, settings) is saved too.
        CrashLog.install(this)
        container = KistContainer(this)
        // Names new, migrated and imported locations offline; a no-op once everything is resolved.
        PlaceResolveWorker.enqueue(this)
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

    override fun provideLocationSettings(): LocationSettings = container.locationSettings
}
