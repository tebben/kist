package io.github.tebben.kist.ui.engine

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.tebben.kist.core.model.LocalModelInfo
import io.github.tebben.kist.core.model.ModelStatus
import io.github.tebben.kist.ui.components.SectionHeader
import io.github.tebben.kist.ui.theme.LocalKistColors

/** Renders a task section header followed by every model card assigned to that role. */
@Composable
fun ModelTaskGroup(
    number: String,
    title: String,
    requirementTag: String,
    fallbackLabel: String,
    description: String,
    roleModels: List<LocalModelInfo>,
    onDownload: (String) -> Unit,
    onImportFile: (String) -> Unit,
    onCancel: (String) -> Unit,
    onSelect: (String) -> Unit,
    onLoad: (String) -> Unit,
    onUnload: (String) -> Unit,
    onDelete: (String) -> Unit
) {
    val (statusSummary, statusActive) = taskStatusSummary(roleModels, fallbackLabel)
    ModelTaskHeader(
        number = number,
        title = title,
        requirementTag = requirementTag,
        statusSummary = statusSummary,
        statusActive = statusActive,
        description = description
    )
    roleModels.forEach { model ->
        ModelSpecCard(
            model = model,
            onDownload = { onDownload(model.id) },
            onImportFile = { onImportFile(model.id) },
            onCancel = { onCancel(model.id) },
            onSelect = { onSelect(model.id) },
            onLoad = { onLoad(model.id) },
            onUnload = { onUnload(model.id) },
            onDelete = { onDelete(model.id) }
        )
    }
}

/** Computes a crisp status summary line for a model task section. */
fun taskStatusSummary(
    roleModels: List<LocalModelInfo>,
    fallbackLabel: String
): Pair<String, Boolean> {
    val selected = roleModels.firstOrNull { it.isSelectedForRole }
        ?: roleModels.firstOrNull { it.status == ModelStatus.ACTIVE }
    if (selected != null) {
        val stateWord = if (selected.status == ModelStatus.ACTIVE) "IN RAM" else "STANDBY"
        return "CURRENTLY: ${selected.displayName.uppercase()} ($stateWord)" to true
    }
    if (roleModels.any { it.status == ModelStatus.DOWNLOADING }) {
        return "CURRENTLY: DOWNLOADING..." to false
    }
    return "CURRENTLY: ${fallbackLabel.uppercase()}" to false
}

/** Section header explaining what a model task does, whether it is required, and what is currently active. */
@Composable
fun ModelTaskHeader(
    number: String,
    title: String,
    requirementTag: String,
    statusSummary: String,
    statusActive: Boolean,
    description: String,
    modifier: Modifier = Modifier
) {
    val colors = LocalKistColors.current
    Column(
        modifier = modifier.fillMaxWidth().padding(top = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        SectionHeader(
            number = number,
            title = title,
            led = if (statusActive) colors.ledGreen else colors.muted,
            tag = requirementTag
        )
        Text(text = description, style = MaterialTheme.typography.bodyMedium, color = colors.muted)
        Text(
            text = statusSummary,
            style = MaterialTheme.typography.labelSmall,
            color = if (statusActive) colors.ledGreen else colors.muted,
            fontWeight = FontWeight.SemiBold
        )
    }
}

/** Built-in deterministic hybrid RRF + calendar math readout showing no rerank model download is needed. */
@Composable
fun BuiltInRankingCard(modifier: Modifier = Modifier) {
    val colors = LocalKistColors.current
    Column(
        modifier = modifier.fillMaxWidth().padding(top = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        SectionHeader(number = "05", title = "RANKING & DATE MATH", led = colors.ledGreen, tag = "BUILT-IN")
        Text(
            text = "Fuses keyword (FTS4) and vector results via RRF and computes exact dates and ages locally. " +
                "No separate reranker model needed.",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.muted
        )
        Text(
            text = "IN USE · NO DOWNLOAD",
            style = MaterialTheme.typography.labelSmall,
            color = colors.ledGreen,
            fontWeight = FontWeight.SemiBold
        )
    }
}
