package io.github.tebben.kist.ui.index

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.platform.LocalView
import io.github.tebben.kist.ui.components.KistHaptics
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * How the Index look moves: like print being set, not like glass. Things cut or slide on one axis, quickly and
 * without bounce or fade; the only thing that repeats is a rule being drawn while Kist works.
 */
internal object IxMotion {
    /** Starts at full speed and brakes hard: a drawer shutting. */
    val snap = CubicBezierEasing(0.2f, 0.9f, 0.1f, 1f)
    const val FAST = 140
    const val PAGE = 220

    fun <T> page(): FiniteAnimationSpec<T> = tween(PAGE, easing = snap)
    fun <T> fast(): FiniteAnimationSpec<T> = tween(FAST, easing = snap)
}

/**
 * Press feedback for everything tappable that is not a key (rows, bar words, tools, tabs): a flat tint at once,
 * dropped at once, no ripple, and a light haptic tick when the tap lands. Keys and chips invert and tick themselves.
 */
internal class IxIndication(private val tint: Color) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = Node(interactionSource, tint)
    override fun equals(other: Any?) = other is IxIndication && other.tint == tint
    override fun hashCode() = tint.hashCode()

    private class Node(private val source: InteractionSource, private val tint: Color) : Modifier.Node(), DrawModifierNode, CompositionLocalConsumerModifierNode {
        private var pressed = 0
        override fun onAttach() {
            coroutineScope.launch {
                source.interactions.collect { interaction ->
                    when (interaction) {
                        is PressInteraction.Press -> pressed++
                        is PressInteraction.Release -> {
                            pressed = (pressed - 1).coerceAtLeast(0)
                            // On release, not on press: a touch that turns into a scroll is cancelled and stays silent.
                            KistHaptics.tick(currentValueOf(LocalView))
                        }
                        is PressInteraction.Cancel -> pressed = (pressed - 1).coerceAtLeast(0)
                    }
                    invalidateDraw()
                }
            }
        }

        override fun ContentDrawScope.draw() {
            if (pressed > 0) drawRect(tint)
            drawContent()
        }
    }
}

/**
 * The working rule: a heavy rule with an orange length travelling along it, for as long as Kist is busy. It takes
 * the place of the still rule under a heading, so the page keeps its shape.
 */
@Composable
internal fun IxWorkingRule(modifier: Modifier = Modifier, thick: Dp = LocalIndexColors.current.ruleThick + 1.dp) {
    val c = LocalIndexColors.current
    val transition = rememberInfiniteTransition(label = "working rule")
    val at by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(WORKING_CYCLE_MS, easing = LinearEasing), RepeatMode.Restart),
        label = "position"
    )
    Box(
        modifier.fillMaxWidth().height(thick).background(c.hair).drawBehind {
            val (from, to) = workingSpan(at, size.width)
            drawRect(c.accent, Offset(from, 0f), Size(to - from, size.height))
        }
    )
}

internal const val WORKING_CYCLE_MS = 1100

/** Left and right edge of the orange length on a rule [width] wide, at [at] (0..1) of one pass. */
internal fun workingSpan(at: Float, width: Float): Pair<Float, Float> {
    val length = width * 0.28f
    val x = -length + (width + length) * at
    return x.coerceAtLeast(0f) to (x + length).coerceAtMost(width)
}

/** Blinking square: the cursor at the end of text that is still being written, and the lamp beside a running step. */
@Composable
internal fun IxBlink(modifier: Modifier = Modifier, size: Dp = 9.dp, color: Color = LocalIndexColors.current.accent) {
    val transition = rememberInfiniteTransition(label = "blink")
    val on by transition.animateFloat(
        initialValue = 1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            keyframes {
                durationMillis = 900
                1f at 0
                1f at 520
                0f at 521
                0f at 900
            }
        ),
        label = "on"
    )
    Box(modifier.size(size).drawBehind { if (on > 0.5f) drawRect(color) })
}

/**
 * Where you are in a long list: a short square-ended bar on the right edge, as long as the share of the list that is
 * on screen. It cuts in while the list moves and cuts out shortly after; [total] is the full count when the list
 * loads in pages, so the bar does not jump as more arrive.
 */
internal fun Modifier.ixScrollMark(state: androidx.compose.foundation.lazy.LazyListState, total: Int = 0): Modifier = composed {
    val color = LocalIndexColors.current.ink
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(state.isScrollInProgress) {
        if (state.isScrollInProgress) shown = true else {
            kotlinx.coroutines.delay(700)
            shown = false
        }
    }
    drawWithContent {
        drawContent()
        if (!shown) return@drawWithContent
        val info = state.layoutInfo
        val visible = info.visibleItemsInfo
        val count = maxOf(info.totalItemsCount, total)
        if (visible.isEmpty() || count <= visible.size) return@drawWithContent
        val first = visible.first()
        val position = first.index + (-first.offset).toFloat() / first.size.coerceAtLeast(1)
        val fraction = (position / (count - visible.size)).coerceIn(0f, 1f)
        val length = maxOf(28.dp.toPx(), size.height * visible.size / count)
        val width = 3.dp.toPx()
        drawRect(color, Offset(size.width - width, (size.height - length) * fraction), Size(width, length))
    }
}

/**
 * The handle on the right edge of a long list. It cuts in while the list moves; take hold of it and drag to run
 * through the whole list, with the place you are at ([labelAt] of the top row: a day, a month) set in a block
 * beside it. Let go and it cuts out again.
 */
@Composable
internal fun BoxScope.IxFastScroll(state: LazyListState, labelAt: (Int) -> String?) {
    val c = LocalIndexColors.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val haptics = io.github.tebben.kist.ui.components.rememberKistHaptics()
    var dragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    var shown by remember { mutableStateOf(false) }
    var trackPx by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(state.isScrollInProgress, dragging) {
        if (state.isScrollInProgress || dragging) shown = true else {
            kotlinx.coroutines.delay(1_200)
            shown = false
        }
    }
    // Where the top of the screen is in the list, 0 to 1; below zero when everything fits on screen.
    val listFraction by remember {
        derivedStateOf {
            val info = state.layoutInfo
            val visible = info.visibleItemsInfo
            val count = info.totalItemsCount
            if (visible.isEmpty() || count <= visible.size) -1f else {
                val first = visible.first()
                ((first.index + (-first.offset).toFloat() / first.size.coerceAtLeast(1)) / (count - visible.size)).coerceIn(0f, 1f)
            }
        }
    }
    Box(Modifier.matchParentSize().onSizeChanged { trackPx = it.height.toFloat() }) {
        if (!shown || listFraction < 0f || trackPx <= 0f) return@Box
        val handle = 56.dp
        val range = trackPx - with(density) { handle.toPx() }
        val fraction = if (dragging) dragFraction else listFraction
        Row(
            Modifier.align(Alignment.TopEnd).offset { IntOffset(0, (range * fraction).toInt()) },
            verticalAlignment = Alignment.CenterVertically
        ) {
            val label = if (dragging) labelAt(state.firstVisibleItemIndex) else null
            // A notch under the thumb each time the handle passes into another day or month.
            var lastLabel by remember { mutableStateOf<String?>(null) }
            LaunchedEffect(label) {
                if (label != null && lastLabel != null && label != lastLabel) haptics.tick()
                lastLabel = label
            }
            if (label != null) {
                Text(label, style = Ix.heavy(20f, -0.03f), color = c.onActive, maxLines = 1, modifier = Modifier.background(c.active).padding(horizontal = 12.dp, vertical = 8.dp))
            }
            // A wide touch area around a narrow bar, so the thumb finds it without covering the tiles.
            Box(
                Modifier
                    .width(40.dp)
                    .height(handle)
                    .semantics { contentDescription = "Scroll handle" }
                    .draggable(
                        state = rememberDraggableState { delta ->
                            if (range > 0f) {
                                dragFraction = (dragFraction + delta / range).coerceIn(0f, 1f)
                                val last = state.layoutInfo.totalItemsCount - 1
                                scope.launch { state.scrollToItem((dragFraction * last).toInt().coerceIn(0, last.coerceAtLeast(0))) }
                            }
                        },
                        orientation = Orientation.Vertical,
                        onDragStarted = {
                            dragFraction = listFraction.coerceAtLeast(0f)
                            dragging = true
                        },
                        onDragStopped = { dragging = false }
                    ),
                contentAlignment = Alignment.CenterEnd
            ) {
                Box(Modifier.width(if (dragging) 10.dp else 6.dp).height(handle).background(if (dragging) c.accent else c.ink))
            }
        }
    }
}
