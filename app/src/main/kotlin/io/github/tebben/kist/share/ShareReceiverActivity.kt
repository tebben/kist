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
import io.github.tebben.kist.MainActivity
import io.github.tebben.kist.core.model.SharedText
import io.github.tebben.kist.ui.index.IndexShareSheet
import io.github.tebben.kist.ui.theme.KistTheme
import io.github.tebben.kist.ui.theme.isDark

/** What the Share Sheet handed over: optional text (subject + body) and zero or more attachments. */
data class SharePayload(
    val text: String,
    val uris: List<Uri>,
    /** How many attachments were shared, including any past the limit that are not in [uris]. */
    val itemCount: Int = uris.size
)

/**
 * Share Sheet and text-selection target that saves immediately, without opening Kist: the shared images and files
 * become one memory (or a note, for shared or highlighted text), indexing starts in the app scope, and a small sheet
 * shows the detected type, possible duplicates, whether several files belong together, and an optional note field.
 * **Done** (or tapping outside) returns to the app the user shared from; **Open Kist** opens the app.
 */
class ShareReceiverActivity : ComponentActivity() {

    private lateinit var saver: ShareSaver
    private var note by mutableStateOf("")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as KistApplication).container
        saver = ShareSaver(container)

        val restoredIds = savedInstanceState?.getLongArray(KEY_SAVED_IDS)?.toList()
        if (restoredIds != null) {
            saver.restore(restoredIds, savedInstanceState.getInt(KEY_CHOICES))
            note = savedInstanceState.getString(KEY_NOTE).orEmpty()
        } else if (savedInstanceState == null) {
            val payload = parse(intent)
            if (payload == null) {
                finish()
                return
            }
            saver.save(payload)
        }

        setContent {
            val themeMode by container.themeMode.collectAsState()
            val onDone = { finishWithNote() }
            val onOpenKist = {
                finishWithNote()
                startActivity(
                    Intent(this, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                )
            }
            KistTheme(darkTheme = themeMode.isDark()) {
                IndexShareSheet(
                    container = container,
                    darkTheme = themeMode.isDark(),
                    saver = saver,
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
        if (!isChangingConfigurations && !isFinishing) finishWithNote()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_NOTE, note)
        saver.savedIds?.let { outState.putLongArray(KEY_SAVED_IDS, it.toLongArray()) }
        outState.putInt(KEY_CHOICES, saver.choices)
    }

    private fun finishWithNote() {
        saver.addNote(note)
        note = ""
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
        const val KEY_CHOICES = "choices"
        const val KEY_NOTE = "note"
        const val MAX_ITEMS = 100
    }
}
