package io.github.tebben.kist.ui.index

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.core.view.WindowCompat

/**
 * The top edge of a page, which starts just under the status bar. While a heading block ([BandHeading]) touches it,
 * the block runs on behind the clock to the top of the screen; once the block has scrolled away the page takes over.
 */
@Stable
internal class TopEdge {
    private var pageTop by mutableFloatStateOf(0f)

    /** Top and bottom of every heading block on the page, in the same pixels as [pageTop]. */
    private val blocks = mutableStateMapOf<Any, ClosedFloatingPointRange<Float>>()

    /** Whether a heading block stands at the top of the page. */
    val onBlock: Boolean by derivedStateOf { blocks.values.any { it.start <= pageTop + 0.5f && it.endInclusive > pageTop } }

    fun placePage(top: Float) { pageTop = top }

    fun placeBlock(key: Any, top: Float, height: Int) { blocks[key] = top..(top + height) }

    fun removeBlock(key: Any) { blocks.remove(key) }
}

/** The edge of the page a heading block is on; `null` where nothing runs behind the status bar. */
internal val LocalTopEdge = staticCompositionLocalOf<TopEdge?> { null }

/** Paints the status bar above this page in the colour of what stands at its top, and moves along with the page. */
@Composable
internal fun Modifier.runsToTop(edge: TopEdge): Modifier {
    val c = LocalIndexColors.current
    val statusBar = WindowInsets.statusBars
    return onGloballyPositioned { edge.placePage(it.positionInRoot().y) }.drawBehind {
        val height = statusBar.getTop(this).toFloat()
        drawRect(if (edge.onBlock) c.block else c.bg, topLeft = Offset(0f, -height), size = Size(size.width, height))
    }
}

/** Tells the page's [TopEdge] where this heading block stands. */
@Composable
internal fun Modifier.marksTopEdge(): Modifier {
    val edge = LocalTopEdge.current ?: return this
    val key = remember { Any() }
    DisposableEffect(edge) { onDispose { edge.removeBlock(key) } }
    return onGloballyPositioned { edge.placeBlock(key, it.positionInRoot().y, it.size.height) }
}

/** Sets the clock and icons of the status bar in the ink that reads on what is behind them: the block of [edge], or the page. */
@Composable
internal fun StatusBarInk(edge: TopEdge?) {
    val window = LocalActivity.current?.window ?: return
    val c = LocalIndexColors.current
    val behind = if (edge?.onBlock == true) c.block else c.bg
    LaunchedEffect(window, behind) {
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = needsDarkInk(behind)
    }
}
