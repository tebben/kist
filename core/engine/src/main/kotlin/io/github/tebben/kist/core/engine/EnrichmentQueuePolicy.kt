package io.github.tebben.kist.core.engine

/** When the heavy local LLM/VLM enrichment pass (caption, summary, tags, Space routing) may run. */
enum class HeavyEnrichmentMode {
    /** Right after capture/edit, in the foreground (default). */
    IMMEDIATE,

    /** Deferred to a background job that only runs while the device is charging and idle. */
    CHARGING_AND_IDLE
}

/** What the enrichment queue should do with the heavy pass in response to an event. */
enum class HeavyPassAction {
    /** Run the heavy pass now, in the caller's coroutine. */
    RUN_INLINE,

    /** Enqueue an unconstrained background heavy pass over all pending memories. */
    SCHEDULE_NOW,

    /** Enqueue a background heavy pass constrained to charging + device idle. */
    SCHEDULE_CHARGING_IDLE,

    /** Cancel any queued constrained heavy pass; nothing is waiting for it. */
    CANCEL_QUEUED,

    /** Nothing to do (no local LLM installed/selected, or nothing pending). */
    NONE
}

/** WorkManager-agnostic constraint spec for the background heavy pass. */
data class HeavyPassConstraints(
    val requiresCharging: Boolean,
    val requiresDeviceIdle: Boolean,
    val requiresBatteryNotLow: Boolean
)

/**
 * Pure decision table for the enrichment queue (roadmap 3.4). The fast pass (OCR + embeddings + FTS) is
 * always immediate: it keeps capture searchable. Only the multi-gigabyte VLM pass is ever deferred.
 */
object EnrichmentQueuePolicy {

    /** A memory was captured or edited and its fast pass is done (foreground or background worker). */
    fun afterFastPass(mode: HeavyEnrichmentMode, llmAvailable: Boolean): HeavyPassAction = when {
        !llmAvailable -> HeavyPassAction.NONE
        mode == HeavyEnrichmentMode.IMMEDIATE -> HeavyPassAction.RUN_INLINE
        else -> HeavyPassAction.SCHEDULE_CHARGING_IDLE
    }

    /**
     * The user flipped the Local Engine toggle. Switching to [HeavyEnrichmentMode.IMMEDIATE] releases a
     * backlog queued for charging; switching to charging/idle parks the current backlog until then.
     */
    fun onModeChanged(newMode: HeavyEnrichmentMode, llmAvailable: Boolean, pendingCount: Int): HeavyPassAction {
        val hasBacklog = llmAvailable && pendingCount > 0
        return when (newMode) {
            HeavyEnrichmentMode.IMMEDIATE -> if (hasBacklog) HeavyPassAction.SCHEDULE_NOW else HeavyPassAction.CANCEL_QUEUED
            HeavyEnrichmentMode.CHARGING_AND_IDLE ->
                if (hasBacklog) HeavyPassAction.SCHEDULE_CHARGING_IDLE else HeavyPassAction.NONE
        }
    }

    fun constraintsFor(action: HeavyPassAction): HeavyPassConstraints = when (action) {
        HeavyPassAction.SCHEDULE_CHARGING_IDLE -> HeavyPassConstraints(
            requiresCharging = true,
            requiresDeviceIdle = true,
            requiresBatteryNotLow = false
        )
        else -> HeavyPassConstraints(
            requiresCharging = false,
            requiresDeviceIdle = false,
            requiresBatteryNotLow = true
        )
    }
}

/** Observable state of the background heavy pass, shown in **Local Engine**. */
enum class HeavyQueueState {
    IDLE,

    /** Queued and waiting for the charger + device idle constraints. */
    WAITING_FOR_CHARGING_IDLE,

    /** Queued without charging constraints; starts as soon as WorkManager allows. */
    QUEUED,
    RUNNING
}
