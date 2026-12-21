package io.github.tebben.kist.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.tebben.kist.core.data.EnrichmentQueue
import io.github.tebben.kist.core.data.KistRepository
import io.github.tebben.kist.core.model.DateSuggestion
import io.github.tebben.kist.core.model.DuplicateMatch
import io.github.tebben.kist.core.model.EventDate
import io.github.tebben.kist.core.model.MediaType
import io.github.tebben.kist.core.model.MemoryRecord
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.time.LocalDate

/**
 * The open Memory Inspector and the edits made from it, plus which memories have an AI pass running right now
 * (the Read again key; cards read KistRepository.inProgress). Every edit writes through [repository], then [refresh]es, which re-reads the lists and
 * the open record ([reload]).
 */
@Stable
internal class InspectorState(
    private val repository: KistRepository,
    private val enrichmentQueue: EnrichmentQueue,
    private val scope: CoroutineScope,
    private val refresh: suspend () -> Unit
) {
    var inspected by mutableStateOf<MemoryRecord?>(null)
    var duplicates by mutableStateOf<List<DuplicateMatch>>(emptyList())
        private set
    var dateSuggestions by mutableStateOf<List<DateSuggestion>>(emptyList())
        private set

    /** Memories whose AI pass this screen started, so the Read again key turns off at once, before the pass takes the lock. */
    var aiInFlight by mutableStateOf(setOf<Long>())
        private set

    suspend fun loadDuplicates() {
        val id = inspected?.raw?.id
        duplicates = if (id == null) emptyList() else repository.findDuplicates(id)
    }

    /** Dates found in the text, file name or file (ADR 0022); OCR may still be running when the Inspector opens. */
    suspend fun loadDateSuggestions() {
        dateSuggestions = inspected?.let { repository.dateSuggestions(it) } ?: emptyList()
    }

    /** Heavy pass after a fast pass, flagged on the card while it runs. Returns `true` when AI-enriched now. */
    suspend fun afterFastPassTracked(memoryId: Long): Boolean {
        aiInFlight = aiInFlight + memoryId
        return try {
            enrichmentQueue.afterFastPass(memoryId)
        } finally {
            aiInFlight = aiInFlight - memoryId
        }
    }

    /** The Inspector's RE-INDEX key; the card shows the AI veil while it runs. */
    fun reindex(memoryId: Long) {
        if (memoryId in aiInFlight) return
        aiInFlight = aiInFlight + memoryId
        scope.launch {
            try {
                repository.reindexMemory(memoryId)
                refresh()
            } finally {
                aiInFlight = aiInFlight - memoryId
            }
        }
    }

    /** A citation in Ask opens its memory. */
    fun open(memoryId: Long) {
        scope.launch { inspected = repository.getRecordsByIds(listOf(memoryId)).firstOrNull() }
    }

    /**
     * Saves the edit page as one change. The quick overlay writes (Space, day, event, type, text) go first, so the
     * page and the lists show all of them at once; then one re-index for a new text or type (it may wait for a
     * running AI pass), then the AI pass again. The open page and the lists are re-read from the database after
     * every step ([refresh]), never set from a step's own result, so a slower step can't show an older state.
     */
    fun save(record: MemoryRecord, changes: MemoryChanges) {
        if (changes.isEmpty) return
        val memoryId = record.raw.id
        scope.launch {
            changes.spaceId?.let { repository.assignMemorySpace(memoryId, it, lockByUser = true) }
            changes.day?.let { repository.setUserDate(memoryId, it) }
            when (val event = changes.event) {
                is EventChange.Set -> repository.setUserEvent(memoryId, event.start)
                EventChange.Reset -> repository.resetUserEvent(memoryId)
                null -> Unit
            }
            changes.type?.let { repository.setUserMediaType(memoryId, it.type, it.keepAsNote, reindex = false) }
            changes.text?.let { repository.editMemoryText(memoryId, it, reindex = false) }
            refresh()
            if (changes.reindexes) {
                repository.reindexEdited(memoryId)
                refresh()
                // The caption prompt depends on the text and the type, so the AI pass runs again too.
                rerunAiPass(memoryId)
            }
        }
    }

    fun delete(record: MemoryRecord) {
        inspected = null
        scope.launch {
            repository.deleteMemory(record.raw.id)
            refresh()
        }
    }

    private suspend fun rerunAiPass(memoryId: Long) {
        if (afterFastPassTracked(memoryId)) refresh()
    }

    /**
     * Re-reads the open memory, as part of every refresh: it follows the database like the lists do, whoever
     * wrote (an edit, a background pass). A memory deleted meanwhile closes. The user may have closed the page or
     * opened another memory while this read ran.
     */
    suspend fun reload() {
        val id = inspected?.raw?.id ?: return
        val fresh = repository.getRecordsByIds(listOf(id)).firstOrNull()
        if (inspected?.raw?.id == id) inspected = fresh
    }
}

/** Everything one save of the edit page changes; `null` leaves that part as it is. */
internal data class MemoryChanges(
    val text: String? = null,
    val spaceId: Long? = null,
    val type: TypeChange? = null,
    val day: LocalDate? = null,
    val event: EventChange? = null
) {
    val isEmpty: Boolean get() = this == MemoryChanges()

    /** A new text or type rebuilds the derived rows and the AI caption. */
    val reindexes: Boolean get() = text != null || type != null
}

/** The type the user picked (`null`: back to detection), or [keepAsNote] for a note that is not a recipe. */
internal data class TypeChange(val type: MediaType?, val keepAsNote: Boolean)

internal sealed interface EventChange {
    /** [start] `null` marks it "not an event". */
    data class Set(val start: EventDate?) : EventChange
    /** Kist decides again from the text. */
    data object Reset : EventChange
}
