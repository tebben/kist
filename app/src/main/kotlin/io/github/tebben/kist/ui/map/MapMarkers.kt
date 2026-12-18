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
        val signal: Int,
        val ledGreen: Int,
        val display: Int,
        val displayInk: Int
    )

    private val density = context.resources.displayMetrics.density
    private val mono: Typeface = runCatching {
        val base = ResourcesCompat.getFont(context, R.font.geist_mono) ?: Typeface.MONOSPACE
        Typeface.create(base, 700, false)
    }.getOrDefault(Typeface.MONOSPACE)

    private fun px(dp: Float) = dp * density

    /**
     * Machined K·01 count keycap for a cluster of memories (stays numbered even at max zoom when
     * memories share the exact same spot). [selected] lights it up in Vault amber (`colors.find`).
     */
    fun clusterKey(label: String, selected: Boolean): Bitmap {
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = mono
            textSize = px(11.5f)
            color = if (selected) colors.onKey else colors.displayInk
            textAlign = Paint.Align.CENTER
        }
        val pad = px(2.5f)
        val bodyH = px(24f)
        val bodyW = maxOf(bodyH, textPaint.measureText(label) + px(16f))
        val w = bodyW + pad * 2f
        val h = bodyH + pad * 2f
        return draw(w, h) { canvas ->
            // Soft cast shadow underneath the keycap
            val shadowRect = RectF(pad, pad + px(1.2f), w - pad, h - pad + px(1.2f))
            canvas.drawRoundRect(
                shadowRect,
                px(5f),
                px(5f),
                Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x55000000 }
            )
            val rect = RectF(pad, pad, w - pad, h - pad)
            val fillColor = if (selected) colors.find else (colors.display and 0x00FFFFFF) or (0xF2 shl 24)
            canvas.drawRoundRect(rect, px(5f), px(5f), Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fillColor })
            // Crisp specular bezel rim
            val rimColor = if (selected) {
                0x44FFFFFF
            } else {
                (colors.find and 0x00FFFFFF) or (0x88 shl 24)
            }
            canvas.drawRoundRect(
                rect,
                px(5f),
                px(5f),
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = px(1.1f)
                    color = rimColor
                }
            )
            val y = pad + bodyH / 2f - (textPaint.descent() + textPaint.ascent()) / 2f
            canvas.drawText(label, w / 2f, y, textPaint)
        }
    }

    /**
     * K·01 machined circular LED memory pin:
     * - [DotKind.NORMAL]: dark anodized jewel bezel with a crisp glowing Vault-amber pinpoint LED.
     * - [DotKind.SELECTED]: bright amber ring with soft glow halo and precision dark core.
     * - [DotKind.DIM]: quiet minimal context dot during search.
     */
    fun dot(kind: DotKind): Bitmap = when (kind) {
        DotKind.DIM -> {
            val size = px(9f)
            val c = size / 2f
            draw(size, size) { canvas ->
                canvas.drawCircle(c, c, px(3.2f), Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = (colors.muted and 0x00FFFFFF) or (0xAA shl 24)
                })
                canvas.drawCircle(c, c, px(3.2f), Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = px(0.9f)
                    color = (colors.display and 0x00FFFFFF) or (0x99 shl 24)
                })
            }
        }
        DotKind.NORMAL -> {
            val size = px(18f)
            val c = size / 2f
            draw(size, size) { canvas ->
                // Soft drop shadow
                canvas.drawCircle(c, c + px(1f), px(6.2f), Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x48000000 })
                // Dark anodized jewel housing
                canvas.drawCircle(c, c, px(6f), Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = (colors.display and 0x00FFFFFF) or (0xF2 shl 24)
                })
                // Whisper metallic rim
                canvas.drawCircle(c, c, px(6f), Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = px(0.9f)
                    color = 0x38FFFFFF
                })
                // Crisp glowing warm-amber pinpoint LED
                canvas.drawCircle(c, c, px(2.8f), Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colors.find })
            }
        }
        DotKind.SELECTED -> {
            val size = px(24f)
            val c = size / 2f
            draw(size, size) { canvas ->
                // Soft amber outer halo
                canvas.drawCircle(c, c, px(10.5f), Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = (colors.find and 0x00FFFFFF) or (0x3D shl 24)
                })
                // Solid glowing Vault-amber ring
                canvas.drawCircle(c, c, px(7f), Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colors.find })
                // Precision dark core
                canvas.drawCircle(c, c, px(2.6f), Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colors.display })
            }
        }
    }

    /** Compact K·01 micro-OLED tag for known places (`HOME`) or picker radius (`150 M`). */
    fun tag(label: String, accent: Boolean): Bitmap {
        val ledColor = if (accent) colors.signal else colors.ledGreen
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = mono
            textSize = px(9.5f)
            color = colors.displayInk
            textAlign = Paint.Align.LEFT
        }
        val dotSize = px(4.5f)
        val padH = px(6.5f)
        val gap = px(5f)
        val textW = textPaint.measureText(label)
        val h = px(18f)
        val w = padH + dotSize + gap + textW + padH
        return draw(w, h) { canvas ->
            val rect = RectF(px(0.5f), px(0.5f), w - px(0.5f), h - px(0.5f))
            val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = (colors.display and 0x00FFFFFF) or (0xE6 shl 24)
            }
            val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = px(0.85f)
                color = if (accent) {
                    (colors.signal and 0x00FFFFFF) or (0x99 shl 24)
                } else {
                    (colors.ledGreen and 0x00FFFFFF) or (0x66 shl 24)
                }
            }
            canvas.drawRoundRect(rect, px(3f), px(3f), bg)
            canvas.drawRoundRect(rect, px(3f), px(3f), rim)
            val dotTop = (h - dotSize) / 2f
            canvas.drawRoundRect(
                RectF(padH, dotTop, padH + dotSize, dotTop + dotSize),
                px(1f),
                px(1f),
                Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ledColor }
            )
            val y = h / 2f - (textPaint.descent() + textPaint.ascent()) / 2f
            canvas.drawText(label, padH + dotSize + gap, y, textPaint)
        }
    }

    private fun draw(w: Float, h: Float, block: (Canvas) -> Unit): Bitmap {
        val bitmap = Bitmap.createBitmap(w.toInt().coerceAtLeast(1), h.toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        block(Canvas(bitmap))
        return bitmap
    }

    enum class DotKind { NORMAL, SELECTED, DIM }
}
