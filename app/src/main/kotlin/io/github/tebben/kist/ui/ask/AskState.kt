package io.github.tebben.kist.ui.ask

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.tebben.kist.core.data.KistRepository
import io.github.tebben.kist.core.engine.AskConversation
import io.github.tebben.kist.core.engine.HybridRecallPipeline
import io.github.tebben.kist.core.model.KistClock
import io.github.tebben.kist.core.model.Space
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Asking in Find: the one active conversation (kept in [store] so it survives leaving the app and process death, and
 * reset after 30 min idle), the composer text, the Space scope and the question in flight.
 */
@Stable
internal class AskState(
    private val store: AskSessionStore,
    private val repository: KistRepository,
    private val recallPipeline: HybridRecallPipeline,
    private val scope: CoroutineScope,
    /** Called after an answer was saved as a memory. */
    private val onSaved: suspend () -> Unit,
    /** Where search and prompt building run, off the main thread so the page keeps moving. */
    private val workDispatcher: CoroutineDispatcher = Dispatchers.Default
) {
    var session by mutableStateOf(store.load().freshIfIdle(KistClock.millis()))
        private set
    val answers: List<AnsweredAsk> get() = session.answers
    var scopeSpace by mutableStateOf<Space?>(null)
    var queryText by mutableStateOf("")
    var isQuerying by mutableStateOf(false)
        private set
    var pendingAsk by mutableStateOf<PendingAsk?>(null)
        private set

    private var activeJob: Job? = null
    private var activeRequestId: Long = 0L

    private fun update(next: AskSession) {
        session = next
        store.save(next)
    }

    fun expireIfIdle() {
        val fresh = session.freshIfIdle(KistClock.millis())
        if (fresh !== session) update(fresh)
    }

    /** Leaving and coming back: an idle conversation resets, unless a question is still being answered. */
    fun onResume() {
        if (pendingAsk == null) expireIfIdle()
    }

    /** Follows a renamed or recoloured Space, and drops the scope when it was deleted. */
    fun syncScope(spaces: List<Space>) {
        scopeSpace = scopeSpace?.let { scoped -> spaces.firstOrNull { it.id == scoped.id } }
    }

    fun newConversation() {
        if (!isQuerying) update(AskSession())
    }

    fun submit(question: String) {
        val trimmed = question.trim()
        if (trimmed.isEmpty() || isQuerying) return
        expireIfIdle()
        queryText = ""
        isQuerying = true
        pendingAsk = PendingAsk.start(trimmed)
        val history = session.answers.map { it.toTurn() }
        val spaceId = scopeSpace?.id
        val requestId = ++activeRequestId
        activeJob = scope.launch {
            try {
                // The pipeline reports from its own threads, many times a second while it writes. Its latest state
                // waits here and the page takes it at an even pace, on the main thread.
                val live = MutableStateFlow(pendingAsk ?: PendingAsk.start(trimmed))
                val painter = launch {
                    live.collect { latest ->
                        if (activeRequestId == requestId) pendingAsk = latest
                        delay(PAINT_GAP_MS)
                    }
                }
                val res = try {
                    withContext(workDispatcher) {
                        recallPipeline.ask(
                            question = trimmed,
                            today = KistClock.today(),
                            now = KistClock.time(),
                            spaceId = spaceId,
                            history = history,
                            onProgress = { stage -> live.update { it.advance(stage) } },
                            onPartialAnswer = { text -> live.update { it.copy(partialAnswer = text) } }
                        )
                    }
                } finally {
                    painter.cancel()
                }
                if (activeRequestId == requestId) {
                    update(AskSession(session.answers + live.value.complete(res), KistClock.millis()))
                }
            } catch (e: CancellationException) {
                throw e
            } finally {
                if (activeRequestId == requestId) {
                    activeJob = null
                    pendingAsk = null
                    isQuerying = false
                }
            }
        }
    }

    /** Cancels the in-flight Ask request and restores its question to the composer when blank. */
    fun cancel() {
        if (!isQuerying && activeJob == null) return
        val cancelledQuestion = pendingAsk?.question
        activeRequestId++
        val job = activeJob
        activeJob = null
        pendingAsk = null
        isQuerying = false
        if (queryText.isBlank() && !cancelledQuestion.isNullOrBlank()) {
            queryText = cancelledQuestion
        }
        job?.cancel()
    }

    /** SAVE on a reply panel: keeps the answer and its sources as a normal memory in the scoped Space. */
    fun saveAnswer(index: Int) {
        val target = answers.getOrNull(index)
        if (target == null || target.savedAs != null) return
        scope.launch {
            val text = AskConversation.answerMemoryText(
                target.result.question,
                target.result.answer,
                target.result.citations.map { it.memoryCode to it.title }
            )
            val saved = repository.captureQuickMemory(rawText = text, spaceHintId = scopeSpace?.id)
            if (saved != null) {
                val current = session
                update(
                    current.copy(
                        answers = current.answers.mapIndexed { i, a ->
                            if (i == index && a.result == target.result) a.copy(savedAs = saved.raw.code) else a
                        }
                    )
                )
                onSaved()
            }
        }
    }

    private companion object {
        /** At most this often a new piece of the answer is laid out; each one costs a full text layout. */
        const val PAINT_GAP_MS = 100L
    }
}
