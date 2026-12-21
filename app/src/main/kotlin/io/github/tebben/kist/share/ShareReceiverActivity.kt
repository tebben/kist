package io.github.tebben.kist.share

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.tebben.kist.KistApplication
import io.github.tebben.kist.KistContainer
import io.github.tebben.kist.MainActivity
import io.github.tebben.kist.core.model.CapturePlaceholders
import io.github.tebben.kist.core.model.SharedText
import io.github.tebben.kist.ui.index.IndexShareSheet
import io.github.tebben.kist.ui.theme.KistTheme
import io.github.tebben.kist.ui.theme.isDark
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the Share Sheet handed over: optional text (subject + body) and zero or more attachments. */
data class SharePayload(val text: String, val uris: List<Uri>)

/**
 * Share Sheet and text-selection target that saves immediately, without opening Kist: each shared image or
 * file becomes its own memory (or one note for shared or highlighted text), indexing starts in the app scope,
 * and a small sheet shows the detected type, possible duplicates, and an optional note field. **DONE** (or
 * tapping outside) returns to the app the user shared from; **Open Kist** opens the app.
 */
class ShareReceiverActivity : ComponentActivity() {

    private var savedIds by mutableStateOf<List<Long>?>(null)
    private var saveFailed by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as KistApplication).container

        val restoredIds = savedInstanceState?.getLongArray(KEY_SAVED_IDS)?.toList()
        if (restoredIds != null) {
            savedIds = restoredIds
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
            val onDone = { note: String -> finishWithNote(container, note) }
            val onOpenKist = { note: String ->
                finishWithNote(container, note)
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
                    onDone = onDone,
                    onOpenKist = onOpenKist
                )
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        savedIds?.let { outState.putLongArray(KEY_SAVED_IDS, it.toLongArray()) }
    }

    /**
     * Copies everything while the share grant is valid, then indexes in the app scope so dismissing the sheet
     * never cancels the work. The repository also queues `EnrichmentWorker` as a safety net.
     */
    private fun save(container: KistContainer, payload: SharePayload) {
        container.appScope.launch {
            val repository = container.repository
            val records = if (payload.uris.isEmpty()) {
                listOfNotNull(repository.captureQuickMemory(rawText = payload.text))
            } else {
                payload.uris.mapNotNull { uri -> repository.captureQuickMemory(rawText = payload.text, mediaUri = uri) }
            }
            withContext(Dispatchers.Main) {
                savedIds = records.map { it.raw.id }
                saveFailed = records.isEmpty()
            }
            // Shared notes and links get the phone's location when the user turned that on (ADR 0013); shared
            // images keep only their own GPS tags, since the phone's position says nothing about an old photo.
            if (payload.uris.isEmpty()) {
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
    private fun finishWithNote(container: KistContainer, note: String) {
        val id = savedIds?.singleOrNull()
        val clean = note.trim()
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
            subject = intent.getStringExtra(Intent.EXTRA_SUBJECT),
            body = intent.getStringExtra(Intent.EXTRA_TEXT)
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
        }.take(MAX_ITEMS)
        return if (text.isEmpty() && uris.isEmpty()) null else SharePayload(text, uris)
    }

    private companion object {
        const val KEY_SAVED_IDS = "saved_ids"
        const val MAX_ITEMS = 20
    }
}
