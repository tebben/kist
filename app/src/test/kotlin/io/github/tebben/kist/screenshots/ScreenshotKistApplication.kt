package io.github.tebben.kist.screenshots

import androidx.work.testing.WorkManagerTestInitHelper
import io.github.tebben.kist.KistApplication

/**
 * Robolectric does not run `androidx.startup`, so WorkManager must be initialised before [KistApplication]
 * builds its container (EnrichmentQueue grabs WorkManager eagerly).
 */
class ScreenshotKistApplication : KistApplication() {
    override fun onCreate() {
        WorkManagerTestInitHelper.initializeTestWorkManager(this)
        super.onCreate()
    }
}
