package io.github.tebben.kist.share

import android.content.Intent
import android.database.sqlite.SQLiteException
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.tebben.kist.KistApplication
import io.github.tebben.kist.KistContainer
import io.github.tebben.kist.MainActivity
import io.github.tebben.kist.core.model.CapturePlaceholders
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.core.model.SharedText
import io.github.tebben.kist.ui.index.IndexShareSheet
import io.github.tebben.kist.ui.theme.KistTheme
import io.github.tebben.kist.ui.theme.isDark
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the Share Sheet handed over: optional text (subject + body) and zero or more attachments. */
data class SharePayload(
    val text: String,
    val uris: List<Uri>,
    /** How many attachments were shared, including any past the limit that are not in [uris]. */
    val itemCount: Int = uris.size
)

/**
 * Share Sheet and text-selection target that saves immediately, without opening Kist: each shared image or
 * file becomes its own memory (or one note for shared or highlighted text), indexing starts in the app scope,
 * and a small sheet shows the detected type, possible duplicates, and an optional note field. **DONE** (or
 * tapping outside) returns to the app the user shared from; **Open Kist** opens the app.
 */
class ShareReceiverActivity : ComponentActivity() {

    private var savedIds by mutableStateOf<List<Long>?>(null)
    private var saveFailed by mutableStateOf(false)
    private var missed by mutableIntStateOf(0)
    private var note by mutableStateOf("")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as KistApplication).container

        val restoredIds = savedInstanceState?.getLongArray(KEY_SAVED_IDS)?.toList()
        if (restoredIds != null) {
            savedIds = restoredIds
            note = savedInstanceState.getString(KEY_NOTE).orEmpty()
        } else if (savedInstanceState == null) {
            val payload = parse(intent)
            if (payload == null) {
                finish()
                return
            }
            save(container, payload)
        }

        setContent {
            val themeMode by container.themeMode.collectAsState()
            val onDone = { finishWithNote(container) }
            val onOpenKist = {
                finishWithNote(container)
                startActivity(
                    Intent(this, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                )
            }
            KistTheme(darkTheme = themeMode.isDark()) {
                IndexShareSheet(
                    container = container,
                    darkTheme = themeMode.isDark(),
                    savedIds = savedIds,
                    saveFailed = saveFailed,
                    missed = missed,
                    note = note,
                    onNoteChange = { note = it },
                    onDone = onDone,
                    onOpenKist = onOpenKist
                )
            }
        }
    }

    /** Going Home ends the sheet like Done does, so a note typed in it is kept. */
    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations && !isFinishing) finishWithNote((application as KistApplication).container)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_NOTE, note)
        savedIds?.let { outState.putLongArray(KEY_SAVED_IDS, it.toLongArray()) }
    }

    /**
     * Copies everything while the share grant is valid, then indexes in the app scope so dismissing the sheet
     * never cancels the work. The repository also queues `EnrichmentWorker` as a safety net.
     */
    private fun save(container: KistContainer, payload: SharePayload) {
        container.appScope.launch {
            val repository = container.repository
            suspend fun capture(uri: Uri?): MemoryRecord? = try {
                repository.captureQuickMemory(rawText = payload.text, mediaUri = uri)
            } catch (e: SQLiteException) {
                Log.w("ShareReceiver", "Could not save a shared item", e)
                null
            }
            val stored = payload.uris.mapNotNull { capture(it) }
            // Text shared along with files Kist cannot read is still worth keeping.
            val records = stored.ifEmpty { if (payload.text.isNotEmpty()) listOfNotNull(capture(null)) else emptyList() }
            withContext(Dispatchers.Main) {
                savedIds = records.map { it.raw.id }
                saveFailed = records.isEmpty()
                missed = payload.itemCount - stored.size
            }
            // Shared notes and links get the phone's location when the user turned that on (ADR 0013); shared
            // images keep only their own GPS tags, since the phone's position says nothing about an old photo.
            if (stored.isEmpty()) {
                records.forEach { record -> launch { container.recordCaptureLocation(record.raw.id) } }
            } else {
                container.afterLocated(records.filter { it.location != null }.map { it.raw.id })
            }
            records.forEach { record ->
                repository.enrichMemory(record.raw.id)
                container.enrichmentQueue.afterFastPass(record.raw.id)
            }
        }
    }

    /** A note typed in the sheet is stored like any later edit (ADR 0008); the capture itself stays as shared. */
    private fun finishWithNote(container: KistContainer) {
        val id = savedIds?.singleOrNull()
        val clean = note.trim()
        note = ""
        if (id != null && clean.isNotEmpty()) {
            container.appScope.launch {
                val current = container.repository.getRecordsByIds(listOf(id)).firstOrNull() ?: return@launch
                val base = current.raw.text
                val text = if (CapturePlaceholders.isPlaceholder(base)) clean else "$base\n\n$clean"
                container.repository.editMemoryText(id, text)
                container.enrichmentQueue.afterFastPass(id)
            }
        }
        finish()
    }

    @Suppress("DEPRECATION")
    private fun parse(intent: Intent?): SharePayload? {
        val action = intent?.action ?: return null
        if (action == Intent.ACTION_PROCESS_TEXT) {
            // Text-selection toolbar: save the highlighted text as a note. Kist never hands text back, so the
            // caller's selection stays untouched (no setResult) even when it is editable.
            val selection = SharedText.fromSelection(intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT))
            return if (selection.isEmpty()) null else SharePayload(selection, emptyList())
        }
        if (action != Intent.ACTION_SEND && action != Intent.ACTION_SEND_MULTIPLE) return null
        val text = SharedText.fromShare(
            // Styled text arrives as a CharSequence that is not a String; getStringExtra returns null for it.
            subject = intent.getCharSequenceExtra(Intent.EXTRA_SUBJECT)?.toString(),
            body = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
        )
        val uris = if (action == Intent.ACTION_SEND_MULTIPLE) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
            }.orEmpty()
        } else {
            listOfNotNull(
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
            )
        }
        return if (text.isEmpty() && uris.isEmpty()) null else SharePayload(text, uris.take(MAX_ITEMS), itemCount = uris.size)
    }

    private companion object {
        const val KEY_SAVED_IDS = "saved_ids"
        const val KEY_NOTE = "note"
        const val MAX_ITEMS = 100
    }
}
