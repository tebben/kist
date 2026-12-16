package io.github.tebben.kist.lock

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.tebben.kist.screenshots.ScreenshotKistApplication
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = ScreenshotKistApplication::class)
class AppLockTest {

    private var now = 0L
    private var secure = true
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(TEST_PREFS, Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun lock(defaultEnabled: Boolean = true) = AppLock(
        prefs = context.getSharedPreferences(TEST_PREFS, Context.MODE_PRIVATE),
        defaultEnabled = defaultEnabled,
        isDeviceSecure = { secure },
        clock = { now }
    )

    @Test
    fun `release default starts locked and prompts once`() {
        val lock = lock()
        assertTrue(lock.isLocked)
        assertTrue(lock.consumeAutoPrompt())
        assertFalse(lock.consumeAutoPrompt())
    }

    @Test
    fun `debug default starts unlocked`() {
        val lock = lock(defaultEnabled = false)
        assertFalse(lock.isLocked)
        assertFalse(lock.consumeAutoPrompt())
    }

    @Test
    fun `no screen lock on the phone never locks the user out`() {
        secure = false
        val lock = lock()
        assertFalse(lock.isLocked)
        lock.onBackgrounded()
        lock.onForegrounded()
        assertFalse(lock.isLocked)
    }

    @Test
    fun `success unlocks, leaving relocks immediately by default`() {
        val lock = lock()
        lock.onAuthStarted()
        lock.onAuthResult(AuthResult.Success)
        assertFalse(lock.isLocked)
        lock.onBackgrounded()
        assertTrue(lock.isLocked)
        assertTrue(lock.consumeAutoPrompt())
    }

    @Test
    fun `cancel keeps it locked and shows errors`() {
        val lock = lock()
        lock.onAuthStarted()
        lock.onAuthResult(AuthResult.Cancelled)
        assertTrue(lock.isLocked)
        lock.onAuthStarted()
        lock.onAuthResult(AuthResult.Error("Too many attempts"))
        assertTrue(lock.isLocked)
        assertEquals("Too many attempts", lock.state.value.message)
    }

    @Test
    fun `the PIN screen stopping Kist does not count as leaving`() {
        val lock = lock()
        lock.onAuthStarted()
        lock.onBackgrounded()
        lock.onForegrounded()
        lock.onAuthResult(AuthResult.Success)
        assertFalse(lock.isLocked)
    }

    @Test
    fun `timeout setting persists and is honoured`() {
        val lock = lock()
        lock.onAuthResult(AuthResult.Success)
        lock.setTimeout(LockTimeout.ONE_MINUTE)
        lock.onBackgrounded()
        now = 30_000
        lock.onForegrounded()
        assertFalse(lock.isLocked)
        lock.onBackgrounded()
        now = 120_000
        lock.onForegrounded()
        assertTrue(lock.isLocked)
        assertEquals(LockTimeout.ONE_MINUTE, lock().state.value.timeout)
    }

    @Test
    fun `camera hand-off gets a grace period`() {
        val lock = lock()
        lock.onAuthResult(AuthResult.Success)
        lock.markHandoff()
        lock.onBackgrounded()
        assertFalse(lock.isLocked)
        now = 60_000
        lock.onForegrounded()
        assertFalse(lock.isLocked)
        // The grace applies to that one hand-off only.
        lock.onBackgrounded()
        assertTrue(lock.isLocked)
    }

    @Test
    fun `turning it off persists and unlocks`() {
        val lock = lock()
        lock.setEnabled(false)
        assertFalse(lock.isLocked)
        lock.onBackgrounded()
        lock.onForegrounded()
        assertFalse(lock.isLocked)
        assertFalse(lock().state.value.enabled)
    }

    private companion object {
        const val TEST_PREFS = "app_lock_test"
    }
}
