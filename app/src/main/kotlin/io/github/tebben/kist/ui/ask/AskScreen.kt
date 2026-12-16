package io.github.tebben.kist.ui.ask

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.tebben.kist.core.model.AskResult
import io.github.tebben.kist.core.model.SourceCitation
import io.github.tebben.kist.core.model.Space
import io.github.tebben.kist.ui.components.KistMarkTile
import io.github.tebben.kist.ui.components.LocalMemoryThumbnail
import io.github.tebben.kist.ui.components.SendArrowGlyph
import io.github.tebben.kist.ui.components.SpaceInlineMarker
import io.github.tebben.kist.ui.theme.KistSpacing
import io.github.tebben.kist.ui.theme.LocalKistColors
import java.io.File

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
    modifier: Modifier = Modifier
) {
    val colors = LocalKistColors.current
    var scopeMenuExpanded by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val pendingQuestion = pendingAsk?.question
    LaunchedEffect(answers.size, pendingQuestion) {
        // Items: one per answer, plus the pending card; the empty-state card is hidden while pending.
        val lastIndex = answers.size + (if (pendingQuestion != null) 1 else 0) - 1
        if (lastIndex > 0) listState.animateScrollToItem(lastIndex)
    }

    Column(modifier = modifier.fillMaxSize().background(colors.canvas)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = KistSpacing.screenPad, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                KistMarkTile(borderColor = colors.border)
                Text(
                    text = "ask",
                    style = MaterialTheme.typography.headlineSmall,
                    color = colors.ink
                )
            }
            Box {
                Surface(
                    modifier = Modifier.clickable { scopeMenuExpanded = true },
                    shape = RoundedCornerShape(7.dp),
                    color = colors.card,
                    border = BorderStroke(1.dp, colors.border)
                ) {
                    Text(
                        text = "${selectedScopeSpace?.code ?: "ALL SPACES"} ▾",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.ink,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                    )
                }
                DropdownMenu(
                    expanded = scopeMenuExpanded,
                    onDismissRequest = { scopeMenuExpanded = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("ALL SPACES", style = MaterialTheme.typography.labelSmall) },
                        onClick = {
                            scopeMenuExpanded = false
                            onSelectScope(null)
                        }
                    )
                    spaces.forEach { space ->
                        DropdownMenuItem(
                            text = { Text("${space.code} · ${space.name}", style = MaterialTheme.typography.labelSmall) },
                            onClick = {
                                scopeMenuExpanded = false
                                onSelectScope(space)
                            }
                        )
                    }
                }
            }
        }
        HorizontalDivider(thickness = 1.dp, color = colors.border)

        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = KistSpacing.screenPad, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (answers.isEmpty() && pendingAsk == null) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(colors.card)
                            .border(1.dp, colors.border, RoundedCornerShape(8.dp))
                            .padding(horizontal = KistSpacing.cardPadH, vertical = KistSpacing.cardPadV),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "LOCAL ARCHIVE RECALL",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.signal,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Ask about facts, dates, receipts, photos, or screenshots captured in your archive.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.muted
                        )
                    }
                }
            }

            items(answers) { item ->
                AnswerCardBlock(
                    result = item.result,
                    steps = item.steps,
                    onClickCitation = onClickCitation,
                    resolveMediaFile = resolveMediaFile
                )
                Spacer(Modifier.height(10.dp))
                HorizontalDivider(thickness = 1.dp, color = colors.border)
            }

            pendingAsk?.let { pending ->
                item(key = "pending-${pending.startedAtMs}") {
                    PendingAnswerCard(pending)
                }
            }
        }

        // Query Instrument Bar (no microphone icon)
        HorizontalDivider(thickness = 1.dp, color = colors.border)
        val canQuery = queryText.isNotBlank() && !isQuerying
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.canvas)
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.recessed)
                    .border(1.dp, colors.border, RoundedCornerShape(10.dp))
                    .padding(start = 14.dp, end = 6.dp, top = 7.dp, bottom = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    if (queryText.isEmpty()) {
                        Text(
                            text = if (isQuerying) "Working on your question…" else "Query your archive...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.muted
                        )
                    }
                    BasicTextField(
                        value = queryText,
                        onValueChange = onQueryTextChange,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.ink),
                        cursorBrush = SolidColor(colors.signal),
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Sentences,
                            imeAction = ImeAction.Send
                        ),
                        keyboardActions = KeyboardActions(
                            onSend = { if (canQuery) onSubmitQuery(queryText) }
                        ),
                        maxLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (canQuery) colors.signal else colors.border)
                        .clickable(enabled = canQuery) { onSubmitQuery(queryText) },
                    contentAlignment = Alignment.Center
                ) {
                    SendArrowGlyph(color = colors.onSignal, size = 16.dp)
                }
            }
        }
    }
}

@Composable
private fun AnswerCardBlock(
    result: AskResult,
    steps: List<AskStep>,
    onClickCitation: (Long) -> Unit,
    resolveMediaFile: (String?) -> File?
) {
    val colors = LocalKistColors.current
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = result.question,
            style = MaterialTheme.typography.titleMedium,
            color = colors.ink
        )
        CitedAnswerText(
            answer = result.answer,
            citations = result.citations,
            onClickCitation = onClickCitation
        )
        if (result.usedDateMath) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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

        AskTimingFooter(steps)

        result.citations.forEach { cite ->
            EvidenceCard(
                citation = cite,
                mediaFile = resolveMediaFile(cite.mediaRelPath),
                onClick = { onClickCitation(cite.memoryId) }
            )
        }
    }
}

@Composable
private fun EvidenceCard(
    citation: SourceCitation,
    mediaFile: File?,
    onClick: () -> Unit
) {
    val colors = LocalKistColors.current
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(8.dp),
        color = colors.card,
        border = BorderStroke(1.dp, colors.border)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = KistSpacing.cardPadH, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (mediaFile != null) {
                LocalMemoryThumbnail(
                    file = mediaFile,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(5.dp))
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${citation.memoryCode} · ${citation.capturedDate}",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.muted
                    )
                    SpaceInlineMarker(citation.space)
                }
                Text(
                    text = citation.title,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.ink,
                    fontWeight = FontWeight.SemiBold,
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
}
