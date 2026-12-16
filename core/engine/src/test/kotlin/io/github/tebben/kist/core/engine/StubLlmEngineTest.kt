package io.github.tebben.kist.core.engine

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class StubLlmEngineTest {

    private fun prompt(vararg recordLines: String) = buildString {
        appendLine("Archive:")
        recordLines.forEach { appendLine(it) }
        appendLine("Question: When is the dentist?")
    }

    @Test
    fun `facts line that restates the note is not repeated`() = runBlocking {
        val answer = StubLlmEngine().generate(
            prompt(
                "[MEM·002] (2026-12-16, INBOX)",
                "Raw: Dentist appointment 2026-12-22 at 09:30, Dr. van Dijk, Stationsstraat 12",
                "Facts: Dentist appointment 2026-12-22 at 09:30, Dr. · 2026-12-22"
            ),
            maxTokens = 64
        )
        assertEquals(
            "Dentist appointment 2026-12-22 at 09:30, Dr. van Dijk, Stationsstraat 12 (2026-12-16) [MEM·002]",
            answer
        )
    }

    @Test
    fun `facts that add new information are kept`() = runBlocking {
        val answer = StubLlmEngine().generate(
            prompt(
                "[MEM·003] (2026-12-10, FINANCE)",
                "OCR: HALFORDS bike lights",
                "Facts: Halfords · 2026-12-10 · € 34,50"
            ),
            maxTokens = 64
        )
        assertEquals("HALFORDS bike lights · 2026-12-10 · € 34,50 (2026-12-10) [MEM·003]", answer)
    }
}
