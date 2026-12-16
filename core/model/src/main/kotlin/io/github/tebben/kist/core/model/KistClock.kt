package io.github.tebben.kist.core.model

import java.time.Clock
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * The one wall clock Kist reads for capture stamps, "today" and relative dates. Production uses the system
 * clock; screenshot tests pin it with [use] so CI renders the same pixels on every run and every day.
 */
object KistClock {
    @Volatile
    var clock: Clock = Clock.systemDefaultZone()
        private set

    fun use(fixed: Clock) {
        clock = fixed
    }

    fun today(): LocalDate = LocalDate.now(clock)
    fun now(): LocalDateTime = LocalDateTime.now(clock)
    fun time(): LocalTime = LocalTime.now(clock)
    fun millis(): Long = clock.millis()
}
