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
 * (the cards' progress veil). Every edit writes through [repository], refreshes the open record, then [refresh]es
 * the lists.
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
                repository.reindexMemory(memoryId)?.let { showIfOpen(memoryId, it) }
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

    fun assignSpace(record: MemoryRecord, spaceId: Long) {
        scope.launch {
            val updated = repository.assignMemorySpace(memoryId = record.raw.id, spaceId = spaceId, lockByUser = true)
            if (updated != null) inspected = updated
            refresh()
        }
    }

    fun editText(record: MemoryRecord, text: String) {
        scope.launch {
            val memoryId = record.raw.id
            repository.editMemoryText(memoryId, text)?.let { showIfOpen(memoryId, it) }
            refresh()
            rerunAiPass(memoryId)
        }
    }

    fun setMediaType(record: MemoryRecord, type: MediaType?, keepAsNote: Boolean) {
        scope.launch {
            val memoryId = record.raw.id
            repository.setUserMediaType(memoryId, type, keepAsNote)?.let { showIfOpen(memoryId, it) }
            refresh()
            // The caption prompt depends on the type, so re-run the AI pass too.
            rerunAiPass(memoryId)
        }
    }

    fun setEvent(record: MemoryRecord, start: EventDate?) = update(record) { repository.setUserEvent(it, start) }

    fun resetEvent(record: MemoryRecord) = update(record) { repository.resetUserEvent(it) }

    fun setDate(record: MemoryRecord, date: LocalDate?) = update(record) { repository.setUserDate(it, date) }

    fun delete(record: MemoryRecord) {
        inspected = null
        scope.launch {
            repository.deleteMemory(record.raw.id)
            refresh()
        }
    }

    private fun update(record: MemoryRecord, write: suspend (Long) -> MemoryRecord?) {
        scope.launch {
            val memoryId = record.raw.id
            write(memoryId)?.let { showIfOpen(memoryId, it) }
            refresh()
        }
    }

    private suspend fun rerunAiPass(memoryId: Long) {
        if (afterFastPassTracked(memoryId)) {
            repository.getRecordsByIds(listOf(memoryId)).firstOrNull()?.let { showIfOpen(memoryId, it) }
            refresh()
        }
    }

    /**
     * Reads the open memory again after any change, so a page opened while Kist was still reading or summarising it
     * fills in when that work lands instead of showing the old state until it is closed and opened again.
     */
    suspend fun reloadOpen() {
        val memoryId = inspected?.raw?.id ?: return
        repository.getRecordsByIds(listOf(memoryId)).firstOrNull()?.let { fresh ->
            if (fresh != inspected) showIfOpen(memoryId, fresh)
        }
    }

    /** The user may have closed the Inspector or opened another memory meanwhile. */
    private fun showIfOpen(memoryId: Long, updated: MemoryRecord) {
        if (inspected?.raw?.id == memoryId) inspected = updated
    }
}
