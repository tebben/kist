package io.github.tebben.kist.ui.vault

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.tebben.kist.core.model.KnownPlace
import io.github.tebben.kist.core.model.MapGeo
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.ui.components.CloseGlyph
import io.github.tebben.kist.ui.components.Led
import io.github.tebben.kist.ui.components.MemoryCardView
import io.github.tebben.kist.ui.map.KistMap
import io.github.tebben.kist.ui.map.KistMapController
import io.github.tebben.kist.ui.map.KistMapStyle
import io.github.tebben.kist.ui.map.MapBase
import io.github.tebben.kist.ui.map.MapContent
import io.github.tebben.kist.ui.map.MapPin
import io.github.tebben.kist.ui.theme.KistSpacing
import io.github.tebben.kist.ui.theme.LocalKistColors
import java.io.File

/** What the Vault map is showing; see [VaultMapPane]. */
data class VaultMapData(
    /** Memories matching the Vault filters (and the search, when there is one): clustered pins. */
    val records: List<MemoryRecord> = emptyList(),
    /** While searching: every other located memory, drawn as dim dots for context. */
    val others: List<MemoryRecord> = emptyList(),
    val isSearching: Boolean = false
)

/**
 * Vault **MAP** view (ADR 0017): the same filters and search as the list, drawn by place. Close memories group
 * into numbered keys that split as you zoom; a tap opens a tray with the memories under it. Searching shows
 * only the hits (others as dim dots) and frames them all, wherever they are.
 */
@Composable
fun VaultMapPane(
    data: VaultMapData,
    knownPlaces: List<KnownPlace>,
    base: MapBase,
    /** Changes when the filters or the search change: the map then frames the new results. */
    fitKey: String,
    onOpenMemory: (MemoryRecord) -> Unit,
    onOpenMedia: (MemoryRecord) -> Unit,
    onShowList: () -> Unit,
    resolveMediaFile: (String?) -> File?,
    modifier: Modifier = Modifier,
    controller: KistMapController = remember { KistMapController() },
    /** Open the map on this memory (from the inspector), then call [onFocusConsumed]. */
    focusMemoryId: Long? = null,
    onFocusConsumed: () -> Unit = {},
    /** Online tiles on: offer saving the visible area for offline use. */
    canSaveArea: Boolean = false,
    saveProgress: Float? = null,
    onSaveArea: () -> Unit = {}
) {
    val colors = LocalKistColors.current
    val located = remember(data.records) { data.records.filter { it.location != null } }
    val notOnMap = data.records.size - located.size
    val pins = remember(located) {
        located.map { MapPin(it.raw.id, it.location!!.latitude, it.location!!.longitude) }
    }
    val dimPins = remember(data.others, located) {
        val shown = located.mapTo(HashSet()) { it.raw.id }
        data.others.filter { it.location != null && it.raw.id !in shown }
            .map { MapPin(it.raw.id, it.location!!.latitude, it.location!!.longitude) }
    }
    var selectedIds by rememberSaveable(fitKey) { mutableStateOf(emptyList<Long>()) }
    val padPx = with(LocalDensity.current) { 56.dp.roundToPx() }

    fun frameAll(animate: Boolean) {
        MapGeo.boundsOf(pins.map { it.latitude to it.longitude })?.let { controller.fitBounds(it, padPx, animate) }
    }

    // Frame the results whenever the filters or the search change (and on first show).
    var framedKey by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(fitKey, pins.isNotEmpty()) {
        if (pins.isNotEmpty() && framedKey != fitKey && focusMemoryId == null) {
            frameAll(animate = framedKey != null)
            framedKey = fitKey
        }
    }
    LaunchedEffect(focusMemoryId, pins) {
        val id = focusMemoryId ?: return@LaunchedEffect
        val pin = pins.firstOrNull { it.memoryId == id } ?: (data.others + data.records)
            .firstOrNull { it.raw.id == id }?.location?.let { MapPin(id, it.latitude, it.longitude) }
        if (pin != null) {
            controller.moveTo(pin.latitude, pin.longitude, 16.0, animate = false)
            selectedIds = listOf(id)
            framedKey = fitKey
        }
        onFocusConsumed()
    }

    val byId = remember(data.records, data.others) { (data.records + data.others).associateBy { it.raw.id } }
    val trayRecords = remember(selectedIds, byId) { selectedIds.mapNotNull { byId[it] } }

    Column(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(start = KistSpacing.screenPad, end = KistSpacing.screenPad, top = 10.dp)
                .clip(RoundedCornerShape(10.dp))
                .border(1.dp, colors.border, RoundedCornerShape(10.dp))
        ) {
            KistMap(
                content = MapContent(
                    pins = pins,
                    dimPins = dimPins,
                    selectedIds = selectedIds.toSet(),
                    zones = knownPlaces
                ),
                base = base,
                controller = controller,
                modifier = Modifier.fillMaxSize(),
                initialCenter = pins.firstOrNull()?.let { it.latitude to it.longitude } ?: knownPlaces.firstOrNull()
                    ?.let { it.latitude to it.longitude },
                initialZoom = if (pins.isEmpty() && knownPlaces.isEmpty()) 3.0 else 12.0,
                onPinsTapped = { ids -> selectedIds = ids }
            )
            // Top left: what is on the map.
            MapCornerLabel(
                text = buildString {
                    append(if (data.isSearching) "${pins.size} HITS" else "${pins.size} MEM")
                    if (dimPins.isNotEmpty()) append(" · ${dimPins.size} DIM")
                },
                modifier = Modifier.align(Alignment.TopStart).padding(10.dp)
            )
            Column(
                modifier = Modifier.align(Alignment.TopEnd).padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                horizontalAlignment = Alignment.End
            ) {
                MapKey(label = "FIT", description = "Show all on the map", onClick = { frameAll(animate = true) })
                if (canSaveArea) {
                    MapKey(
                        label = saveProgress?.let { "${(it * 100).toInt()} %" } ?: "SAVE AREA",
                        description = "Save this area for offline use",
                        onClick = { if (saveProgress == null) onSaveArea() }
                    )
                }
            }
            if (notOnMap > 0) {
                MapKey(
                    label = "$notOnMap NOT ON MAP",
                    description = "Show the list",
                    onClick = onShowList,
                    modifier = Modifier.align(Alignment.BottomStart).padding(10.dp)
                )
            }
            Text(
                text = if (base.useTiles) KistMapStyle.ATTRIBUTION else KistMapStyle.BUILT_IN_ATTRIBUTION,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = MaterialTheme.typography.labelSmall.fontSize * 0.75f),
                color = colors.muted,
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 8.dp, bottom = 6.dp)
            )
            if (pins.isEmpty() && dimPins.isEmpty()) {
                Text(
                    text = if (data.isSearching) "No hits with a location." else "No memories with a location yet.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.muted,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .clip(RoundedCornerShape(6.dp))
                        .background(colors.card)
                        .border(1.dp, colors.border, RoundedCornerShape(6.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
        }

        if (trayRecords.isNotEmpty()) {
            MapTray(
                records = trayRecords,
                onClose = { selectedIds = emptyList() },
                onOpenMemory = onOpenMemory,
                onOpenMedia = onOpenMedia,
                resolveMediaFile = resolveMediaFile
            )
        }
    }
}

/** Memories under the tapped key: a short header and the usual Vault slots, tap to open. */
@Composable
private fun MapTray(
    records: List<MemoryRecord>,
    onClose: () -> Unit,
    onOpenMemory: (MemoryRecord) -> Unit,
    onOpenMedia: (MemoryRecord) -> Unit,
    resolveMediaFile: (String?) -> File?
) {
    val colors = LocalKistColors.current
    val place = records.firstNotNullOfOrNull { r ->
        r.place?.knownPlaceName?.let { "@" + it.uppercase() } ?: r.place?.geocoderLabel ?: r.place?.offlineLabel
    }
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = KistSpacing.screenPad).padding(top = 8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Led(color = colors.find)
            Text(
                text = buildString {
                    append(if (records.size == 1) "1 MEM" else "${records.size} MEM")
                    place?.let { append(" · ").append(it.uppercase()) }
                },
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = colors.ink,
                maxLines = 1,
                modifier = Modifier.weight(1f)
            )
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .semantics { contentDescription = "Close" }
                    .clickable(onClick = onClose),
                contentAlignment = Alignment.Center
            ) { CloseGlyph(color = colors.muted, size = 12.dp) }
        }
        LazyColumn(
            modifier = Modifier.fillMaxWidth().heightIn(max = 230.dp),
            contentPadding = PaddingValues(bottom = 2.dp),
            verticalArrangement = Arrangement.spacedBy(KistSpacing.cardGap)
        ) {
            items(records, key = { it.raw.id }) { record ->
                MemoryCardView(
                    record = record,
                    mediaFile = resolveMediaFile(record.raw.mediaRelPath),
                    showTags = true,
                    onClick = { onOpenMemory(record) },
                    onOpenMedia = { onOpenMedia(record) }
                )
            }
        }
    }
}

@Composable
private fun MapCornerLabel(text: String, modifier: Modifier = Modifier) {
    val colors = LocalKistColors.current
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = colors.muted,
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .background(colors.canvas.copy(alpha = 0.85f))
            .border(1.dp, colors.border, RoundedCornerShape(4.dp))
            .padding(horizontal = 6.dp, vertical = 3.dp)
    )
}

/** Small hairline key floating on the map. */
@Composable
fun MapKey(label: String, description: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalKistColors.current
    Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.Bold,
        color = colors.ink,
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(colors.card)
            .border(1.dp, colors.border, RoundedCornerShape(6.dp))
            .semantics { contentDescription = description }
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp)
    )
}
