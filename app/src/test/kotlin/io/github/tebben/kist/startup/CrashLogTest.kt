package io.github.tebben.kist.startup

import io.github.tebben.kist.diagnostics.CrashLog
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = io.github.tebben.kist.screenshots.ScreenshotKistApplication::class)
class CrashLogTest {
    @Test
    fun `report holds the app version and the stack trace`() {
        val text = CrashLog.report(Thread.currentThread(), IllegalStateException("boom"))
        assertTrue(text, text.contains("io.github.tebben.kist"))
        assertTrue(text, text.contains("java.lang.IllegalStateException: boom"))
        assertTrue(text, text.contains("at io.github.tebben.kist.startup.CrashLogTest"))
    }
}
