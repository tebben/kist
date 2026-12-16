package io.github.tebben.kist.share

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.tebben.kist.KistApplication
import io.github.tebben.kist.KistContainer
import io.github.tebben.kist.MainActivity
import io.github.tebben.kist.core.model.CapturePlaceholders
import io.github.tebben.kist.core.model.DuplicateMatch
import io.github.tebben.kist.core.model.EnrichmentStatus
import io.github.tebben.kist.core.model.MemoryKind
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.core.model.SharedText
import io.github.tebben.kist.ui.theme.KistSpacing
import io.github.tebben.kist.ui.theme.KistTheme
import io.github.tebben.kist.ui.theme.LocalKistColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the Share Sheet handed over: optional text (subject + body) and zero or more attachments. */
data class SharePayload(val text: String, val uris: List<Uri>)

/**
 * Share Sheet and text-selection target that saves immediately, without opening Kist: each shared image or
 * file becomes its own memory (or one note for shared or highlighted text), indexing starts in the app scope,
 * and a small sheet shows the detected type, possible duplicates, and an optional note field. **DONE** (or
 * tapping outside) returns to the app the user shared from; **OPEN KIST** jumps to the Stream.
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
            KistTheme {
                QuickSaveSheet(
                    container = container,
                    savedIds = savedIds,
                    saveFailed = saveFailed,
                    onDone = { note -> finishWithNote(container, note) },
                    onOpenKist = { note ->
                        finishWithNote(container, note)
                        startActivity(
                            Intent(this, MainActivity::class.java)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                        )
                    }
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

private const val POLL_MS = 700L
private const val POLL_MAX_ROUNDS = 40

@Composable
private fun QuickSaveSheet(
    container: KistContainer,
    savedIds: List<Long>?,
    saveFailed: Boolean,
    onDone: (note: String) -> Unit,
    onOpenKist: (note: String) -> Unit
) {
    val colors = LocalKistColors.current
    var note by rememberSaveable { mutableStateOf("") }
    var records by remember { mutableStateOf<List<MemoryRecord>>(emptyList()) }
    var duplicates by remember { mutableStateOf<Map<Long, List<DuplicateMatch>>>(emptyMap()) }

    // Follow the fast pass so the sheet can show the detected type and duplicate hints.
    LaunchedEffect(savedIds) {
        val ids = savedIds ?: return@LaunchedEffect
        repeat(POLL_MAX_ROUNDS) {
            records = container.repository.getRecordsByIds(ids)
            if (records.none { it.derived.status == EnrichmentStatus.PENDING }) {
                duplicates = ids.associateWith { container.repository.findDuplicates(it) }
                return@LaunchedEffect
            }
            delay(POLL_MS)
        }
    }

    val saved = savedIds != null
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.35f))
            .clickable(
                enabled = saved || saveFailed,
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { onDone(note) },
        contentAlignment = Alignment.BottomCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(12.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(colors.canvas)
                .border(1.dp, colors.border, RoundedCornerShape(10.dp))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { /* swallow taps inside the sheet */ }
                .padding(horizontal = KistSpacing.cardPadH, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = when {
                    saveFailed -> "NOTHING SAVED · UNSUPPORTED FILE TYPE"
                    !saved -> "SAVING TO KIST…"
                    savedIds.size == 1 -> "SAVED TO KIST"
                    else -> "SAVED ${savedIds.size} ITEMS TO KIST"
                },
                style = MaterialTheme.typography.labelMedium,
                color = if (saveFailed) colors.signal else colors.ink,
                fontWeight = FontWeight.Bold
            )
            records.forEach { record ->
                Text(
                    text = recordLine(record),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                duplicates[record.raw.id].orEmpty().forEach { match ->
                    Text(
                        text = "LOOKS LIKE ${match.record.raw.code} · ${match.reason.label}",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.signal,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
            if (savedIds?.size == 1) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(colors.recessed)
                        .border(1.dp, colors.border, RoundedCornerShape(8.dp))
                        .padding(horizontal = 12.dp, vertical = 9.dp)
                ) {
                    if (note.isEmpty()) {
                        Text(
                            text = "Add a note (optional)",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.muted
                        )
                    }
                    BasicTextField(
                        value = note,
                        onValueChange = { note = it },
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.ink),
                        cursorBrush = SolidColor(colors.signal),
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                SheetAction(label = "OPEN KIST", color = colors.muted, enabled = saved || saveFailed) { onOpenKist(note) }
                SheetAction(label = "DONE", color = colors.signal, enabled = saved || saveFailed) { onDone(note) }
            }
        }
    }
}

@Composable
private fun SheetAction(label: String, color: Color, enabled: Boolean, onClick: () -> Unit) {
    Text(
        text = label,
        style = MaterialTheme.typography.labelMedium,
        color = if (enabled) color else LocalKistColors.current.border,
        fontWeight = FontWeight.Bold,
        modifier = Modifier
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 4.dp)
    )
}

/** `MEM·021 · RECEIPT · factuur.pdf`, with `READING…` until the fast pass has typed it. */
private fun recordLine(record: MemoryRecord): String {
    val type = when {
        record.derived.status == EnrichmentStatus.PENDING -> "READING…"
        record.raw.kind == MemoryKind.FACT -> "NOTE"
        else -> record.mediaType?.label ?: "IMAGE"
    }
    val detail = record.raw.mediaName ?: record.raw.text
    return "${record.raw.code} · $type · $detail"
}
