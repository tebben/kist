package io.github.tebben.kist.core.engine

import io.github.tebben.kist.core.model.MoneyText
import java.time.LocalTime

/** Clock times in text (`09:30`, `9.30`). A dotted number that is part of an amount (`12.50 euro`) is not one. */
internal object ClockTimes {
    // `[\:` not `[:`: Android's ICU regex reads `[:` as a POSIX property (`[:alpha:]`) and throws on device.
    private val any = Regex("""(?<!\d)(?<!\d[.,\:])([01]?\d|2[0-3])[\:.]([0-5]\d)(?![.,\:]?\d)""")
    private val colon = Regex("""(?<!\d)(?<!\d[.,\:])([01]?\d|2[0-3])\:([0-5]\d)(?![.,\:]?\d)""")

    fun first(line: String, colonOnly: Boolean = false): LocalTime? {
        val amounts by lazy(LazyThreadSafetyMode.NONE) { MoneyText.find(line).map { it.range } }
        return (if (colonOnly) colon else any).findAll(line)
            .firstOrNull { m -> amounts.none { m.range.first in it } }
            ?.let { LocalTime.of(it.groupValues[1].toInt(), it.groupValues[2].toInt()) }
    }
}
