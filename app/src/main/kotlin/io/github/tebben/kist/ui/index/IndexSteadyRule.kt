package io.github.tebben.kist.ui.index

import android.animation.ValueAnimator
import android.graphics.Paint
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.view.Choreographer
import android.view.Surface
import androidx.compose.foundation.AndroidExternalSurface
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.awaitCancellation

/**
 * [IxWorkingRule] for while Gemma answers. The model runs on the GPU, and the app's own frames wait behind it, so
 * anything Compose moves then stutters however little it draws. This rule has a surface of its own, a few pixels
 * high, painted by the CPU on its own thread and handed straight to the system's compositor: it needs neither the
 * GPU nor the main thread. Until that surface is up, and where animations are switched off, the rule stands still.
 */
@Composable
internal fun IxSteadyWorkingRule(modifier: Modifier = Modifier, thick: Dp = LocalIndexColors.current.ruleThick + 1.dp) {
    val c = LocalIndexColors.current
    val rule = c.hair.toArgb()
    val segment = c.accent.toArgb()
    val moving = remember { ValueAnimator.areAnimatorsEnabled() }
    Box(
        modifier.fillMaxWidth().height(thick).background(c.hair).drawBehind {
            val (from, to) = workingSpan(STILL_AT, size.width)
            drawRect(c.accent, Offset(from, 0f), Size(to - from, size.height))
        }
    ) {
        if (moving) {
            AndroidExternalSurface(Modifier.fillMaxSize()) {
                onSurface { surface, _, _ ->
                    val painter = RulePainter(surface, rule, segment)
                    try {
                        painter.start()
                        awaitCancellation()
                    } finally {
                        painter.stop()
                    }
                }
            }
        }
    }
}

/** Where the segment stands before the surface is up. */
private const val STILL_AT = 0.5f

/** Paints the rule on [surface] once per display frame, on its own thread, until [stop] or the surface is gone. */
private class RulePainter(private val surface: Surface, private val rule: Int, segment: Int) : Choreographer.FrameCallback {
    private val thread = HandlerThread("kist-working-rule", Process.THREAD_PRIORITY_DISPLAY)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = segment }
    private var startNanos = 0L

    @Volatile
    private var running = true

    fun start() {
        thread.start()
        Handler(thread.looper).post { Choreographer.getInstance().postFrameCallback(this) }
    }

    fun stop() {
        running = false
        thread.quitSafely()
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!running) return
        if (startNanos == 0L) startNanos = frameTimeNanos - (STILL_AT * CYCLE_NANOS).toLong()
        // The surface can go away between the check and the drawing; then there is nothing left to paint.
        if (runCatching { drawAt((frameTimeNanos - startNanos) % CYCLE_NANOS / CYCLE_NANOS.toFloat()) }.isFailure) return
        Choreographer.getInstance().postFrameCallback(this)
    }

    private fun drawAt(at: Float) {
        val canvas = surface.lockCanvas(null)
        try {
            canvas.drawColor(rule)
            val (from, to) = workingSpan(at, canvas.width.toFloat())
            canvas.drawRect(from, 0f, to, canvas.height.toFloat(), paint)
        } finally {
            surface.unlockCanvasAndPost(canvas)
        }
    }

    private companion object {
        const val CYCLE_NANOS = WORKING_CYCLE_MS * 1_000_000L
    }
}
