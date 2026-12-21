package io.github.tebben.kist.screenshots

import android.graphics.Bitmap
import androidx.work.testing.WorkManagerTestInitHelper
import io.github.tebben.kist.KistApplication
import io.github.tebben.kist.core.data.MediaStoreManager
import io.github.tebben.kist.core.model.KistClock
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicInteger

/**
 * Robolectric does not run `androidx.startup`, so WorkManager must be initialised before [KistApplication]
 * builds its container (EnrichmentQueue grabs WorkManager eagerly).
 *
 * The wall clock and media file names are pinned so every run renders the same pixels: CI compares a PR's
 * screenshots against its base branch, and a stray "21:36" or random file suffix would show up as a change.
 */
class ScreenshotKistApplication : KistApplication() {
    override fun onCreate() {
        KistClock.use(Clock.fixed(Instant.parse(SCREENSHOT_NOW), ZoneId.of("Europe/Amsterdam")))
        val files = AtomicInteger()
        MediaStoreManager.newFileSuffix = { "%06d".format(files.incrementAndGet()) }
        WorkManagerTestInitHelper.initializeTestWorkManager(this)
        // Load native graphics on the main thread first: when a pool thread (thumbnail decode, demo
        // seeding) makes the first JNI lookup it cannot resolve java.nio classes and aborts the JVM.
        Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).apply {
            copyPixelsToBuffer(java.nio.ByteBuffer.allocate(4))
            compress(Bitmap.CompressFormat.JPEG, 80, java.io.ByteArrayOutputStream())
            recycle()
        }
        super.onCreate()
    }

    companion object {
        /** 2026-12-16 10:30 in Amsterdam. */
        const val SCREENSHOT_NOW = "2026-12-16T09:30:00Z"
    }
}

/** Robolectric qualifiers for the reference phone. */
internal const val PIXEL_7_PRO = "w484dp-h1049dp-normal-long-notround-any-xxhdpi-keyshidden-nonav"
