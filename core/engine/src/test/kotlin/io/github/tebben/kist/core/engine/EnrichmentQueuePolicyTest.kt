package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.engine.HeavyEnrichmentMode.CHARGING_AND_IDLE
import io.github.tebben.kist.core.engine.HeavyEnrichmentMode.IMMEDIATE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EnrichmentQueuePolicyTest {

    @Test
    fun `capture runs heavy pass inline by default`() {
        assertEquals(HeavyPassAction.RUN_INLINE, EnrichmentQueuePolicy.afterFastPass(IMMEDIATE, llmAvailable = true))
    }

    @Test
    fun `capture defers heavy pass when restricted to charging and idle`() {
        assertEquals(
            HeavyPassAction.SCHEDULE_CHARGING_IDLE,
            EnrichmentQueuePolicy.afterFastPass(CHARGING_AND_IDLE, llmAvailable = true)
        )
    }

    @Test
    fun `nothing is scheduled without a local llm`() {
        assertEquals(HeavyPassAction.NONE, EnrichmentQueuePolicy.afterFastPass(IMMEDIATE, llmAvailable = false))
        assertEquals(HeavyPassAction.NONE, EnrichmentQueuePolicy.afterFastPass(CHARGING_AND_IDLE, llmAvailable = false))
    }

    @Test
    fun `switching to immediate releases a parked backlog`() {
        assertEquals(
            HeavyPassAction.SCHEDULE_NOW,
            EnrichmentQueuePolicy.onModeChanged(IMMEDIATE, llmAvailable = true, pendingCount = 3)
        )
        assertEquals(
            HeavyPassAction.CANCEL_QUEUED,
            EnrichmentQueuePolicy.onModeChanged(IMMEDIATE, llmAvailable = true, pendingCount = 0)
        )
    }

    @Test
    fun `switching to charging parks backlog only when there is one`() {
        assertEquals(
            HeavyPassAction.SCHEDULE_CHARGING_IDLE,
            EnrichmentQueuePolicy.onModeChanged(CHARGING_AND_IDLE, llmAvailable = true, pendingCount = 2)
        )
        assertEquals(
            HeavyPassAction.NONE,
            EnrichmentQueuePolicy.onModeChanged(CHARGING_AND_IDLE, llmAvailable = false, pendingCount = 2)
        )
    }

    @Test
    fun `charging idle constraints require charger and idle device`() {
        val constrained = EnrichmentQueuePolicy.constraintsFor(HeavyPassAction.SCHEDULE_CHARGING_IDLE)
        assertTrue(constrained.requiresCharging)
        assertTrue(constrained.requiresDeviceIdle)

        val now = EnrichmentQueuePolicy.constraintsFor(HeavyPassAction.SCHEDULE_NOW)
        assertFalse(now.requiresCharging)
        assertFalse(now.requiresDeviceIdle)
        assertTrue(now.requiresBatteryNotLow)
    }
}
