package io.github.tebben.kist.core.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AskConversationTest {
    private val history = listOf(ConversationTurn("When is the dentist?", "On 2026-12-22 [MEM·002]", listOf(2L)))

    @Test
    fun `nothing is a follow-up in a fresh conversation`() {
        assertFalse(AskConversation.isFollowUp("And what time?", emptyList()))
    }

    @Test
    fun `follow-ups are detected in English and Dutch`() {
        listOf("And what time?", "Where is it?", "what about the address", "En hoe laat?", "Waar is dat?", "Time?")
            .forEach { assertTrue(it, AskConversation.isFollowUp(it, history)) }
    }

    @Test
    fun `a full new question is not a follow-up`() {
        listOf("What's the wifi password at the cabin in Ommen?", "How much did I spend at Albert Heijn in November?")
            .forEach { assertFalse(it, AskConversation.isFollowUp(it, history)) }
    }

    @Test
    fun `follow-up borrows previous question words and cited memories`() {
        assertEquals("And what time? When is the dentist?", AskConversation.retrievalQuery("And what time?", history))
        assertEquals(listOf(2L), AskConversation.carriedMemoryIds("And what time?", history))
        assertEquals(emptyList<Long>(), AskConversation.carriedMemoryIds("What's the wifi password at the cabin?", history))
    }

    @Test
    fun `prompt keeps the last three turns within budget`() {
        val long = (1..5).map { ConversationTurn("q$it", "a".repeat(1_000)) }
        val turns = AskConversation.promptTurns(long)
        assertEquals(listOf("q3", "q4", "q5"), turns.map { it.question })
        assertTrue(turns.all { it.answer.length <= AskConversation.MAX_ANSWER_CHARS })
    }

    @Test
    fun `saved answer reads on its own and lists its sources`() {
        val text = AskConversation.answerMemoryText(
            "When is the dentist?",
            "Dentist appointment 2026-12-22 at 09:30 [MEM·002].",
            listOf("MEM·002" to "Dentist appointment 2026-12-22 at 09:30, Dr. van Dijk")
        )
        assertEquals(
            "Q: When is the dentist?\nA: Dentist appointment 2026-12-22 at 09:30.\n" +
                "Sources: MEM·002 Dentist appointment 2026-12-22 at 09:30, Dr. van Dijk",
            text
        )
    }
}
