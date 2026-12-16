package io.github.tebben.kist

import android.app.Application
import io.github.tebben.kist.core.data.EnrichmentQueue
import io.github.tebben.kist.core.data.KistRepository
import io.github.tebben.kist.core.data.KistRepositoryProvider

/** Application entry holding the single app-scoped [KistContainer]. Open so JVM screenshot tests can set up WorkManager first. */
open class KistApplication : Application(), KistRepositoryProvider {

    lateinit var container: KistContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = KistContainer(this)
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
}
