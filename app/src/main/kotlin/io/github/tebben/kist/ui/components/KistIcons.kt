package io.github.tebben.kist.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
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
fun CloseGlyph(color: Color, size: Dp = 14.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val stroke = 1.9.dp.toPx()
        val p = this.size.width * 0.22f
        val q = this.size.width * 0.78f
        drawLine(color, Offset(p, p), Offset(q, q), stroke, StrokeCap.Round)
        drawLine(color, Offset(q, p), Offset(p, q), stroke, StrokeCap.Round)
    }
}
