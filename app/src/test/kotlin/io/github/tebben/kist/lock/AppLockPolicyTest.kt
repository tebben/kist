package io.github.tebben.kist.lock

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppLockPolicyTest {

    @Test
    fun `needs both the setting and a phone screen lock`() {
        assertTrue(AppLockPolicy.isActive(enabled = true, deviceSecure = true))
        assertFalse(AppLockPolicy.isActive(enabled = true, deviceSecure = false))
        assertFalse(AppLockPolicy.isActive(enabled = false, deviceSecure = true))
    }

    @Test
    fun `never backgrounded means no lock`() {
        assertFalse(AppLockPolicy.shouldLockOnReturn(null, 1_000_000, LockTimeout.IMMEDIATELY, handoff = false))
    }

    @Test
    fun `immediate locks on any return`() {
        assertTrue(AppLockPolicy.shouldLockOnReturn(1_000, 1_000, LockTimeout.IMMEDIATELY, handoff = false))
    }

    @Test
    fun `timeout is respected`() {
        assertFalse(AppLockPolicy.shouldLockOnReturn(0, 59_999, LockTimeout.ONE_MINUTE, handoff = false))
        assertTrue(AppLockPolicy.shouldLockOnReturn(0, 60_000, LockTimeout.ONE_MINUTE, handoff = false))
    }

    @Test
    fun `hand-offs to camera or viewer get the grace period, longer timeouts still win`() {
        assertFalse(AppLockPolicy.shouldLockOnReturn(0, 4 * 60_000, LockTimeout.IMMEDIATELY, handoff = true))
        assertTrue(AppLockPolicy.shouldLockOnReturn(0, AppLockPolicy.HANDOFF_GRACE_MS, LockTimeout.IMMEDIATELY, handoff = true))
        assertFalse(AppLockPolicy.shouldLockOnReturn(0, 10 * 60_000, LockTimeout.FIFTEEN_MINUTES, handoff = true))
    }

    @Test
    fun `clock going backwards locks`() {
        assertTrue(AppLockPolicy.shouldLockOnReturn(5_000, 1_000, LockTimeout.FIFTEEN_MINUTES, handoff = false))
    }

    @Test
    fun `unknown stored timeout falls back to default`() {
        assertTrue(LockTimeout.fromName("BOGUS") == LockTimeout.DEFAULT)
        assertTrue(LockTimeout.fromName("FIVE_MINUTES") == LockTimeout.FIVE_MINUTES)
    }
}
