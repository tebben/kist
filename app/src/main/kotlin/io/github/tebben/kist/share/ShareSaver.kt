package io.github.tebben.kist.share

import android.database.sqlite.SQLiteException
import android.util.Log
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.tebben.kist.KistContainer
import io.github.tebben.kist.core.data.CaptureResult
import io.github.tebben.kist.core.model.CapturePlaceholders
import io.github.tebben.kist.core.model.MemoryFile
import io.github.tebben.kist.core.model.MemoryRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Saves one share and what the user makes of it on the sheet. Several files are saved as one memory at once; until the
 * sheet closes they can be taken apart and put together again. More than a memory holds are saved separately. All work
 * runs in the app scope, so closing the sheet never cancels it.
 */
@Stable
internal class ShareSaver(private val container: KistContainer) {

    /** What was saved, or `null` while it is being copied. */
    var savedIds by mutableStateOf<List<Long>?>(null)
        private set
    var failed by mutableStateOf(false)
        private set

    /** How many of the shared files could not be saved. */
    var missed by mutableIntStateOf(0)
        private set

    /** How many files the user can have as one memory or as separate ones; `0` when there is nothing to choose. */
    var choices by mutableIntStateOf(0)
        private set

    /** `true` while the files are being taken apart or put together. */
    var regrouping by mutableStateOf(false)
        private set

    private val repository get() = container.repository

    /** One change to the saved memories at a time: a note typed right after a choice goes to what that choice made. */
    private val changes = Mutex()

    /** After the screen was turned: the save itself was done before. */
    fun restore(ids: List<Long>, choices: Int) {
        savedIds = ids
        failed = ids.isEmpty()
        this.choices = choices
    }

    fun save(payload: SharePayload): Job = container.appScope.launch {
        val uris = payload.uris
        val together = uris.size in 2..MemoryFile.MAX_PER_MEMORY
        val groups = if (together) listOf(uris) else uris.map { listOf(it) }
        val stored = groups.mapNotNull { group -> attempt { repository.captureMemory(payload.text, group) }?.record }
        // Text shared along with files Kist cannot read is still worth keeping.
        val records = stored.ifEmpty {
            if (payload.text.isEmpty()) emptyList() else listOfNotNull(attempt { repository.captureMemory(payload.text, emptyList()) }?.record)
        }
        withContext(Dispatchers.Main) {
            failed = records.isEmpty()
            missed = payload.itemCount - stored.sumOf { it.files.size }
            choices = stored.singleOrNull()?.files?.size?.takeIf { it > 1 } ?: 0
            savedIds = records.map { it.raw.id }
        }
        // Shared notes and links get the phone's location when the user turned that on (ADR 0013); shared
        // images keep only their own GPS tags, since the phone's position says nothing about an old photo.
        if (stored.isEmpty()) {
            records.forEach { record -> launch { container.recordCaptureLocation(record.raw.id) } }
        } else {
            geocode(records)
        }
        records.forEach { record ->
            repository.enrichMemory(record.raw.id)
            container.enrichmentQueue.afterFastPass(record.raw.id)
        }
    }

    private suspend fun attempt(save: suspend () -> CaptureResult): CaptureResult? = try {
        save()
    } catch (e: SQLiteException) {
        Log.w("ShareSaver", "Could not save a shared item", e)
        null
    }

    private fun geocode(records: List<MemoryRecord>) = container.afterLocated(records.filter { it.location != null }.map { it.raw.id })

    /** The user's choice: all files in [one] memory, or each its own. The shared text goes with every one of them. */
    fun setTogether(one: Boolean) {
        val ids = savedIds ?: return
        if (regrouping || choices == 0 || one == (ids.size == 1)) return
        regrouping = true
        container.appScope.launch {
            val now = changes.withLock {
                val regrouped = try {
                    if (!one) repository.splitMemory(ids.single(), repeatText = true)
                    else if (repository.joinMemories(ids)) ids.take(1) else ids
                } catch (e: SQLiteException) {
                    Log.w("ShareSaver", "Could not regroup the shared items", e)
                    ids
                }
                withContext(Dispatchers.Main) {
                    savedIds = regrouped
                    regrouping = false
                }
                regrouped
            }
            if (!one) geocode(repository.getRecordsByIds(now))
            now.forEach { id ->
                repository.reindexEdited(id)
                container.enrichmentQueue.afterFastPass(id)
            }
        }
    }

    /** A note typed on the sheet is stored like any later edit (ADR 0008); the capture itself stays as shared. */
    fun addNote(note: String) {
        val clean = note.trim()
        if (clean.isEmpty() || savedIds == null) return
        container.appScope.launch {
            // Behind a choice that is still being carried out, so it reaches the memories that choice leaves.
            val ids = changes.withLock { withContext(Dispatchers.Main) { savedIds.orEmpty() } }
            repository.getRecordsByIds(ids).forEach { record ->
                val base = record.raw.text
                repository.editMemoryText(record.raw.id, if (CapturePlaceholders.isPlaceholder(base)) clean else "$base\n\n$clean")
                container.enrichmentQueue.afterFastPass(record.raw.id)
            }
        }
    }
}
