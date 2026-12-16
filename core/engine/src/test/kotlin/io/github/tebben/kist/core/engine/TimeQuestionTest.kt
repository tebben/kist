package io.github.tebben.kist.core.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TimeQuestionTest {
    @Test
    fun `time questions are detected in English and Dutch`() {
        listOf(
            "When is the dentist?",
            "What date did I buy the bike lights?",
            "How long ago was the cabin trip?",
            "Wanneer is de tandarts?",
            "Hoe lang geleden kocht ik dit?"
        ).forEach { assertTrue(it, TimeQuestion.isAboutTime(it)) }
    }

    @Test
    fun `other questions are not about time`() {
        listOf(
            "What's the wifi password at the cabin?",
            "How much did I pay for the bike lights?",
            "Wat is het wachtwoord?",
            "Any updates on the passport?"
        ).forEach { assertFalse(it, TimeQuestion.isAboutTime(it)) }
    }

    @Test
    fun `capture date is skipped when the text has its own date`() {
        assertFalse(TimeQuestion.shouldAddCaptureDate("When is the dentist?", "Dentist 2026-12-22 at 09:30"))
        assertTrue(TimeQuestion.shouldAddCaptureDate("When did I lend the ladder?", "Lent the ladder to Joost"))
    }
}
