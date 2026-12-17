package io.github.tebben.kist.core.engine

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class StubLlmEngineTest {

    private fun prompt(vararg recordLines: String, question: String = "When is the dentist?") = buildString {
        appendLine("Archive:")
        recordLines.forEach { appendLine(it) }
        appendLine("Question: $question")
    }

    @Test
    fun `receipt facts that restate the ocr are not repeated`() = runBlocking {
        val answer = StubLlmEngine().generate(
            prompt(
                "[MEM·002] (2026-12-16, FINANCE)",
                "OCR: Albert Heijn · € 23,47 · 2026-12-16 · bonus",
                "Receipt facts: Albert Heijn · € 23,47 · 2026-12-16"
            ),
            maxTokens = 64
        )
        assertEquals("Albert Heijn · € 23,47 · 2026-12-16 · bonus [MEM·002]", answer)
    }

    @Test
    fun `facts that add new information are kept`() = runBlocking {
        val answer = StubLlmEngine().generate(
            prompt(
                "[MEM·003] (2026-12-10, FINANCE)",
                "OCR: HALFORDS bike lights",
                "Receipt facts: Halfords · 2026-12-10 · € 34,50"
            ),
            maxTokens = 64
        )
        assertEquals("HALFORDS bike lights · 2026-12-10 · € 34,50 [MEM·003]", answer)
    }

    @Test
    fun `capture date is left out when the question is not about time`() = runBlocking {
        val answer = StubLlmEngine().generate(
            prompt(
                "[MEM·001] (2026-12-14, INBOX)",
                "Raw: Wifi password at the cabin in Ommen: forest-otter-42",
                question = "What's the wifi password at the cabin?"
            ),
            maxTokens = 64
        )
        assertEquals("Wifi password at the cabin in Ommen: forest-otter-42 [MEM·001]", answer)
    }

    @Test
    fun `capture date is added for a time question when the note has no date`() = runBlocking {
        val answer = StubLlmEngine().generate(
            prompt(
                "[MEM·004] (2026-11-02, INBOX)",
                "Raw: Lent the ladder to Joost",
                question = "When did I lend the ladder?"
            ),
            maxTokens = 64
        )
        assertEquals("Lent the ladder to Joost (2026-11-02) [MEM·004]", answer)
    }
}
