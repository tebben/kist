package io.github.tebben.kist.ui.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.core.content.res.ResourcesCompat
import io.github.tebben.kist.R

/**
 * K.01 map markers drawn as bitmaps: memory groups are small keycaps with a Geist Mono count, single memories
 * square dots, known places and the radius a hairline tag. Same shapes as the instrument keys elsewhere.
 */
class MapMarkers(context: Context, val colors: Colors) {

    /** ARGB colours for the markers, taken from the app palette. */
    data class Colors(
        val canvas: Int,
        val card: Int,
        val ink: Int,
        val muted: Int,
        val find: Int,
        val onKey: Int,
        val signal: Int
    )

    private val density = context.resources.displayMetrics.density
    private val mono: Typeface = runCatching {
        val base = ResourcesCompat.getFont(context, R.font.geist_mono) ?: Typeface.MONOSPACE
        Typeface.create(base, 700, false)
    }.getOrDefault(Typeface.MONOSPACE)

    private fun px(dp: Float) = dp * density

    /** Count key for a group of memories; [selected] fills it yellow (the find colour), as the tray is open. */
    fun clusterKey(label: String, selected: Boolean): Bitmap {
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = mono
            textSize = px(13f)
            color = if (selected) colors.onKey else colors.ink
            textAlign = Paint.Align.CENTER
        }
        val h = px(30f)
        val w = maxOf(h, textPaint.measureText(label) + px(18f))
        return draw(w, h) { canvas ->
            val rect = RectF(px(1f), px(1f), w - px(1f), h - px(1f))
            val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (selected) colors.find else colors.card }
            val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = px(1.5f)
                color = if (selected) colors.find else colors.ink
            }
            canvas.drawRoundRect(rect, px(5f), px(5f), fill)
            canvas.drawRoundRect(rect, px(5f), px(5f), stroke)
            val y = h / 2 - (textPaint.descent() + textPaint.ascent()) / 2
            canvas.drawText(label, w / 2, y, textPaint)
        }
    }

    /** One memory: an ink square with a canvas rim so it reads on roads and water alike. */
    fun dot(kind: DotKind): Bitmap {
        val size = px(if (kind == DotKind.DIM) 9f else 14f)
        val inner = when (kind) {
            DotKind.NORMAL -> colors.ink
            DotKind.SELECTED -> colors.find
            DotKind.DIM -> colors.muted
        }
        return draw(size, size) { canvas ->
            val rim = Paint().apply { color = colors.canvas }
            val fill = Paint().apply { color = inner }
            canvas.drawRect(px(1f), px(1f), size - px(1f), size - px(1f), rim)
            val inset = if (kind == DotKind.DIM) px(2.5f) else px(3f)
            canvas.drawRect(inset, inset, size - inset, size - inset, fill)
        }
    }

    /** Hairline tag such as `@HOME` above a known place, or `150 M` on the picker's radius. */
    fun tag(label: String, accent: Boolean): Bitmap {
        val ink = if (accent) colors.signal else colors.muted
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = mono
            textSize = px(11f)
            color = ink
            textAlign = Paint.Align.CENTER
        }
        val h = px(20f)
        val w = textPaint.measureText(label) + px(16f)
        return draw(w, h) { canvas ->
            val rect = RectF(px(0.5f), px(0.5f), w - px(0.5f), h - px(0.5f))
            canvas.drawRoundRect(rect, px(4f), px(4f), Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colors.canvas })
            canvas.drawRoundRect(
                rect,
                px(4f),
                px(4f),
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = px(1f)
                    color = ink
                }
            )
            val y = h / 2 - (textPaint.descent() + textPaint.ascent()) / 2
            canvas.drawText(label, w / 2, y, textPaint)
        }
    }

    private fun draw(w: Float, h: Float, block: (Canvas) -> Unit): Bitmap {
        val bitmap = Bitmap.createBitmap(w.toInt().coerceAtLeast(1), h.toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        block(Canvas(bitmap))
        return bitmap
    }

    enum class DotKind { NORMAL, SELECTED, DIM }
}
