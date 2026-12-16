package io.github.tebben.kist.ui.ask

import io.github.tebben.kist.core.engine.AskProgress
import io.github.tebben.kist.core.model.AskResult
import io.github.tebben.kist.core.model.MemoryKind
import io.github.tebben.kist.core.model.SourceCitation
import io.github.tebben.kist.core.model.Space
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import io.github.tebben.kist.screenshots.ScreenshotKistApplication
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = ScreenshotKistApplication::class)
class AskSessionTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val answer = AnsweredAsk(
        AskResult(
            question = "When is the dentist?",
            answer = "On 2026-12-22 [MEM·002]",
            citations = listOf(
                SourceCitation(2, "MEM·002", "Dentist", "2026-12-16", Space(1, "INBOX", "Inbox", colorHex = 0xFF8A8A8A), MemoryKind.FACT, null)
            ),
            usedDateMath = false,
            usedModelId = "gemma-4-e2b-litertlm"
        ),
        steps = listOf(
            AskStep(AskProgress.Retrieving, 1_000, 1_400),
            AskStep(AskProgress.LoadingModel("gemma-4-e2b-litertlm"), 1_400, 7_000),
            AskStep(AskProgress.Generating("gemma-4-e2b-litertlm"), 7_000, 9_000)
        ),
        savedAs = "MEM·031"
    )

    @Test
    fun `session survives a round trip through the store`() {
        val store = AskSessionStore(File(tmp.root, "ask_session.json"))
        val session = AskSession(listOf(answer, answer.copy(savedAs = null)), lastActivityMs = 9_000)
        store.save(session)
        assertEquals(session, store.load())
    }

    @Test
    fun `empty session removes the file and a broken file loads as empty`() {
        val file = File(tmp.root, "ask_session.json")
        val store = AskSessionStore(file)
        store.save(AskSession(listOf(answer), 9_000))
        store.save(AskSession())
        assertFalse(file.exists())
        file.writeText("{not json")
        assertEquals(AskSession(), store.load())
    }

    @Test
    fun `session resets after thirty idle minutes`() {
        val session = AskSession(listOf(answer), lastActivityMs = 0)
        assertSame(session, session.freshIfIdle(AskSession.IDLE_RESET_MS - 1))
        assertEquals(AskSession(), session.freshIfIdle(AskSession.IDLE_RESET_MS))
    }

    @Test
    fun `answers become conversation turns with their cited memories`() {
        assertEquals(listOf(2L), answer.toTurn().citedMemoryIds)
    }
}
