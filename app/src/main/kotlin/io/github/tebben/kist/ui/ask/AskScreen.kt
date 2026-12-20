package io.github.tebben.kist.ui.ask

import io.github.tebben.kist.ui.components.MemoryText
import io.github.tebben.kist.core.model.KistClock
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.luminance
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.ui.components.MemoryCardView
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import io.github.tebben.kist.core.model.AskResult
import io.github.tebben.kist.core.model.SourceCitation
import io.github.tebben.kist.core.model.Space
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.ui.unit.sp
import io.github.tebben.kist.ui.components.KistMarkTile
import io.github.tebben.kist.ui.components.LocalMemoryThumbnail
import io.github.tebben.kist.ui.components.Op1CircleKey
import io.github.tebben.kist.ui.components.Op1OledTextField
import io.github.tebben.kist.ui.components.Op1OledTile
import io.github.tebben.kist.ui.components.Op1PillKey
import io.github.tebben.kist.ui.components.Op1SeamWidth
import io.github.tebben.kist.ui.components.Op1TileCorner
import io.github.tebben.kist.ui.components.ScrollDetentEffect
import io.github.tebben.kist.ui.components.SendArrowGlyph
import io.github.tebben.kist.ui.components.StopSquareGlyph
import io.github.tebben.kist.ui.components.SpaceInlineMarker
import io.github.tebben.kist.ui.components.op1Palette
import io.github.tebben.kist.ui.components.op1ReelBackground
import io.github.tebben.kist.ui.components.op1TopCatchlight
import io.github.tebben.kist.ui.components.registerComposerTouchZone
import io.github.tebben.kist.ui.components.rememberKeyboardDismiss
import io.github.tebben.kist.ui.components.rememberKistHaptics
import io.github.tebben.kist.ui.components.rememberScrollToDismissConnection
import io.github.tebben.kist.ui.theme.KistSpacing
import io.github.tebben.kist.ui.theme.LocalKistColors
import androidx.compose.ui.text.style.TextAlign
import io.github.tebben.kist.core.engine.ModelCatalog
import io.github.tebben.kist.core.model.EuropeanFormat
import java.io.File
import java.time.Instant
import java.time.format.DateTimeFormatter

/**
 * Ask as an instrument transcript: each question is a right-aligned blue query slip (a time rule marks the start
 * of a burst), each reply a full-width hairline panel with the grounded answer and one footer line: sources,
 * model and time, and the save key. While
 * a question runs, the reply panel shows the live step timeline (search, model load, answer) inline.
 */
@Composable
fun AskScreen(
    answers: List<AnsweredAsk>,
    spaces: List<Space>,
    selectedScopeSpace: Space?,
    queryText: String,
    isQuerying: Boolean,
    pendingAsk: PendingAsk?,
    onQueryTextChange: (String) -> Unit,
    onSelectScope: (Space?) -> Unit,
    onSubmitQuery: (String) -> Unit,
    onClickCitation: (Long) -> Unit,
    resolveMediaFile: (String?) -> File?,
    modifier: Modifier = Modifier,
    /** Clears the active conversation so the next question starts fresh. */
    onNewConversation: () -> Unit = {},
    /** Saves answer number `index` (0-based) as a normal memory. */
    onSaveAnswer: (Int) -> Unit = {},
    /** Full memories for the sources drawer, so they render as the same slots as Stream and Vault. */
    loadSourceRecords: suspend (List<Long>) -> List<MemoryRecord> = { emptyList() },
    /** Reports 0..1 scroll progress so the right aluminum tape rail playhead tracks Ask scrolling live. */
    onScrollProgressChange: (Float) -> Unit = {},
    /** Cancels the currently running Ask generation. */
    onCancelQuery: () -> Unit = {}
) {
    val colors = LocalKistColors.current
    val listState = rememberLazyListState()
    ScrollDetentEffect(listState)
    val dismissKeyboard = rememberKeyboardDismiss()
    var isComposerFocused by remember { mutableStateOf(false) }
    val scrollDismissConnection = rememberScrollToDismissConnection(
        isInputFocused = { isComposerFocused },
        onDismiss = dismissKeyboard
    )
    LaunchedEffect(listState) {
        snapshotFlow {
            val info = listState.layoutInfo
            val total = info.totalItemsCount
            val visibleCount = info.visibleItemsInfo.size
            val maxFirst = (total - visibleCount).coerceAtLeast(1)
            val firstSize = info.visibleItemsInfo.firstOrNull()?.size?.coerceAtLeast(1) ?: 1
            val exactFirst = listState.firstVisibleItemIndex +
                (listState.firstVisibleItemScrollOffset.toFloat() / firstSize).coerceIn(0f, 1f)
            if (total <= visibleCount) 0f else (exactFirst / maxFirst).coerceIn(0f, 1f)
        }
            .distinctUntilChanged()
            .collect(onScrollProgressChange)
    }
    val pendingQuestion = pendingAsk?.question
    LaunchedEffect(answers.size, pendingQuestion) {
        // One item per exchange, plus the pending exchange; follow the newest one like a chat log.
        val lastIndex = answers.size + (if (pendingQuestion != null) 1 else 0) - 1
        if (lastIndex > 0) listState.animateScrollToItem(lastIndex)
    }

    val palette = op1Palette()
    Column(
        modifier = modifier.fillMaxSize().background(palette.seam),
        verticalArrangement = Arrangement.spacedBy(Op1SeamWidth)
    ) {
        if (answers.isNotEmpty() || pendingAsk != null) {
            ConversationBar(
                turns = answers.size + (if (pendingAsk != null) 1 else 0),
                canReset = !isQuerying,
                onNewConversation = onNewConversation
            )
        }

        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(2.dp))
                .op1ReelBackground(palette)
                .nestedScroll(scrollDismissConnection),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            if (answers.isEmpty() && pendingAsk == null) {
                item(key = "empty") {
                    EmptyTranscript(onPickSuggestion = onQueryTextChange)
                }
            }

            itemsIndexed(answers) { index, item ->
                Exchange(
                    question = item.result.question,
                    askedAtMs = item.askedAtMs.takeIf { showsClock(it, answers.getOrNull(index - 1)?.askedAtMs) },
                    replyLabel = modelName(item.result.usedModelId),
                    working = false
                ) {
                    AnswerBody(
                        result = item.result,
                        steps = item.steps,
                        index = index + 1,
                        savedAs = item.savedAs,
                        onSave = { onSaveAnswer(index) },
                        onClickCitation = onClickCitation,
                        resolveMediaFile = resolveMediaFile,
                        loadSourceRecords = loadSourceRecords
                    )
                }
            }

            pendingAsk?.let { pending ->
                item(key = "pending-${pending.startedAtMs}") {
                    Exchange(
                        question = pending.question,
                        askedAtMs = pending.startedAtMs.takeIf { showsClock(it, answers.lastOrNull()?.askedAtMs) },
                        replyLabel = "WORKING",
                        working = true
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = KistSpacing.cardPadH, vertical = KistSpacing.cardPadV),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            // Streamed answer: words appear as Gemma writes them; citations become links
                            // once the reply is complete.
                            if (pending.partialAnswer.isNotBlank()) {
                                MemoryText(
                                    text = CitationText.withoutStamps(pending.partialAnswer),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.ink
                                )
                            }
                            PendingStepTimeline(pending = pending)
                        }
                    }
                }
            }
        }

        Composer(
            spaces = spaces,
            selectedScopeSpace = selectedScopeSpace,
            onSelectScope = onSelectScope,
            queryText = queryText,
            isQuerying = isQuerying,
            hasConversation = answers.isNotEmpty(),
            onQueryTextChange = onQueryTextChange,
            onSubmitQuery = onSubmitQuery,
            onCancelQuery = onCancelQuery,
            onFocusChanged = { isComposerFocused = it },
            onDismissKeyboard = dismissKeyboard
        )
    }
}

/** Scope selector pill inside the OP-1 Ask deck. */
@Composable
private fun ScopeKey(
    spaces: List<Space>,
    selectedScopeSpace: Space?,
    onSelectScope: (Space?) -> Unit
) {
    val colors = LocalKistColors.current
    val haptics = rememberKistHaptics()
    var scopeMenuExpanded by remember { mutableStateOf(false) }
    Box {
        Op1PillKey(
            onClick = { scopeMenuExpanded = true },
            dotColor = selectedScopeSpace?.let { Color(it.colorHex) } ?: colors.ask,
            dotBright = selectedScopeSpace != null,
            height = 48.dp,
            pillHeight = 36.dp,
            onHaptic = { it.tick() },
            modifier = Modifier.width(74.dp)
        ) { ink ->
            Text(
                text = selectedScopeSpace?.code ?: "ALL",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                color = ink,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            Text(text = "▾", style = MaterialTheme.typography.labelSmall, color = ink)
        }
        DropdownMenu(
            expanded = scopeMenuExpanded,
            onDismissRequest = { scopeMenuExpanded = false }
        ) {
            DropdownMenuItem(
                text = { Text("ALL SPACES", style = MaterialTheme.typography.labelSmall) },
                onClick = {
                    haptics.tick()
                    scopeMenuExpanded = false
                    onSelectScope(null)
                }
            )
            spaces.forEach { space ->
                DropdownMenuItem(
                    text = { Text("${space.code} · ${space.name}", style = MaterialTheme.typography.labelSmall) },
                    onClick = {
                        haptics.tick()
                        scopeMenuExpanded = false
                        onSelectScope(space)
                    }
                )
            }
        }
    }
}

/** One question/reply pair of the transcript. */
@Composable
private fun Exchange(
    question: String,
    askedAtMs: Long?,
    replyLabel: String,
    working: Boolean,
    reply: @Composable () -> Unit
) {
    val colors = LocalKistColors.current
    val time = askedAtMs?.let(::formatClock)
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Query slip: right-aligned, recessed, hairline. Square-cornered like a printed label, not a bubble.
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // No "YOU" label: the blue slip on the right already says who is asking. The clock shows once
            // per burst of questions, as a rule across the transcript.
            if (time != null) TimeRule(time)
            Box(
                modifier = Modifier
                    .widthIn(max = 320.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(colors.ask)
                    .padding(horizontal = 12.dp, vertical = 9.dp)
            ) {
                Text(
                    text = question,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onKey,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val palette = op1Palette()
            val isLight = palette.tileFlat.luminance() > 0.5f
            // A finished reply names its model in the footer; only a reply in progress gets a label.
            if (working) TurnLabel(text = "KIST · $replyLabel", led = colors.ask, blinking = true)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(Op1TileCorner))
                    .background(palette.tileFlat)
                    .op1TopCatchlight(isLight)
                    .border(1.dp, palette.seam.copy(alpha = if (isLight) 0.25f else 0.85f), RoundedCornerShape(Op1TileCorner))
            ) {
                reply()
            }
        }
    }
}

/** `19:21 ────────`: the time a burst of questions started, across the full width. */
@Composable
private fun TimeRule(time: String) {
    val colors = LocalKistColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(text = time, style = MaterialTheme.typography.labelSmall, color = colors.muted)
        HorizontalDivider(modifier = Modifier.weight(1f), thickness = 1.dp, color = colors.border)
    }
}

/** Mono turn label with an optional status LED (green = answered, orange blinking = working). */
@Composable
private fun TurnLabel(text: String, led: Color?, blinking: Boolean = false) {
    val colors = LocalKistColors.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (led != null) {
            val ledAlpha = if (blinking) {
                val transition = rememberInfiniteTransition(label = "led")
                transition.animateFloat(
                    initialValue = 1f,
                    targetValue = 0.25f,
                    animationSpec = infiniteRepeatable(tween(600, easing = LinearEasing), RepeatMode.Reverse),
                    label = "ledAlpha"
                ).value
            } else {
                1f
            }
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .alpha(ledAlpha)
                    .clip(RoundedCornerShape(1.5.dp))
                    .background(led)
            )
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = colors.muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun AnswerBody(
    result: AskResult,
    steps: List<AskStep>,
    /** Q01, Q02…: leads the footer, before the step timings. */
    index: Int,
    savedAs: String?,
    onSave: () -> Unit,
    onClickCitation: (Long) -> Unit,
    resolveMediaFile: (String?) -> File?,
    loadSourceRecords: suspend (List<Long>) -> List<MemoryRecord>
) {
    val colors = LocalKistColors.current
    Column(
        modifier = Modifier.padding(horizontal = KistSpacing.cardPadH, vertical = KistSpacing.cardPadV),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Stamps leave the sentence; the sources row under the answer names the cited memories.
        // Lists and bold the model writes are rendered; links and phone numbers open, dates stay text.
        MemoryText(
            text = CitationText.withoutStamps(result.answer),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.ink
        )
        if (result.usedDateMath) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(colors.recessed)
                    .border(1.dp, colors.border, RoundedCornerShape(4.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    text = "DATE MATH",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.muted,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }

    HorizontalDivider(thickness = 1.dp, color = colors.border)
    ReplyFooter(
        result = result,
        steps = steps,
        index = index,
        savedAs = savedAs,
        onSave = onSave,
        onClickCitation = onClickCitation,
        resolveMediaFile = resolveMediaFile,
        loadSourceRecords = loadSourceRecords
    )
}

/**
 * One footer line under an answer: `■ MEM·011 012 013 +2 ▾ … GEMMA 4 E2B · 3,3 s [+ SAVE]`. Tapping the source
 * codes opens the drawer below it: the cited memories as the same K.01 slots Stream and Vault use (a compact row
 * until the full memory has loaded), then the per-step timings (`Q01 · SEARCH 0,4 s · ANSWER 2,9 s`).
 */
@Composable
private fun ReplyFooter(
    result: AskResult,
    steps: List<AskStep>,
    index: Int,
    savedAs: String?,
    onSave: () -> Unit,
    onClickCitation: (Long) -> Unit,
    resolveMediaFile: (String?) -> File?,
    loadSourceRecords: suspend (List<Long>) -> List<MemoryRecord>
) {
    val colors = LocalKistColors.current
    var open by rememberSaveable(result.question, result.answer) { mutableStateOf(false) }
    val hasSources = result.citations.isNotEmpty()
    val ids = result.citations.map { it.memoryId }
    val records by produceState<Map<Long, MemoryRecord>>(emptyMap(), open, ids) {
        if (open) value = runCatching { loadSourceRecords(ids) }.getOrDefault(emptyList()).associateBy { it.raw.id }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.recessed)
            .padding(start = 4.dp, end = KistSpacing.cardPadH),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(4.dp))
                .clickable(enabled = hasSources) { open = !open }
                .padding(horizontal = 8.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(Modifier.size(6.dp).clip(RoundedCornerShape(1.5.dp)).background(if (hasSources) colors.ask else colors.muted))
            Text(
                text = if (hasSources) SourceCodes.summary(result.citations.map { it.memoryCode }) else "NO SOURCE",
                style = MaterialTheme.typography.labelSmall,
                color = if (hasSources) colors.ask else colors.muted,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
            if (hasSources) {
                Text(
                    text = if (open) "▴" else "▾",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.muted
                )
            }
        }
        Text(
            text = replySummary(result, steps),
            style = MaterialTheme.typography.labelSmall,
            color = colors.muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f)
        )
        SaveKey(savedAs = savedAs, onSave = onSave)
    }
    if (open) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            result.citations.forEach { cite ->
                val record = records[cite.memoryId]
                if (record != null) {
                    MemoryCardView(
                        record = record,
                        mediaFile = resolveMediaFile(record.raw.mediaRelPath),
                        showTags = false,
                        onClick = { onClickCitation(cite.memoryId) }
                    )
                } else {
                    EvidenceRow(
                        citation = cite,
                        showDate = false,
                        mediaFile = resolveMediaFile(cite.mediaRelPath),
                        onClick = { onClickCitation(cite.memoryId) }
                    )
                }
            }
            AskTimingFooter(
                steps = steps,
                lead = "Q%02d".format(index),
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
            )
        }
    }
}

/** `GEMMA 4 E2B · 3,3 s`, or `RECALL · 0,5 s` when no model wrote the answer: what answered, and how long it took. */
private fun replySummary(result: AskResult, steps: List<AskStep>): String {
    val name = if (ModelCatalog.findById(result.usedModelId) != null) modelName(result.usedModelId) else "RECALL"
    val totalMs = steps.sumOf { it.durationMs ?: 0L }
    return if (steps.isEmpty()) name else "$name · ${EuropeanFormat.formatSeconds(totalMs)}"
}

/** `MEM·011 012 013 +2`: the first code in full, then only the numbers, at most [MAX_CODES]. */
internal object SourceCodes {
    const val MAX_CODES = 3

    fun summary(codes: List<String>): String {
        if (codes.isEmpty()) return ""
        val shown = codes.take(MAX_CODES).mapIndexed { i, code -> if (i == 0) code else code.substringAfterLast('·') }
        val more = codes.size - MAX_CODES
        return shown.joinToString(" ") + if (more > 0) " +$more" else ""
    }
}

/**
 * Footer key that keeps an answer as a normal memory (orange: a write). Once pressed it turns into a
 * read-only `SAVED · MEM·042` label.
 */
@Composable
private fun SaveKey(savedAs: String?, onSave: () -> Unit) {
    val colors = LocalKistColors.current
    val saved = savedAs != null
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .border(1.dp, if (saved) colors.border else colors.signal, RoundedCornerShape(4.dp))
            .clickable(enabled = !saved, onClick = onSave)
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Text(
            text = if (saved) "SAVED · $savedAs" else "+ SAVE",
            style = MaterialTheme.typography.labelSmall,
            color = if (saved) colors.muted else colors.signal,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}

/** Slim bar over the transcript: how long the conversation is, and the NEW key that clears it. */
@Composable
private fun ConversationBar(turns: Int, canReset: Boolean, onNewConversation: () -> Unit) {
    val colors = LocalKistColors.current
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = KistSpacing.screenPad, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TurnLabel(
                text = "%02d %s".format(turns, if (turns == 1) "TURN" else "TURNS"),
                led = colors.ask
            )
            Box(
                modifier = Modifier
                    .height(30.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(colors.card)
                    .border(1.dp, colors.border, RoundedCornerShape(6.dp))
                    .clickable(enabled = canReset, onClick = onNewConversation)
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "+ NEW",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (canReset) colors.ink else colors.muted,
                    fontWeight = FontWeight.Bold
                )
            }
        }
        HorizontalDivider(thickness = 1.dp, color = colors.border)
    }
}

@Composable
private fun EvidenceRow(
    citation: SourceCitation,
    showDate: Boolean,
    mediaFile: File?,
    onClick: () -> Unit
) {
    val colors = LocalKistColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = KistSpacing.cardPadH, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (mediaFile != null) {
            LocalMemoryThumbnail(
                file = mediaFile,
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(5.dp))
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (showDate) "${citation.memoryCode} · ${citation.capturedDate}" else citation.memoryCode,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.ask
                )
                SpaceInlineMarker(citation.space)
            }
            Text(
                text = citation.title,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            text = "↗",
            style = MaterialTheme.typography.labelMedium,
            color = colors.muted,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun EmptyTranscript(onPickSuggestion: (String) -> Unit) {
    val colors = LocalKistColors.current
    val palette = op1Palette()
    val isLight = palette.tileFlat.luminance() > 0.5f
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Op1TileCorner))
            .background(palette.tileFlat)
            .op1TopCatchlight(isLight)
            .border(1.dp, palette.seam.copy(alpha = if (isLight) 0.25f else 0.85f), RoundedCornerShape(Op1TileCorner))
    ) {
        Column(
            modifier = Modifier.padding(horizontal = KistSpacing.cardPadH, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            TurnLabel(text = "KIST · LOCAL ARCHIVE RECALL", led = colors.ledGreen)
            Text(
                text = "Ask about facts, dates, receipts, photos or screenshots in your archive. " +
                    "Everything runs on this phone, and every answer cites its sources.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.muted
            )
        }
        HorizontalDivider(thickness = 1.dp, color = colors.border)
        Text(
            text = "TRY",
            style = MaterialTheme.typography.labelSmall,
            color = colors.muted,
            modifier = Modifier.padding(start = KistSpacing.cardPadH, top = 10.dp, bottom = 2.dp)
        )
        SUGGESTIONS.forEach { suggestion ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onPickSuggestion(suggestion) }
                    .padding(horizontal = KistSpacing.cardPadH, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "›",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.ask,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = suggestion,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.ink
                )
            }
        }
        Box(Modifier.padding(bottom = 6.dp))
    }
}

/** OP-1 Field Neumorphic Ask composer: scope pill, flush OLED question window, circular send key. No microphone. */
@Composable
private fun Composer(
    spaces: List<Space>,
    selectedScopeSpace: Space?,
    onSelectScope: (Space?) -> Unit,
    queryText: String,
    isQuerying: Boolean,
    hasConversation: Boolean,
    onQueryTextChange: (String) -> Unit,
    onSubmitQuery: (String) -> Unit,
    onCancelQuery: () -> Unit,
    onFocusChanged: (Boolean) -> Unit,
    onDismissKeyboard: () -> Unit
) {
    val colors = LocalKistColors.current
    val haptics = rememberKistHaptics()
    val canQuery = queryText.isNotBlank() && !isQuerying
    fun submitQuery() {
        if (!canQuery) return
        haptics.confirm()
        val question = queryText
        onDismissKeyboard()
        onSubmitQuery(question)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .registerComposerTouchZone(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Op1SeamWidth)
    ) {
        ScopeKey(spaces, selectedScopeSpace, onSelectScope)
        Op1OledTile(
            accentColor = colors.ask,
            busy = isQuerying,
            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Text(
                    text = "›",
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (isQuerying) colors.displayMuted else colors.ask,
                    fontWeight = FontWeight.Bold
                )
                Box(modifier = Modifier.weight(1f)) {
                    if (queryText.isEmpty()) {
                        Text(
                            text = when {
                                isQuerying -> "Kist is working on your question…"
                                hasConversation -> "Ask a follow-up"
                                else -> "Ask your archive"
                            },
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp),
                            color = colors.displayMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Op1OledTextField(
                        value = queryText,
                        onValueChange = onQueryTextChange,
                        cursorColor = colors.ask,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            color = colors.displayInk,
                            fontSize = 13.5.sp,
                            lineHeight = 19.sp
                        ),
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Sentences,
                            imeAction = ImeAction.Send
                        ),
                        keyboardActions = KeyboardActions(
                            onSend = { submitQuery() }
                        ),
                        maxLines = 4,
                        onFocusChanged = onFocusChanged,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
        if (isQuerying) {
            Op1CircleKey(
                onClick = onCancelQuery,
                description = "Stop answering",
                enabled = true,
                diameter = 34.dp,
                onHaptic = { it.reject() },
                modifier = Modifier.width(46.dp).fillMaxHeight().heightIn(min = 48.dp)
            ) { _ ->
                StopSquareGlyph(color = colors.signal, size = 14.dp)
            }
        } else {
            Op1CircleKey(
                onClick = ::submitQuery,
                description = "Send question",
                enabled = canQuery,
                diameter = 34.dp,
                onHaptic = { /* confirm haptic runs inside submitQuery */ },
                modifier = Modifier.width(46.dp).fillMaxHeight().heightIn(min = 48.dp)
            ) { ink ->
                SendArrowGlyph(color = if (canQuery) colors.ask else ink, size = 15.dp)
            }
        }
    }
}

/** A question shows its clock time only when it starts a new burst: the first, or 10+ min after the previous. */
private fun showsClock(askedAtMs: Long?, previousAskedAtMs: Long?): Boolean =
    askedAtMs != null && (previousAskedAtMs == null || askedAtMs - previousAskedAtMs >= CLOCK_GAP_MS)

private const val CLOCK_GAP_MS = 10 * 60_000L

private val CLOCK: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

private fun formatClock(epochMs: Long): String =
    CLOCK.format(Instant.ofEpochMilli(epochMs).atZone(KistClock.clock.zone))

private val SUGGESTIONS = listOf(
    "When is my next appointment?",
    "How much did I spend this month?",
    "What's the wifi password?"
)
