package io.github.tebben.kist.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Lightweight geometric Canvas icons keeping APK free of material-icons-extended bloat. */
@Composable
fun StreamGlyph(color: Color, size: Dp = 18.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val stroke = 1.8.dp.toPx()
        val left = this.size.width * 0.16f
        val right = this.size.width * 0.84f
        drawLine(color, Offset(left, this.size.height * 0.26f), Offset(right, this.size.height * 0.26f), stroke, StrokeCap.Round)
        drawLine(color, Offset(left, this.size.height * 0.50f), Offset(right, this.size.height * 0.50f), stroke, StrokeCap.Round)
        drawLine(color, Offset(left, this.size.height * 0.74f), Offset(this.size.width * 0.62f, this.size.height * 0.74f), stroke, StrokeCap.Round)
    }
}

@Composable
fun VaultGlyph(color: Color, size: Dp = 18.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val stroke = 1.8.dp.toPx()
        val pad = this.size.width * 0.14f
        val w = this.size.width - pad * 2
        val h = this.size.height - pad * 2
        drawRoundRect(
            color = color,
            topLeft = Offset(pad, pad + h * 0.08f),
            size = Size(w, h * 0.84f),
            cornerRadius = CornerRadius(2.5.dp.toPx(), 2.5.dp.toPx()),
            style = Stroke(width = stroke)
        )
        drawLine(color, Offset(pad, this.size.height * 0.44f), Offset(pad + w, this.size.height * 0.44f), stroke)
        drawLine(color, Offset(this.size.width * 0.38f, this.size.height * 0.64f), Offset(this.size.width * 0.62f, this.size.height * 0.64f), stroke, StrokeCap.Round)
    }
}

@Composable
fun AskGlyph(color: Color, size: Dp = 18.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val stroke = 1.8.dp.toPx()
        val radius = this.size.width * 0.28f
        val center = Offset(this.size.width * 0.44f, this.size.height * 0.44f)
        drawCircle(color = color, radius = radius, center = center, style = Stroke(width = stroke))
        drawLine(
            color = color,
            start = Offset(center.x + radius * 0.72f, center.y + radius * 0.72f),
            end = Offset(this.size.width * 0.84f, this.size.height * 0.84f),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
    }
}

@Composable
fun CameraGlyph(color: Color, size: Dp = 18.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val stroke = 1.05.dp.toPx()
        val padX = this.size.width * 0.12f
        val topY = this.size.height * 0.28f
        val w = this.size.width - padX * 2
        val h = this.size.height * 0.56f
        drawRoundRect(
            color = color,
            topLeft = Offset(padX, topY),
            size = Size(w, h),
            cornerRadius = CornerRadius(2.5.dp.toPx(), 2.5.dp.toPx()),
            style = Stroke(width = stroke)
        )
        drawLine(
            color,
            Offset(this.size.width * 0.36f, this.size.height * 0.18f),
            Offset(this.size.width * 0.64f, this.size.height * 0.18f),
            stroke,
            StrokeCap.Round
        )
        drawCircle(
            color = color,
            radius = this.size.width * 0.14f,
            center = Offset(this.size.width * 0.5f, topY + h * 0.52f),
            style = Stroke(width = stroke)
        )
    }
}

@Composable
fun GalleryGlyph(color: Color, size: Dp = 18.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val stroke = 1.05.dp.toPx()
        val pad = this.size.width * 0.14f
        val side = this.size.width - pad * 2
        drawRoundRect(
            color = color,
            topLeft = Offset(pad, pad),
            size = Size(side, side),
            cornerRadius = CornerRadius(2.5.dp.toPx(), 2.5.dp.toPx()),
            style = Stroke(width = stroke)
        )
        drawCircle(color, radius = 1.15.dp.toPx(), center = Offset(pad + side * 0.28f, pad + side * 0.30f))
        val path = Path().apply {
            moveTo(pad + side * 0.12f, pad + side * 0.85f)
            lineTo(pad + side * 0.44f, pad + side * 0.52f)
            lineTo(pad + side * 0.64f, pad + side * 0.70f)
            lineTo(pad + side * 0.86f, pad + side * 0.44f)
        }
        drawPath(path, color = color, style = Stroke(width = stroke, join = StrokeJoin.Round, cap = StrokeCap.Round))
    }
}

@Composable
fun SendArrowGlyph(color: Color, size: Dp = 16.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val stroke = 2.1.dp.toPx()
        val w = this.size.width
        val h = this.size.height
        val cx = w * 0.5f
        drawLine(color, Offset(cx, h * 0.82f), Offset(cx, h * 0.20f), stroke, StrokeCap.Round)
        val head = Path().apply {
            moveTo(w * 0.24f, h * 0.46f)
            lineTo(cx, h * 0.20f)
            lineTo(w * 0.76f, h * 0.46f)
        }
        drawPath(head, color = color, style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun StopSquareGlyph(color: Color, size: Dp = 14.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val inset = this.size.width * 0.22f
        val side = this.size.width - inset * 2f
        val corner = 2.dp.toPx()
        drawRoundRect(
            color = color,
            topLeft = Offset(inset, inset),
            size = Size(side, side),
            cornerRadius = CornerRadius(corner, corner)
        )
    }
}

@Composable
fun CloseGlyph(color: Color, size: Dp = 14.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val stroke = 1.9.dp.toPx()
        val p = this.size.width * 0.22f
        val q = this.size.width * 0.78f
        drawLine(color, Offset(p, p), Offset(q, q), stroke, StrokeCap.Round)
        drawLine(color, Offset(q, p), Offset(p, q), stroke, StrokeCap.Round)
    }
}

@Composable
fun PlusGlyph(color: Color, size: Dp = 16.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val stroke = 1.15.dp.toPx()
        val c = this.size.width * 0.5f
        val p = this.size.width * 0.22f
        val q = this.size.width * 0.78f
        drawLine(color, Offset(c, p), Offset(c, q), stroke, StrokeCap.Round)
        drawLine(color, Offset(p, c), Offset(q, c), stroke, StrokeCap.Round)
    }
}

/** 5x7 dot-matrix K; `#` = lit pixel, `*` = signal pixel, `.` = unlit pixel. Mirrors the launcher icon. */
private val KistMarkPixels = listOf(
    "#...#",
    "#..#.",
    "#.#..",
    "##...",
    "#.#..",
    "#..#.",
    "#...*"
)

/** Kist brand mark: dot-matrix K with unlit pixels faintly visible and one signal pixel lit. */
@Composable
fun KistMark(
    litColor: Color,
    unlitColor: Color,
    signalColor: Color,
    modifier: Modifier = Modifier,
    height: Dp = 22.dp
) {
    val rows = KistMarkPixels.size
    val cols = KistMarkPixels.first().length
    Canvas(modifier = modifier.size(width = height * cols / rows, height = height)) {
        val pitch = this.size.height / rows
        val radius = pitch * 0.39f
        KistMarkPixels.forEachIndexed { row, line ->
            line.forEachIndexed { col, pixel ->
                val color = when (pixel) {
                    '#' -> litColor
                    '*' -> signalColor
                    else -> unlitColor
                }
                drawCircle(color, radius, Offset(pitch * (col + 0.5f), pitch * (row + 0.5f)))
            }
        }
    }
}

/** Fixed display palette shared with the launcher icon, so the in-app tile reads as the same object in both themes. */
private val MarkDisplayBg = Color(0xFF18191C)
private val MarkDisplayLit = Color(0xFFFAF9F6)
private val MarkDisplayUnlit = Color(0xFF2A2D33)
private val MarkDisplaySignal = Color(0xFFFF5A2A)

/** Kist mark inside a small dark display window with a hairline border (mini launcher icon). */
@Composable
fun KistMarkTile(
    borderColor: Color,
    modifier: Modifier = Modifier,
    size: Dp = 30.dp
) {
    val shape = RoundedCornerShape(size * 0.24f)
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(MarkDisplayBg)
            .border(1.dp, borderColor, shape),
        contentAlignment = Alignment.Center
    ) {
        KistMark(
            litColor = MarkDisplayLit,
            unlitColor = MarkDisplayUnlit,
            signalColor = MarkDisplaySignal,
            height = size * 0.6f
        )
    }
}

/** Page with a folded corner: attach a PDF, text, or Markdown file. */
@Composable
fun FileGlyph(color: Color, size: Dp = 18.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val stroke = 1.05.dp.toPx()
        val w = this.size.width
        val h = this.size.height
        val left = w * 0.22f
        val right = w * 0.78f
        val top = h * 0.12f
        val bottom = h * 0.88f
        val fold = w * 0.18f
        val outline = Path().apply {
            moveTo(left, top)
            lineTo(right - fold, top)
            lineTo(right, top + fold)
            lineTo(right, bottom)
            lineTo(left, bottom)
            close()
            moveTo(right - fold, top)
            lineTo(right - fold, top + fold)
            lineTo(right, top + fold)
        }
        drawPath(outline, color = color, style = Stroke(width = stroke, join = StrokeJoin.Round, cap = StrokeCap.Round))
        drawLine(color, Offset(left + w * 0.12f, h * 0.52f), Offset(right - w * 0.12f, h * 0.52f), stroke, StrokeCap.Round)
        drawLine(color, Offset(left + w * 0.12f, h * 0.68f), Offset(right - w * 0.2f, h * 0.68f), stroke, StrokeCap.Round)
    }
}
