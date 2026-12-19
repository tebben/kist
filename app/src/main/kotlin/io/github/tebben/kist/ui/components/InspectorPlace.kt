package io.github.tebben.kist.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.tebben.kist.core.model.KnownPlace
import io.github.tebben.kist.core.model.MemoryRecord
import io.github.tebben.kist.core.model.PlaceLabels
import io.github.tebben.kist.ui.PlaceMapOpener
import io.github.tebben.kist.ui.map.KistMap
import io.github.tebben.kist.ui.map.KistMapController
import io.github.tebben.kist.ui.map.MapBase
import io.github.tebben.kist.ui.map.MapContent
import io.github.tebben.kist.ui.map.MapPin
import io.github.tebben.kist.ui.theme.LocalKistColors

// The memory inspector's PLACE row and small still map (ADR 0017).

/** `05 PLACE ● HOME  MAPS APP ↗` over the small still map (tap opens the Vault map). */
@Composable
internal fun PlaceSpecRow(
    number: String,
    record: MemoryRecord,
    mapBase: MapBase?,
    knownPlaces: List<KnownPlace>,
    onShowOnMap: () -> Unit
) {
    val palette = op1Palette()
    Column(
        modifier = Modifier.fillMaxWidth().padding(bottom = if (mapBase != null && record.location != null) 12.dp else 0.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 42.dp).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(text = number, style = MaterialTheme.typography.labelSmall, color = palette.inkMuted)
            Text(
                text = "PLACE",
                style = MaterialTheme.typography.labelSmall,
                color = palette.ink,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.width(58.dp)
            )
            Box(Modifier.weight(1f)) { PlaceStrip(record) }
        }
        if (mapBase != null) {
            Box(Modifier.padding(horizontal = 16.dp)) {
                InspectorMiniMap(record, mapBase, knownPlaces, onShowOnMap = onShowOnMap)
            }
        }
    }
}

@Composable
private fun PlaceStrip(record: MemoryRecord) {
    val colors = LocalKistColors.current
    val context = LocalContext.current
    val label = PlaceLabels.display(record) ?: return
    val isKnown = record.place?.knownPlaceId != null
    val location = record.location
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Led(color = colors.ledGreen, size = 5.dp)
        Text(
            text = if (isKnown) label.uppercase() else label,
            style = MaterialTheme.typography.labelMedium,
            color = if (isKnown) colors.ledGreen else colors.ink,
            modifier = Modifier.weight(1f)
        )
        if (location != null) {
            FieldTextAction(
                label = "MAPS APP ↗",
                color = colors.signal,
                onClick = { PlaceMapOpener.open(context, location.latitude, location.longitude) }
            )
        }
    }
}

/**
 * Where the memory was saved: a small, still map with its pin (and known-place circles). Tap opens the Vault
 * map centred on it, with everything else nearby.
 */
@Composable
private fun InspectorMiniMap(
    record: MemoryRecord,
    base: MapBase,
    knownPlaces: List<KnownPlace>,
    onShowOnMap: () -> Unit
) {
    val location = record.location ?: return
    val colors = LocalKistColors.current
    val controller = remember(record.raw.id) { KistMapController() }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(112.dp)
            .clip(RoundedCornerShape(8.dp))
            .border(1.dp, colors.border, RoundedCornerShape(8.dp))
    ) {
        KistMap(
            content = MapContent(
                pins = listOf(MapPin(record.raw.id, location.latitude, location.longitude)),
                selectedIds = setOf(record.raw.id),
                zones = knownPlaces
            ),
            base = base,
            controller = controller,
            modifier = Modifier.fillMaxSize(),
            interactive = false,
            initialCenter = location.latitude to location.longitude,
            initialZoom = 14.5
        )
        // Transparent layer over the still map: the whole map is one button.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .semantics { contentDescription = "Show on the Vault map" }
                .clickable(onClick = onShowOnMap)
        )
        Text(
            text = "OPEN MAP ›",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = colors.ink,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(8.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(colors.card)
                .border(1.dp, colors.border, RoundedCornerShape(4.dp))
                .padding(horizontal = 6.dp, vertical = 3.dp)
        )
    }
}
