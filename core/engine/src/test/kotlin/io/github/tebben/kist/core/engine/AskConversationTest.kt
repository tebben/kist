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
    fun `words that only look like a reference do not make a follow-up`() {
        listOf(
            "Wat is het nieuwe nummer van Marieke?", "Hoe laat begint het concert in Paard?", "Wie heeft mijn ladder?",
            "When did we buy the dishwasher and how much was it?", "What could I give Marieke for her birthday?",
            "What did I save this week?", "Wat stond er in de brief die ik gisteren kreeg?", "Is there a spare key somewhere at home?",
            "Hoe oud wordt Marieke?", "Wat doe ik morgen?"
        ).forEach { assertFalse(it, AskConversation.isFollowUp(it, history)) }
        listOf(
            "How much did that cost us in the end?", "Hoe laat moeten we daar eigenlijk zijn?", "Which one did we buy in the end?",
            "Wanneer hebben we het gekocht?", "Hoe lang duurt het eigenlijk nog?", "Did Kees already bring it back to me?"
        ).forEach { assertTrue(it, AskConversation.isFollowUp(it, history)) }
    }

    @Test
    fun `a follow-up replaces the period or store of the question it continues`() {
        val spent = listOf(ConversationTurn("How much did I spend at Albert Heijn in November?", "31,10 [MEM·001]", listOf(1L)))
        assertEquals("in December? How much did I spend at Albert Heijn?", AskConversation.routingQuestion("And in December?", spent))
        assertEquals("at Lidl? How much did I spend at Lidl in November?", AskConversation.routingQuestion("And at Lidl?", spent))
        assertEquals("Jumbo? How much did I spend at Jumbo in November?", AskConversation.routingQuestion("And Jumbo?", spent))
        // Those memories are about November, not December.
        assertEquals(emptyList<Long>(), AskConversation.carriedMemoryIds("And in December?", spent))
        assertEquals(listOf(1L), AskConversation.carriedMemoryIds("And what did I buy there?", spent))
        assertEquals("Time? How much did I spend at Albert Heijn in November?", AskConversation.fullQuestion("Time?", spent))
    }

    @Test
    fun `a follow-up on a follow-up keeps the first question`() {
        val turns = listOf(
            ConversationTurn("How much did I spend at Albert Heijn in November?", "31,10"),
            ConversationTurn("And in December?", "46,07")
        )
        val routed = AskConversation.routingQuestion("And in October?", turns)
        assertTrue(routed, routed.contains("Albert Heijn") && !routed.contains("November") && !routed.contains("December"))
    }

    @Test
    fun `a follow-up with a question of its own is routed by itself`() {
        val agenda = listOf(ConversationTurn("Welke afspraken heb ik volgende week?", "Kerstdiner", listOf(3L)))
        assertEquals("En waar is dat?", AskConversation.routingQuestion("En waar is dat?", agenda))
        assertEquals("En waar is dat? Welke afspraken heb ik volgende week?", AskConversation.fullQuestion("En waar is dat?", agenda))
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
            listOf("MEM·002" to "Dentist appointment 2026-12-22 at 09:30, Dr. Kuipers")
        )
        assertEquals(
            "Q: When is the dentist?\nA: Dentist appointment 2026-12-22 at 09:30.\n" +
                "Sources: MEM·002 Dentist appointment 2026-12-22 at 09:30, Dr. Kuipers",
            text
        )
    }
}
