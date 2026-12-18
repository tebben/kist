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
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.unit.sp
import io.github.tebben.kist.KistApplication
import io.github.tebben.kist.KistContainer
import io.github.tebben.kist.MainActivity
import io.github.tebben.kist.core.model.CapturePlaceholders
import io.github.tebben.kist.core.model.DuplicateMatch
import io.github.tebben.kist.core.model.EnrichmentStatus
import io.github.tebben.kist.core.model.MemoryKind
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.core.model.SharedText
import io.github.tebben.kist.ui.components.ActivityMeter
import io.github.tebben.kist.ui.components.DotMatrixText
import io.github.tebben.kist.ui.components.KeyCap
import io.github.tebben.kist.ui.components.Led
import io.github.tebben.kist.ui.components.shortType
import io.github.tebben.kist.ui.components.slotNumber
import io.github.tebben.kist.ui.theme.KistSpacing
import io.github.tebben.kist.ui.theme.KistTheme
import io.github.tebben.kist.ui.theme.isDark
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
            val themeMode by container.themeMode.collectAsState()
            KistTheme(darkTheme = themeMode.isDark()) {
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
    val ready = saved || saveFailed
    val reading = saved && (records.isEmpty() || records.any { it.derived.status == EnrichmentStatus.PENDING })
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.45f))
            .clickable(
                enabled = ready,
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
                .padding(KistSpacing.screenPad)
                .clip(RoundedCornerShape(10.dp))
                .background(colors.canvas)
                .border(1.dp, colors.border, RoundedCornerShape(10.dp))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { /* swallow taps inside the sheet */ }
                .padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(KistSpacing.cardGap)
        ) {
            SaveDisplay(
                saved = saved,
                saveFailed = saveFailed,
                count = savedIds?.size ?: 0,
                reading = reading
            )
            records.forEach { record ->
                SavedSlot(record = record, duplicates = duplicates[record.raw.id].orEmpty())
            }
            if (savedIds?.size == 1) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(colors.recessed)
                        .border(1.dp, colors.border, RoundedCornerShape(8.dp))
                        .padding(horizontal = 12.dp, vertical = 11.dp)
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
                horizontalArrangement = Arrangement.spacedBy(KistSpacing.cardGap)
            ) {
                KeyCap(
                    color = colors.ink,
                    armed = false,
                    enabled = ready,
                    onClick = { onOpenKist(note) },
                    modifier = Modifier.weight(1f).height(48.dp),
                    number = "01",
                    showLed = false
                ) { ink ->
                    Text("open kist", style = MaterialTheme.typography.labelMedium, color = ink, fontWeight = FontWeight.Bold)
                }
                KeyCap(
                    color = colors.signal,
                    armed = ready,
                    enabled = ready,
                    onClick = { onDone(note) },
                    modifier = Modifier.weight(1f).height(48.dp),
                    number = "02"
                ) { ink ->
                    Text("done", style = MaterialTheme.typography.labelMedium, color = ink, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

/** K.01 display strip: dot-matrix SAVED / SAVING, a count and the activity meter while the fast pass reads. */
@Composable
private fun SaveDisplay(saved: Boolean, saveFailed: Boolean, count: Int, reading: Boolean) {
    val colors = LocalKistColors.current
    val shape = RoundedCornerShape(8.dp)
    val tint = if (saveFailed) colors.danger else colors.signal
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.display)
            .border(1.dp, colors.border, shape)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            DotMatrixText(
                text = when {
                    saveFailed -> "NO SAVE"
                    !saved -> "SAVING"
                    else -> "SAVED"
                },
                lit = if (saved && !saveFailed) colors.displayInk else tint,
                unlit = colors.displayDim,
                pitch = 3.dp,
                accentLastDot = if (saved && !saveFailed) colors.signal else null
            )
            Spacer(Modifier.weight(1f))
            Led(color = tint, blinking = !saved && !saveFailed || reading)
            Text(
                text = when {
                    saveFailed -> "UNSUPPORTED FILE"
                    !saved -> "WRITING"
                    count == 1 -> "1 MEM"
                    else -> "$count MEMS"
                },
                style = MaterialTheme.typography.labelSmall,
                color = colors.displayMuted,
                fontWeight = FontWeight.SemiBold
            )
        }
        if (!saveFailed && (!saved || reading)) {
            ActivityMeter(busy = true, color = colors.signal, bars = 32)
        } else {
            Text(
                text = if (saveFailed) "NOTHING WAS STORED" else "LOCAL · INDEXED · BACK TO YOUR APP",
                style = MaterialTheme.typography.labelSmall,
                color = colors.displayInk,
                maxLines = 1
            )
        }
    }
}

/** Compact memory slot: MEM number column | type code + preview; duplicate hints in yellow (find colour). */
@Composable
private fun SavedSlot(record: MemoryRecord, duplicates: List<DuplicateMatch>) {
    val colors = LocalKistColors.current
    val shape = RoundedCornerShape(8.dp)
    val pending = record.derived.status == EnrichmentStatus.PENDING
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .clip(shape)
            .background(colors.card)
            .border(1.dp, if (pending) colors.signal.copy(alpha = 0.6f) else colors.border, shape)
    ) {
        Column(
            modifier = Modifier.width(64.dp).padding(start = 10.dp, top = 9.dp, bottom = 9.dp),
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            Text("MEM", style = MaterialTheme.typography.labelSmall, color = if (pending) colors.signal else colors.muted)
            Text(
                text = slotNumber(record.raw.code),
                style = MaterialTheme.typography.titleLarge.copy(fontSize = 17.sp),
                color = if (pending) colors.signal else colors.ink,
                maxLines = 1,
                softWrap = false
            )
        }
        Box(Modifier.width(1.dp).fillMaxHeight().background(colors.border))
        Column(
            modifier = Modifier.weight(1f).padding(horizontal = 11.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = typeCode(record),
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, letterSpacing = 0.7.sp),
                color = if (pending) colors.signal else colors.muted
            )
            Text(
                text = record.raw.mediaName ?: record.raw.text,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            duplicates.forEach { match ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Led(color = colors.find, size = 5.dp)
                    Text(
                        text = "LOOKS LIKE ${match.record.raw.code} · ${match.reason.label}",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.find,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/** `READING…` until the fast pass has typed it, then NOTE or the short media code (PHOTO, RCPT, …). */
private fun typeCode(record: MemoryRecord): String = when {
    record.derived.status == EnrichmentStatus.PENDING -> "READING…"
    record.raw.kind == MemoryKind.FACT -> record.mediaType?.let { shortType(it) } ?: "NOTE"
    else -> record.mediaType?.let { shortType(it) } ?: "IMAGE"
}
