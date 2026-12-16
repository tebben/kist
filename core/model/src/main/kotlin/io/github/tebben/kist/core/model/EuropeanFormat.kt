package io.github.tebben.kist.core.model

import kotlin.math.abs

/**
 * Locale-independent European/metric formatting utilities:
 * ISO 8601 memory stamps, comma decimal separators, and euro currency spacing.
 */
object EuropeanFormat {

    /** Formats a numeric memory ID into Field Index monospace badge form (e.g., `MEM·014`). */
    fun formatMemoryCode(id: Long): String {
        val safeId = id.coerceAtLeast(0L)
        return "MEM·${safeId.toString().padStart(3, '0')}"
    }

    /** Formats [bytes] with European decimal commas (e.g., `1,6 GB`, `48,4 MB`, `195 MB`). */
    fun formatBytes(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        val gb = 1_000_000_000L
        val mb = 1_000_000L
        val kb = 1_000L

        return when {
            safe >= gb -> "${formatTenths(safe, gb)} GB"
            safe >= 100 * mb -> "${safe / mb} MB"
            safe >= mb -> "${formatTenths(safe, mb)} MB"
            safe >= kb -> "${safe / kb} KB"
            else -> "$safe B"
        }
    }

    /** Formats integer euro cents with comma decimal separator (e.g., `64900` -> `€ 649,00`). */
    fun formatEuro(cents: Long): String {
        val sign = if (cents < 0) "-" else ""
        val absCents = abs(cents)
        val euros = absCents / 100
        val rem = (absCents % 100).toString().padStart(2, '0')
        return "${sign}€ $euros,$rem"
    }

    /** Formats a duration in milliseconds as seconds with one comma decimal (e.g., `6031` -> `6,0 s`). */
    fun formatSeconds(millis: Long): String = "${formatTenths(millis.coerceAtLeast(0L), 1_000L)} s"

    private fun formatTenths(value: Long, unit: Long): String {
        val tenths = (value * 10 + unit / 2) / unit
        val whole = tenths / 10
        val frac = tenths % 10
        return "$whole,$frac"
    }
}
