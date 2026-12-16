package io.github.tebben.kist.core.model

import java.time.LocalDate
import java.time.Month
import java.time.Year

/** Exact deterministic calendar result for birthday & age recall queries. */
data class BirthdayCalculation(
    val birthDate: LocalDate,
    val nextBirthday: LocalDate,
    val turningAge: Int,
    val isToday: Boolean
)

/**
 * Pure deterministic date helper so small 2B-4B mobile LLMs never guess
 * relative capture dates ("today") or calendar age arithmetic.
 */
object DateMath {
    private val isoDatePattern = Regex("""\b(\d{4}-\d{2}-\d{2})\b""")

    /**
     * Calculates [birthDate]'s upcoming (or current-day) birthday relative to [today]
     * and the exact age reached on that date. Handles Feb 29 safely in non-leap years.
     */
    fun calculateNextBirthday(birthDate: LocalDate, today: LocalDate): BirthdayCalculation {
        require(!birthDate.isAfter(today)) {
            "Birth date $birthDate cannot be after reference date $today"
        }

        val thisYearBirthday = resolveBirthdayInYear(birthDate, today.year)
        if (thisYearBirthday == today) {
            return BirthdayCalculation(
                birthDate = birthDate,
                nextBirthday = thisYearBirthday,
                turningAge = today.year - birthDate.year,
                isToday = true
            )
        }

        val targetYear = if (thisYearBirthday.isAfter(today)) today.year else today.year + 1
        val next = resolveBirthdayInYear(birthDate, targetYear)
        return BirthdayCalculation(
            birthDate = birthDate,
            nextBirthday = next,
            turningAge = targetYear - birthDate.year,
            isToday = false
        )
    }

    /**
     * Resolves relative temporal cues such as "today" or "yesterday" against [capturedDate]
     * so notes written in the moment retain an exact ISO 8601 date anchor.
     */
    fun resolveRelativeDateText(text: String, capturedDate: LocalDate): LocalDate {
        val explicit = extractIsoDates(text).firstOrNull()
        if (explicit != null) return explicit

        val lower = text.lowercase()
        return when {
            "yesterday" in lower || "gisteren" in lower -> capturedDate.minusDays(1)
            "tomorrow" in lower || "morgen" in lower -> capturedDate.plusDays(1)
            else -> capturedDate
        }
    }

    /** Extracts valid ISO 8601 dates (`YYYY-MM-DD`) in appearance order. */
    fun extractIsoDates(text: String): List<LocalDate> =
        isoDatePattern.findAll(text)
            .mapNotNull { match -> runCatching { LocalDate.parse(match.groupValues[1]) }.getOrNull() }
            .toList()

    private fun resolveBirthdayInYear(birthDate: LocalDate, year: Int): LocalDate {
        val isLeapBirthday = birthDate.month == Month.FEBRUARY && birthDate.dayOfMonth == 29
        return if (isLeapBirthday && !Year.isLeap(year.toLong())) {
            LocalDate.of(year, Month.FEBRUARY, 28)
        } else {
            birthDate.withYear(year)
        }
    }
}
