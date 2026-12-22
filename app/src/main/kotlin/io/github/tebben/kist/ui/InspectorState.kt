package io.github.tebben.kist.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.tebben.kist.core.data.EnrichmentQueue
import io.github.tebben.kist.core.data.FileSlot
import io.github.tebben.kist.core.data.FilesEditResult
import io.github.tebben.kist.core.data.KistRepository
import io.github.tebben.kist.core.engine.LinkReason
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
    private val refresh: suspend () -> Unit,
    /** Told the id of a memory once it is gone. */
    private val onDeleted: (Long) -> Unit = {}
) {
    /** One memory page in the stack; [key] tells two visits to the same memory apart, so each keeps its own scroll. */
    private data class Visit(val record: MemoryRecord, val key: Int)

    private var current by mutableStateOf<MemoryRecord?>(null)

    /** The memories passed through on the way here by following links, oldest first; Back walks them in reverse. */
    private var trail = emptyList<Visit>()
    private var lastKey = 0

    /** Identifies the page being shown; stays put while the last page slides out. */
    var visitKey by mutableIntStateOf(0)
        private set

    /** The open memory. Setting it opens a memory from outside (a list, the map) or closes the page: the trail ends. */
    var inspected: MemoryRecord?
        get() = current
        set(record) {
            trail = emptyList()
            show(record)
        }

    /** The linked memories (ADR 0028) of the memory in [linksOf]. */
    private var linksOf by mutableStateOf<Long?>(null)
    private var linked by mutableStateOf<List<MemoryRecord>>(emptyList())

    /** Memories that may belong with the one in [suggestedOf], with the reason (ADR 0028). */
    private var suggestedOf by mutableStateOf<Long?>(null)
    private var suggested by mutableStateOf<List<Pair<MemoryRecord, LinkReason>>>(emptyList())

    var duplicates by mutableStateOf<List<DuplicateMatch>>(emptyList())
        private set
    var dateSuggestions by mutableStateOf<List<DateSuggestion>>(emptyList())
        private set

    /** Memories whose AI pass this screen started, so the Read again key turns off at once, before the pass takes the lock. */
    var aiInFlight by mutableStateOf(setOf<Long>())
        private set

    private fun show(record: MemoryRecord?) {
        if (record != null) visitKey = ++lastKey
        current = record
    }

    /** Memories linked to [memoryId], or none while they are still being read. */
    fun linkedTo(memoryId: Long): List<MemoryRecord> = if (linksOf == memoryId) linked else emptyList()

    suspend fun loadLinks() {
        val id = current?.raw?.id ?: return
        val records = repository.linkedMemories(id)
        if (current?.raw?.id != id) return
        linked = records
        linksOf = id
    }

    fun suggestedFor(memoryId: Long): List<Pair<MemoryRecord, LinkReason>> = if (suggestedOf == memoryId) suggested else emptyList()

    /** Looked up once per page: rows that come and go under the finger while Kist reads other memories would be worse. */
    suspend fun loadSuggestions() {
        val id = current?.raw?.id ?: return
        suggestedOf = null
        val found = repository.suggestLinks(id)
        if (current?.raw?.id != id) return
        suggested = found
        suggestedOf = id
    }

    fun dismissSuggestion(memoryId: Long, other: Long) {
        dropSuggestions(memoryId, setOf(other))
        scope.launch { repository.dismissLinkSuggestion(memoryId, other) }
    }

    private fun dropSuggestions(memoryId: Long, others: Set<Long>) {
        if (suggestedOf == memoryId) suggested = suggested.filter { it.first.raw.id !in others }
    }

    /** Opens a memory from the page of another one; [back] returns there. */
    fun follow(record: MemoryRecord) {
        val from = current
        if (from?.raw?.id == record.raw.id) return
        if (from != null) trail = trail + Visit(from, visitKey)
        show(record)
    }

    /** Follows a code typed in a note (`MEM·014`); [onMissing] when no such memory exists. */
    fun followCode(memoryId: Long, onMissing: () -> Unit) {
        val from = current?.raw?.id
        scope.launch {
            val record = repository.getRecordsByIds(listOf(memoryId)).firstOrNull()
            // The page may have been left while this read ran.
            if (current?.raw?.id != from) return@launch
            if (record == null) onMissing() else follow(record)
        }
    }

    /** One memory back along the links followed, or closes the page. */
    fun back() {
        val previous = trail.lastOrNull()
        trail = trail.dropLast(1)
        current = previous?.record
        if (previous != null) {
            visitKey = previous.key
            // The record was read when its page was left; it may have changed since.
            scope.launch { reload() }
        }
    }

    fun link(memoryId: Long, others: Set<Long>) {
        dropSuggestions(memoryId, others)
        scope.launch {
            repository.linkMemories(memoryId, others)
            loadLinks()
        }
    }

    fun unlink(memoryId: Long, other: Long) {
        scope.launch {
            repository.unlinkMemories(memoryId, other)
            loadLinks()
        }
    }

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
    fun open(memoryId: Long, onMissing: () -> Unit = {}) {
        scope.launch {
            val record = repository.getRecordsByIds(listOf(memoryId)).firstOrNull()
            if (record == null) onMissing() else inspected = record
        }
    }

    /**
     * Saves the edit page as one change. The quick overlay writes (Space, day, event, type, text, files) go first, so the
     * page and the lists show all of them at once; then one re-index for a new text, type or file (it may wait for a
     * running AI pass), then the AI pass again. The open page and the lists are re-read from the database after
     * every step ([refresh]), never set from a step's own result, so a slower step can't show an older state.
     */
    fun save(record: MemoryRecord, changes: MemoryChanges, onFilesSaved: (FilesEditResult) -> Unit = {}) {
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
            // After the text: the last file can only go when there are words.
            changes.files?.let { onFilesSaved(repository.editMemoryFiles(memoryId, it)) }
            refresh()
            if (changes.reindexes) {
                repository.reindexEdited(memoryId)
                refresh()
                // The caption prompt depends on the text and the type, so the AI pass runs again too.
                rerunAiPass(memoryId)
            }
        }
    }

    /** Every file of [record] becomes its own memory; this page stays on the first one, which keeps the words. */
    fun split(record: MemoryRecord) {
        scope.launch {
            val ids = repository.splitMemory(record.raw.id)
            refresh()
            ids.forEach { repository.reindexEdited(it) }
            refresh()
            ids.forEach { rerunAiPass(it) }
        }
    }

    fun delete(record: MemoryRecord) {
        trail = trail.filter { it.record.raw.id != record.raw.id }
        back()
        scope.launch {
            repository.deleteMemory(record.raw.id)
            onDeleted(record.raw.id)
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
        if (current?.raw?.id == id) current = fresh
        loadLinks()
    }
}

/** Everything one save of the edit page changes; `null` leaves that part as it is. */
internal data class MemoryChanges(
    val text: String? = null,
    val spaceId: Long? = null,
    val type: TypeChange? = null,
    val day: LocalDate? = null,
    val event: EventChange? = null,
    /** Every file the memory should have, in order. */
    val files: List<FileSlot>? = null
) {
    val isEmpty: Boolean get() = this == MemoryChanges()

    /** A new text, type or list of files rebuilds the derived rows and the AI caption. */
    val reindexes: Boolean get() = text != null || type != null || files != null
}

/** The type the user picked (`null`: back to detection), or [keepAsNote] for a note that is not a recipe. */
internal data class TypeChange(val type: MediaType?, val keepAsNote: Boolean)

internal sealed interface EventChange {
    /** [start] `null` marks it "not an event". */
    data class Set(val start: EventDate?) : EventChange
    /** Kist decides again from the text. */
    data object Reset : EventChange
}
