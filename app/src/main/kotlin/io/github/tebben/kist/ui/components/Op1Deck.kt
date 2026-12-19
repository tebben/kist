package io.github.tebben.kist.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlurMaskFilter
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import kotlin.math.PI
import kotlin.math.sin
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import io.github.tebben.kist.ui.theme.Exo2
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.tebben.kist.ui.theme.LocalKistColors

/**
 * Unibody OP-1 Field Neumorphic hardware palette: one continuous anodized shell holding a single 1.5.dp
 * black modular grid from top OLED + ENG button through the scrolling tape reel to the bottom keybed.
 * Pitch-black (#050506) is strictly reserved for the inlaid glass OLED displays so they never bleed into
 * day dividers, media wells, or empty reel space.
 */
@Immutable
data class Op1Palette(
    val chassis: Color,
    val chassisTopHighlight: Color,
    val chassisTopBorder: Color,
    val seam: Color,
    val tileFlat: Color,
    val tileAlt: Color,
    val trackBg: Color,
    val trackInk: Color,
    val reelEmpty: Color,
    val mediaWell: Color,
    val oledRim: Color,
    val capHi: Color,
    val capMid: Color,
    val capLo: Color,
    val capSpec: Color,
    val pressedHi: Color,
    val pressedLo: Color,
    val shadowLight: Color,
    val shadowDark: Color,
    val shadowTight: Color,
    val ink: Color,
    val inkMuted: Color,
    val etch: Color
)

private val Op1LightPalette = Op1Palette(
    chassis = Color(0xFFC8C7C0),
    chassisTopHighlight = Color(0xCCFFFFFF),
    chassisTopBorder = Color(0x3D000000),
    seam = Color(0xFF1A1B1E),
    tileFlat = Color(0xFFE6E5DF),
    tileAlt = Color(0xFFEFEEE9),
    trackBg = Color(0xFFCDCCC5),
    trackInk = Color(0xFF52514B),
    reelEmpty = Color(0xFFBEBDB5),
    mediaWell = Color(0xFFC4C3BC),
    oledRim = Color(0x26FFFFFF),
    // Soft matte PBT keycaps nearly matching the surrounding stone tile — zero glossy plastic sheen.
    capHi = Color(0xFFECEBE6),
    capMid = Color(0xFFE5E4DE),
    capLo = Color(0xFFDAD9D2),
    capSpec = Color(0x52FFFFFF),
    pressedHi = Color(0xFFD4D3CC),
    pressedLo = Color(0xFFEAE9E4),
    shadowLight = Color(0xEAFFFFFF),
    shadowDark = Color(0x42000000),
    shadowTight = Color(0x22000000),
    ink = Color(0xFF1D1D20),
    inkMuted = Color(0xFF5C5B55),
    etch = Color(0x70161618)
)

private val Op1DarkPalette = Op1Palette(
    chassis = Color(0xFF1B1C20),
    chassisTopHighlight = Color(0x1EFFFFFF),
    chassisTopBorder = Color(0xD9000000),
    seam = Color(0xFF050506),
    tileFlat = Color(0xFF23252B),
    tileAlt = Color(0xFF1E2025),
    trackBg = Color(0xFF272930),
    trackInk = Color(0xFF8C8E98),
    reelEmpty = Color(0xFF15161A),
    mediaWell = Color(0xFF15161B),
    oledRim = Color(0x20FFFFFF),
    // Soft powdery matte anodized dark PBT caps close to tileFlat, lifted by velvety feathered shadows.
    capHi = Color(0xFF2A2C33),
    capMid = Color(0xFF24262C),
    capLo = Color(0xFF1E2026),
    capSpec = Color(0x18FFFFFF),
    pressedHi = Color(0xFF18191E),
    pressedLo = Color(0xFF26282F),
    shadowLight = Color(0x22FFFFFF),
    shadowDark = Color(0xD8000000),
    shadowTight = Color(0x88000000),
    ink = Color(0xFFD2D1CB),
    inkMuted = Color(0xFF90929A),
    etch = Color(0x5CD2D1CB)
)

@Composable
fun op1Palette(): Op1Palette {
    val light = LocalKistColors.current.canvas.luminance() > 0.5f
    return if (light) Op1LightPalette else Op1DarkPalette
}

val Op1SeamWidth = 1.5.dp
val Op1TileCorner = 2.dp
val Op1ChassisPadH = 7.dp

/**
 * Deterministic tileable bead-blasted anodized aluminum shaders, baked once per process.
 * - [fineShader] (`128×128 px`, 1×1 satin grain): delicate finish for inner index bays, day bars, and file tiles.
 * - [chassisShader] (`160×160 px`, 2×2 directional micro-beads): crisp bead-blasted aluminum finish for the
 *   outer unibody housing and side rail.
 */
private object Op1GrainTexture {
    val fineShader: BitmapShader by lazy {
        val size = 128
        val pixels = IntArray(size * size)
        var state = 0x5A17C3E9
        for (i in pixels.indices) {
            state = state xor (state shl 13)
            state = state xor (state ushr 17)
            state = state xor (state shl 5)
            val v = state and 0xFF
            val shade = if (v > 127) 0xFF else 0x00
            val a = ((kotlin.math.abs(v - 128) * 2).coerceIn(0, 255))
            pixels[i] = (a shl 24) or (shade shl 16) or (shade shl 8) or shade
        }
        val bmp = Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
        BitmapShader(bmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
    }

    val chassisShader: BitmapShader by lazy {
        val size = 160
        val pixels = IntArray(size * size)
        var state = 0x5A17C3E9
        var y = 0
        while (y < size) {
            var x = 0
            while (x < size) {
                state = state xor (state shl 13)
                state = state xor (state ushr 17)
                state = state xor (state shl 5)
                val v = state and 0xFF
                val bright = v > 127
                val strength = (kotlin.math.abs(v - 128) * 2).coerceIn(0, 255)
                val hiShade = if (bright) 0xFF else 0x00
                val loShade = if (bright) 0xD8 else 0x00
                val topPixel = (strength shl 24) or (hiShade shl 16) or (hiShade shl 8) or hiShade
                val botAlpha = (strength * 3) / 4
                val botPixel = (botAlpha shl 24) or (loShade shl 16) or (loShade shl 8) or loShade
                val row0 = y * size + x
                val row1 = (y + 1) * size + x
                pixels[row0] = topPixel
                pixels[row0 + 1] = topPixel
                pixels[row1] = botPixel
                pixels[row1 + 1] = botPixel
                x += 2
            }
            y += 2
        }
        val bmp = Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
        BitmapShader(bmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
    }
}

/**
 * Bead-blasted anodized aluminum micro-grain overlay painted strictly behind children (`onDrawBehind`),
 * directly over a preceding `.background(...)`, so it never bleeds over inner cards, OLEDs, or scrolling
 * content. Set [coarse] = true for the outer aluminum housing and false for subtle inner satin accents.
 */
fun Modifier.op1MicroGrain(alpha: Float = 0.042f, coarse: Boolean = false): Modifier = this.drawWithCache {
    val a = (alpha.coerceIn(0f, 1f) * 255f).toInt()
    val paint = if (a > 0) {
        Paint().apply {
            shader = if (coarse) Op1GrainTexture.chassisShader else Op1GrainTexture.fineShader
            this.alpha = a
        }
    } else null
    onDrawBehind {
        if (paint != null) {
            drawIntoCanvas { canvas ->
                canvas.nativeCanvas.drawRect(0f, 0f, size.width, size.height, paint)
            }
        }
    }
}

/**
 * Subtle flush glass sheen + whisper-fine horizontal OLED scanline grid drawn gently over pitch-black
 * `#050506` display windows. Cached via `drawWithCache` so 60 fps OLED cursor/ticker updates incur zero allocations.
 */
fun Modifier.op1OledGlass(): Modifier = this.drawWithCache {
    val sheenBrush = Brush.verticalGradient(
        colors = listOf(Color.White.copy(alpha = 0.055f), Color.Transparent),
        startY = 0f,
        endY = 12.dp.toPx().coerceAtMost(size.height)
    )
    val step = 3.dp.toPx()
    val stroke = 0.6.dp.toPx()
    val scanColor = Color.White.copy(alpha = 0.022f)
    onDrawWithContent {
        drawContent()
        drawRect(brush = sheenBrush)
        var y = step
        while (y < size.height) {
            drawLine(scanColor, Offset(0f, y), Offset(size.width, y), strokeWidth = stroke)
            y += step
        }
    }
}

/**
 * Whisper-thin overhead milled lip catchlight along the very top edge (`y = 0`) of a matte hardware tile
 * directly beneath a 1,5 dp black seam — gives each tile subtle physical thickness with zero clutter.
 */
fun Modifier.op1TopCatchlight(isLight: Boolean): Modifier = this.drawWithCache {
    val stroke = 0.75.dp.toPx()
    val color = Color.White.copy(alpha = if (isLight) 0.42f else 0.055f)
    onDrawWithContent {
        drawContent()
        drawLine(color, Offset(0f, stroke * 0.5f), Offset(size.width, stroke * 0.5f), strokeWidth = stroke)
    }
}

/**
 * Milled CNC recess bezel around the outer modular seam cutout: subtle top-left recessed shadow +
 * bottom-right specular catchlight cached via `drawWithCache`.
 */
fun Modifier.op1RecessedBezel(palette: Op1Palette, cornerRadius: Dp = 6.dp): Modifier = this.drawWithCache {
    val r = cornerRadius.toPx()
    val stroke = 1.dp.toPx()
    val isLight = palette.chassis.luminance() > 0.5f
    val topLeftShade = if (isLight) Color.Black.copy(alpha = 0.24f) else Color.Black.copy(alpha = 0.72f)
    val bottomRightCatch = if (isLight) Color.White.copy(alpha = 0.78f) else Color.White.copy(alpha = 0.14f)
    val half = stroke * 0.5f
    val brush = Brush.linearGradient(
        colors = listOf(topLeftShade, Color.Transparent, bottomRightCatch),
        start = Offset(0f, 0f),
        end = Offset(size.width, size.height)
    )
    val topLeft = Offset(-half, -half)
    val rectSize = androidx.compose.ui.geometry.Size(size.width + stroke, size.height + stroke)
    val cr = CornerRadius(r + half, r + half)
    val style = Stroke(width = stroke)
    onDrawBehind {
        drawRoundRect(
            brush = brush,
            topLeft = topLeft,
            size = rectSize,
            cornerRadius = cr,
            style = style
        )
    }
}

/**
 * True OP-1 Field neumorphic extrusion rendered with Gaussian BlurMaskFilter on Android Canvas.
 * All native `Paint`, `BlurMaskFilter`, `Path`, and `Brush` objects are cached via `drawWithCache`
 * so press spring animations and scroll repaints incur zero per-frame allocations.
 */
fun Modifier.neumorphicCap(
    palette: Op1Palette,
    cornerRadius: Dp,
    pressed: Boolean = false
): Modifier = this.drawWithCache {
    val r = cornerRadius.toPx().coerceAtMost(minOf(size.width, size.height) / 2f)
    val cr = CornerRadius(r, r)
    val isLight = palette.chassis.luminance() > 0.5f
    val moatExpand = 1.2.dp.toPx()
    val moatColor = Color.Black.copy(alpha = if (isLight) 0.08f else 0.34f)
    val moatTopLeft = Offset(-moatExpand, -moatExpand)
    val moatSize = androidx.compose.ui.geometry.Size(size.width + moatExpand * 2, size.height + moatExpand * 2)
    val moatCr = CornerRadius(r + moatExpand, r + moatExpand)
    val clip = Path().apply {
        addRoundRect(RoundRect(Rect(0f, 0f, size.width, size.height), cr))
    }

    if (!pressed) {
        val lightOffset = (-3.2f).dp.toPx()
        val lightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.shadowLight.toArgb()
            maskFilter = BlurMaskFilter(6.5.dp.toPx().coerceAtLeast(1f), BlurMaskFilter.Blur.NORMAL)
        }
        val dx = 4.0.dp.toPx()
        val dy = 5.0.dp.toPx()
        val darkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.shadowDark.toArgb()
            maskFilter = BlurMaskFilter(8.0.dp.toPx().coerceAtLeast(1f), BlurMaskFilter.Blur.NORMAL)
        }
        val tdx = 1.2.dp.toPx()
        val tdy = 1.8.dp.toPx()
        val tightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.shadowTight.toArgb()
            maskFilter = BlurMaskFilter(2.6.dp.toPx().coerceAtLeast(1f), BlurMaskFilter.Blur.NORMAL)
        }
        val capBrush = Brush.linearGradient(
            colors = listOf(palette.capHi, palette.capMid, palette.capLo),
            start = Offset(0f, 0f),
            end = Offset(size.width * 0.9f, size.height)
        )
        val dishBrush = Brush.radialGradient(
            colors = listOf(
                Color.Black.copy(alpha = if (isLight) 0.035f else 0.12f),
                Color.Transparent
            ),
            center = Offset(size.width * 0.52f, size.height * 0.52f),
            radius = maxOf(size.width, size.height) * 0.46f
        )
        val grainPaint = Paint().apply {
            shader = Op1GrainTexture.fineShader
            alpha = 7
        }
        val specBrush = Brush.linearGradient(
            colors = listOf(palette.capSpec, Color.Transparent),
            start = Offset(0f, 0f),
            end = Offset(size.width * 0.42f, size.height * 0.55f)
        )
        val specStroke = Stroke(width = 1.5.dp.toPx())

        onDrawBehind {
            drawRoundRect(color = moatColor, topLeft = moatTopLeft, size = moatSize, cornerRadius = moatCr)
            drawIntoCanvas { canvas ->
                val nc = canvas.nativeCanvas
                nc.drawRoundRect(lightOffset, lightOffset, size.width + lightOffset, size.height + lightOffset, r, r, lightPaint)
                nc.drawRoundRect(dx, dy, size.width + dx, size.height + dy, r, r, darkPaint)
                nc.drawRoundRect(tdx, tdy, size.width + tdx, size.height + tdy, r, r, tightPaint)
            }
            drawRoundRect(brush = capBrush, cornerRadius = cr)
            clipPath(clip) {
                drawRoundRect(brush = dishBrush, cornerRadius = cr)
                drawIntoCanvas { canvas ->
                    canvas.nativeCanvas.drawRect(0f, 0f, size.width, size.height, grainPaint)
                }
                drawRoundRect(brush = specBrush, cornerRadius = cr, style = specStroke)
            }
        }
    } else {
        val pressedBrush = Brush.linearGradient(
            colors = listOf(palette.pressedHi, palette.pressedLo),
            start = Offset(0f, 0f),
            end = Offset(size.width, size.height)
        )
        val insetBlur = 4.dp.toPx().coerceAtLeast(1f)
        val innerDark = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 4.dp.toPx()
            color = palette.shadowDark.toArgb()
            maskFilter = BlurMaskFilter(insetBlur, BlurMaskFilter.Blur.NORMAL)
        }
        val innerLight = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3.dp.toPx()
            color = palette.shadowLight.toArgb()
            maskFilter = BlurMaskFilter(insetBlur, BlurMaskFilter.Blur.NORMAL)
        }
        val n1 = (-1f).dp.toPx()
        val p1 = 1.dp.toPx()
        val p2 = 2.dp.toPx()

        onDrawBehind {
            drawRoundRect(color = moatColor, topLeft = moatTopLeft, size = moatSize, cornerRadius = moatCr)
            drawRoundRect(brush = pressedBrush, cornerRadius = cr)
            clipPath(clip) {
                drawIntoCanvas { canvas ->
                    val nc = canvas.nativeCanvas
                    nc.drawRoundRect(n1, n1, size.width + p2, size.height + p2, r, r, innerDark)
                    nc.drawRoundRect(p2, p2, size.width + p1, size.height + p1, r, r, innerLight)
                }
            }
        }
    }
}

/**
 * Whisper-subtle matte recessed dot-grid background for the empty reel tray, pre-baked once per
 * palette/density into a tiled `BitmapShader` (1 GPU draw call instead of ~1,500 `drawCircle` calls).
 */
fun Modifier.op1ReelBackground(palette: Op1Palette): Modifier = this
    .background(palette.reelEmpty)
    .drawWithCache {
        val stepPx = 14.dp.toPx().roundToInt().coerceAtLeast(8)
        val r = 0.65.dp.toPx().coerceAtLeast(1f)
        val dotColor = palette.ink.copy(alpha = if (palette.reelEmpty.luminance() > 0.5f) 0.08f else 0.055f)
        val tile = Bitmap.createBitmap(stepPx, stepPx, Bitmap.Config.ARGB_8888)
        val tileCanvas = android.graphics.Canvas(tile)
        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = dotColor.toArgb() }
        tileCanvas.drawCircle(stepPx * 0.5f, stepPx * 0.5f, r, dotPaint)
        val tiledPaint = Paint().apply {
            shader = BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        }
        onDrawBehind {
            drawIntoCanvas { canvas ->
                canvas.nativeCanvas.drawRect(0f, 0f, size.width, size.height, tiledPaint)
            }
        }
    }

/**
 * Standalone machined aluminum chassis band — used for floating modal sheets such as MemoryInspectorSheet's
 * bottom action deck so sheets share the exact same physical OP-1 hardware look.
 */
@Composable
fun Op1ChassisBand(
    modifier: Modifier = Modifier,
    topEdge: Boolean = true,
    bottomPad: Dp = 0.dp,
    topPad: Dp = 6.dp,
    seamTopPad: Dp = Op1SeamWidth,
    seamBottomPad: Dp = Op1SeamWidth,
    roundTop: Boolean = true,
    roundBottom: Boolean = true,
    content: @Composable BoxScope.() -> Unit
) {
    val palette = op1Palette()
    val seamShape = RoundedCornerShape(
        topStart = if (roundTop) 5.dp else 0.dp,
        topEnd = if (roundTop) 5.dp else 0.dp,
        bottomStart = if (roundBottom) 5.dp else 0.dp,
        bottomEnd = if (roundBottom) 5.dp else 0.dp
    )
    val isLight = palette.chassis.luminance() > 0.5f
    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(palette.chassis)
            .op1MicroGrain(if (isLight) 0.058f else 0.048f, coarse = true)
            .drawWithContent {
                drawContent()
                if (topEdge) {
                    val stroke = 1.dp.toPx()
                    drawLine(palette.chassisTopBorder, Offset(0f, stroke / 2f), Offset(size.width, stroke / 2f), stroke)
                    drawLine(palette.chassisTopHighlight, Offset(0f, stroke * 1.5f), Offset(size.width, stroke * 1.5f), stroke)
                }
            }
            .padding(start = Op1ChassisPadH, end = Op1ChassisPadH, top = topPad, bottom = bottomPad)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(seamShape)
                .background(palette.seam)
                .padding(start = Op1SeamWidth, end = Op1SeamWidth, top = seamTopPad, bottom = seamBottomPad),
            content = content
        )
    }
}

/**
 * Continuous right-hand aluminum bezel rail running unbroken from header to bottom keybed: top micro-hole,
 * illuminated calibration ruler ticks locked strictly onto the etched marks as you scroll (read in the draw
 * phase via [scrollProgress] so scrolling causes zero recomposition), and recessed `K·01` at bottom right.
 */
@Composable
fun Op1UnibodySideRail(
    accentColor: Color,
    scrollProgress: () -> Float = { 0f },
    busy: Boolean = false,
    modifier: Modifier = Modifier
) {
    val palette = op1Palette()
    val colors = LocalKistColors.current
    val animatedAccent by animateColorAsState(accentColor, tween(220), label = "rail-accent")
    Column(
        modifier = modifier
            .width(12.dp)
            .fillMaxHeight()
            .padding(top = 8.dp, bottom = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        // Drilled top pinhole: dark recess at rest, soft pulsing mode-coloured micro-LED while working.
        if (busy) {
            Led(color = animatedAccent, size = 3.5.dp, blinking = true)
        } else {
            Box(
                modifier = Modifier
                    .size(3.5.dp)
                    .clip(CircleShape)
                    .background(palette.seam.copy(alpha = 0.72f))
            )
        }
        Canvas(
            modifier = Modifier
                .weight(1f)
                .width(12.dp)
                .padding(vertical = 14.dp)
        ) {
            val isLight = palette.chassis.luminance() > 0.5f
            val count = 25
            val step = if (count > 1) size.height / (count - 1) else 0f
            val cx = size.width / 2f
            val exactIndex = scrollProgress().coerceIn(0f, 1f) * (count - 1)
            val lipOffset = 0.85.dp.toPx()

            for (i in 0 until count) {
                val y = i * step
                val isMajor = i % 4 == 0
                val baseHalf = if (isMajor) 3.4.dp.toPx() else 1.8.dp.toPx()
                val litHalf = if (isMajor) 4.2.dp.toPx() else 3.1.dp.toPx()

                // CNC-etched/sunken groove on every tick: dark carved channel + crisp lower lip catchlight.
                drawLine(
                    color = Color.Black.copy(alpha = if (isLight) (if (isMajor) 0.44f else 0.30f) else (if (isMajor) 0.92f else 0.72f)),
                    start = Offset(cx - baseHalf, y),
                    end = Offset(cx + baseHalf, y),
                    strokeWidth = 1.15.dp.toPx()
                )
                drawLine(
                    color = Color.White.copy(alpha = if (isLight) (if (isMajor) 0.86f else 0.64f) else (if (isMajor) 0.28f else 0.17f)),
                    start = Offset(cx - baseHalf, y + lipOffset),
                    end = Offset(cx + baseHalf, y + lipOffset),
                    strokeWidth = 0.85.dp.toPx()
                )

                // Continuous smooth LED crossfade across adjacent etched notches so the approaching tick
                // clearly illuminates before handoff on all tabs (Stream orange, Vault yellow, Ask blue).
                val dist = abs(i - exactIndex)
                if (dist < 1.35f) {
                    val raw = (1f - dist / 1.35f).coerceIn(0f, 1f)
                    val lit = raw * (2f - raw) // ease-out ramp: approaching tick glows ~0.68 at midpoint
                    val half = baseHalf + (litHalf - baseHalf) * lit
                    // Soft LED bloom inside the carved notch
                    drawLine(
                        color = animatedAccent.copy(alpha = lit * 0.28f),
                        start = Offset(cx - half, y),
                        end = Offset(cx + half, y),
                        strokeWidth = 3.2.dp.toPx()
                    )
                    // Crisp illuminated core locked strictly onto the etched tick
                    drawLine(
                        color = animatedAccent.copy(alpha = (0.30f + 0.70f * lit).coerceIn(0f, 1f)),
                        start = Offset(cx - half, y),
                        end = Offset(cx + half, y),
                        strokeWidth = (1.35f + 0.65f * lit).dp.toPx()
                    )
                }
            }
        }
        // Vertical recessed `K·01` hardware flair stamped into the lower-right aluminum flange.
        Op1RecessedText(
            text = "K·01",
            style = TextStyle(
                fontFamily = Exo2,
                fontWeight = FontWeight.Normal,
                fontSize = 9.sp,
                letterSpacing = 1.sp
            ),
            color = palette.etch,
            isLight = palette.chassis.luminance() > 0.5f,
            modifier = Modifier
                .layout { measurable, constraints ->
                    val placeable = measurable.measure(
                        constraints.copy(minWidth = 0, minHeight = 0, maxWidth = Int.MAX_VALUE)
                    )
                    layout(placeable.height, placeable.width) {
                        placeable.place(
                            x = -(placeable.width - placeable.height) / 2,
                            y = (placeable.width - placeable.height) / 2
                        )
                    }
                }
                .graphicsLayer { rotationZ = -90f }
        )
    }
}

/**
 * Kist-native 3×3 OLED Memory Matrix: nine miniature phosphor archive compartments representing Kist's
 * local memory chest. Never uses audio/tape metaphors.
 * - Mode 0 (Stream): calm grid with one active compartment gently breathing and stepping with scroll.
 * - Mode 1 (Vault): quiet row-by-row amber index sweep across the vault grid.
 * - Mode 2 (Ask): subtle cobalt semantic constellation breathing (livelier while [busy]).
 * - [pinnedCell]: when set (e.g., Memory Inspector), gently pulses that specific memory's compartment.
 */
@Composable
fun Op1OledModeGlyph(
    modeIndex: Int,
    accentColor: Color,
    busy: Boolean = false,
    scrollProgress: () -> Float = { 0f },
    pinnedCell: Int? = null,
    size: Dp = 15.dp,
    modifier: Modifier = Modifier
) {
    val colors = LocalKistColors.current
    val transition = rememberInfiniteTransition(label = "oled-memory-matrix")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 9f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = when {
                    busy -> 2_200
                    modeIndex == 1 -> 5_400
                    modeIndex == 2 -> 4_200
                    else -> 24_000
                },
                easing = LinearEasing
            )
        ),
        label = "oled-matrix-phase"
    )
    val breath by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (busy) 1_000 else 2_800, easing = LinearEasing)
        ),
        label = "oled-matrix-breath"
    )
    Canvas(modifier = modifier.size(size)) {
        val cols = 3
        val rows = 3
        val gap = 1.4.dp.toPx()
        val cellW = (this.size.width - gap * (cols - 1)) / cols
        val cellH = (this.size.height - gap * (rows - 1)) / rows
        val radius = CornerRadius(0.9.dp.toPx(), 0.9.dp.toPx())
        val baseDim = colors.displayMuted.copy(alpha = 0.28f)
        val pulse = 0.58f + 0.42f * ((sin(breath.toDouble()).toFloat() + 1f) * 0.5f)

        val progress = scrollProgress().coerceIn(0f, 1f)
        val scrollCell = (progress * 8f).toInt()
        val activeStreamCell = pinnedCell?.let { ((it % 9) + 9) % 9 }
            ?: if (progress > 0.01f) scrollCell else (phase.toInt() % 9)
        val sweepRow = (phase / 3f).toInt() % 3

        for (r in 0 until rows) {
            for (c in 0 until cols) {
                val idx = r * cols + c
                val left = c * (cellW + gap)
                val top = r * (cellH + gap)
                val cellColor = when {
                    pinnedCell != null -> {
                        if (idx == activeStreamCell) accentColor.copy(alpha = pulse) else baseDim
                    }
                    modeIndex == 0 -> {
                        when {
                            idx == activeStreamCell -> accentColor.copy(alpha = pulse)
                            busy && idx == (activeStreamCell + 1) % 9 -> accentColor.copy(alpha = 0.35f)
                            else -> baseDim
                        }
                    }
                    modeIndex == 1 -> {
                        val rowLit = r == sweepRow
                        if (rowLit) accentColor.copy(alpha = 0.35f + 0.50f * pulse) else baseDim
                    }
                    else -> {
                        // Ask: staggered constellation cells breathing in offset sine phases
                        val wave = ((sin((breath + idx * 0.95f).toDouble()).toFloat() + 1f) * 0.5f)
                        val threshold = if (busy) 0.48f else 0.72f
                        if (wave > threshold) {
                            val strength = ((wave - threshold) / (1f - threshold)).coerceIn(0f, 1f)
                            accentColor.copy(alpha = 0.32f + 0.65f * strength)
                        } else {
                            baseDim
                        }
                    }
                }
                drawRoundRect(
                    color = cellColor,
                    topLeft = Offset(left, top),
                    size = androidx.compose.ui.geometry.Size(cellW, cellH),
                    cornerRadius = radius
                )
            }
        }
    }
}

/** Classic hardware timecode clock: ISO date + `HH:mm` with a calm 1 Hz breathing colon heartbeat. */
@Composable
private fun Op1OledClock(dateStamp: String, clock: String) {
    val colors = LocalKistColors.current
    val transition = rememberInfiniteTransition(label = "oled-clock-colon")
    val colonAlpha by transition.animateFloat(
        initialValue = 1f,
        targetValue = 0.26f,
        animationSpec = infiniteRepeatable(tween(1_000, easing = LinearEasing), RepeatMode.Reverse),
        label = "oled-colon-alpha"
    )
    val style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp)
    val parts = clock.split(":", limit = 2)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(text = "$dateStamp · ", style = style, color = colors.displayInk, maxLines = 1)
        if (parts.size == 2) {
            Text(text = parts[0], style = style, color = colors.displayInk, maxLines = 1)
            Text(text = ":", style = style, color = colors.displayInk.copy(alpha = colonAlpha), maxLines = 1)
            Text(text = parts[1], style = style, color = colors.displayInk, maxLines = 1)
        } else {
            Text(text = clock, style = style, color = colors.displayInk, maxLines = 1)
        }
    }
}

/**
 * Unibody OP-1 top instrument header sitting directly inside the continuous 1.5.dp black seam frame:
 * flush inlaid pitch-black OLED readout on the left + physical extruded circular `ENG` key on the right.
 */
@Composable
fun Op1UnibodyHeader(
    modeIndex: Int,
    modeColor: Color,
    counterLabel: String,
    counter: Int,
    counterColor: Color,
    clock: String,
    dateStamp: String,
    ticker: TickerLine,
    statuses: List<StatusWord>,
    busy: Boolean,
    busyLabel: String?,
    engineReady: Boolean,
    compact: Boolean,
    onOpenEngine: () -> Unit,
    onToggleStyle: () -> Unit,
    scrollProgress: () -> Float = { 0f },
    modifier: Modifier = Modifier,
    /** Tapping the ticker line (e.g. `NEXT …` opens the Vault DATES view); `null` leaves it inert. */
    onTickerClick: (() -> Unit)? = null
) {
    val colors = LocalKistColors.current
    val palette = op1Palette()
    val haptics = rememberKistHaptics()
    val tickerTap = if (onTickerClick != null && !busy) {
        Modifier.clickable(onClickLabel = "Open") { haptics.tick(); onTickerClick() }
    } else {
        Modifier
    }
    val animatedModeColor by animateColorAsState(modeColor, tween(220), label = "oled-mode-color")
    val oledShape = RoundedCornerShape(topStart = 4.dp, topEnd = Op1TileCorner, bottomStart = Op1TileCorner, bottomEnd = Op1TileCorner)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .animateContentSize(animationSpec = spring(stiffness = Spring.StiffnessMediumLow)),
        horizontalArrangement = Arrangement.spacedBy(Op1SeamWidth)
    ) {
        // Left inlaid pitch-black glass OLED readout (with crisp 1.dp glass bezel rim + subtle glass sheen).
        Column(
            modifier = Modifier
                .weight(1f)
                .clip(oledShape)
                .background(colors.display)
                .op1OledGlass()
                .border(1.dp, palette.oledRim, oledShape)
                .padding(horizontal = 10.dp, vertical = if (compact) 7.dp else 8.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 0.dp else 6.dp)
        ) {
            if (compact) {
                Row(
                    modifier = Modifier.fillMaxWidth().height(34.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    DotMatrixText(
                        text = "%03d".format(counter.coerceIn(0, 9999)),
                        lit = if (busy) animatedModeColor else counterColor,
                        unlit = LcdGhost,
                        pitch = 2.0.dp,
                        dimLeadingZeros = true,
                        modifier = Modifier.clickable {
                            haptics.tick()
                            onToggleStyle()
                        }
                    )
                    Box(Modifier.width(1.dp).height(16.dp).background(colors.displayDim))
                    Row(
                        modifier = Modifier.weight(1f).then(tickerTap),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Op1OledTickerOrMeter(ticker, animatedModeColor, busy, busyLabel, bars = 18)
                    }
                    Op1OledModeGlyph(
                        modeIndex = modeIndex,
                        accentColor = animatedModeColor,
                        busy = busy,
                        scrollProgress = scrollProgress,
                        size = 13.dp
                    )
                    Op1StatusWordsRow(
                        words = statuses,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .clickable {
                                haptics.keyPress()
                                onOpenEngine()
                            }
                            .padding(horizontal = 2.dp, vertical = 4.dp)
                    )
                }
            } else {
                // Clean open OP-1 OLED panel: bold 5x7 dot-matrix counter with dim ghost leading zeros on
                // left, calm negative space in the middle, telemetry on right; bottom row scrolls ticker
                // text cleanly to the left of a compact bottom-right 3x3 Memory Matrix.
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Bottom
                ) {
                    Column(
                        modifier = Modifier.clickable {
                            haptics.tick()
                            onToggleStyle()
                        },
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = counterLabel,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp, letterSpacing = 0.8.sp),
                            color = colors.displayMuted
                        )
                        DotMatrixText(
                            text = "%04d".format(counter.coerceIn(0, 9999)),
                            lit = if (busy) animatedModeColor else counterColor,
                            unlit = LcdGhost,
                            pitch = 2.85.dp,
                            dimLeadingZeros = true
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    Column(
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Op1OledClock(dateStamp = dateStamp, clock = clock)
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .clickable {
                                    haptics.keyPress()
                                    onOpenEngine()
                                },
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val activeModeLabel = listOf("STREAM", "VAULT", "ASK").getOrElse(modeIndex) { "STREAM" }
                            Text(
                                text = activeModeLabel,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp),
                                fontWeight = FontWeight.Bold,
                                color = animatedModeColor,
                                maxLines = 1
                            )
                            Op1StatusWordsRow(words = statuses)
                        }
                    }
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(colors.displayDim))
                Row(
                    modifier = Modifier.fillMaxWidth().height(16.dp).then(tickerTap),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Op1OledTickerOrMeter(ticker, animatedModeColor, busy, busyLabel, bars = 24)
                    Op1OledModeGlyph(
                        modeIndex = modeIndex,
                        accentColor = animatedModeColor,
                        busy = busy,
                        scrollProgress = scrollProgress,
                        size = 13.dp
                    )
                }
            }
        }

        // Right physical extruded `ENG` circular key (opens Local Engine, LED shows ready/working/idle).
        val engLed = when {
            busy -> animatedModeColor
            engineReady -> colors.ledGreen
            else -> palette.inkMuted.copy(alpha = 0.4f)
        }
        Op1CircleKey(
            onClick = onOpenEngine,
            description = "Local Engine",
            diameter = 38.dp,
            cornerShape = RoundedCornerShape(topStart = Op1TileCorner, topEnd = 4.dp, bottomStart = Op1TileCorner, bottomEnd = Op1TileCorner),
            modifier = Modifier.width(54.dp).fillMaxHeight()
        ) { ink ->
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Led(color = engLed, size = 5.5.dp, blinking = busy)
                Op1RecessedText(
                    text = "ENG",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 7.8.sp, letterSpacing = 0.4.sp),
                    color = ink,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun Op1StatusWordsRow(words: List<StatusWord>, modifier: Modifier = Modifier) {
    val colors = LocalKistColors.current
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        words.forEach { word ->
            Text(
                text = word.label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp),
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                color = when (word.state) {
                    StatusState.OFF -> LcdGhost
                    StatusState.ON -> colors.displayInk
                    StatusState.READY -> colors.ledGreen
                    StatusState.BUSY -> colors.signal
                }
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RowScope.Op1OledTickerOrMeter(
    ticker: TickerLine,
    modeColor: Color,
    busy: Boolean,
    busyLabel: String?,
    bars: Int
) {
    val colors = LocalKistColors.current
    if (busy) {
        Box(Modifier.size(width = 2.dp, height = 9.dp).clip(RoundedCornerShape(1.dp)).background(modeColor))
        Text(
            text = busyLabel ?: "WORKING",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
            color = modeColor,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
        ActivityMeter(busy = true, color = modeColor, modifier = Modifier.weight(1f), bars = bars)
    } else {
        Box(Modifier.size(width = 2.dp, height = 9.dp).clip(RoundedCornerShape(1.dp)).background(modeColor))
        Text(
            text = ticker.key,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
            color = modeColor,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
        Text(
            text = ticker.text,
            style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp),
            color = colors.displayInk,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            modifier = Modifier
                .weight(1f)
                .basicMarquee(
                    iterations = Int.MAX_VALUE,
                    initialDelayMillis = 2_000,
                    velocity = 28.dp
                )
        )
    }
}

/**
 * Laser-etched / stamped anodized metal text: draws a subtle lower-lip light catch underneath the glyph
 * and a crisp dark shadow along the upper inner wall so the text reads as physically recessed into metal.
 * Set [deep] = true for deeper stamped numerals (like the left memory slot numbers).
 */
@Composable
fun Op1RecessedText(
    text: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    fontWeight: FontWeight? = null,
    deep: Boolean = false,
    isLight: Boolean = op1Palette().tileFlat.luminance() > 0.5f
) {
    val resolvedStyle = if (fontWeight != null) style.copy(fontWeight = fontWeight) else style
    val lipOffset = if (deep) 0.75.dp else 0.75.dp
    val lipAlpha = when {
        isLight && deep -> 0.88f
        isLight -> 0.82f
        deep -> 0.16f
        else -> 0.13f
    }
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        // Razor-thin bottom lip catchlight (overhead light grazes the lower carved rim of the trench).
        Text(
            text = text,
            style = resolvedStyle,
            color = Color.White.copy(alpha = lipAlpha),
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.offset(y = lipOffset)
        )
        // Subtle upper inner cavity shadow directly above the sunken glyph.
        if (deep) {
            Text(
                text = text,
                style = resolvedStyle,
                color = Color.Black.copy(alpha = if (isLight) 0.30f else 0.88f),
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.offset(y = (-0.6).dp)
            )
        }
        // Sunken carved cavity fill + tight dark upper rim shadow.
        Text(
            text = text,
            style = resolvedStyle.copy(
                shadow = Shadow(
                    color = if (isLight) Color.Black.copy(alpha = if (deep) 0.32f else 0.24f) else Color.Black.copy(alpha = 0.90f),
                    offset = Offset(0f, if (isLight) -1.0f else -1.4f),
                    blurRadius = if (isLight) 0.5f else 0.8f
                )
            ),
            color = color,
            maxLines = 1,
            softWrap = false
        )
    }
}

/** Matte anodized day/track header strip closed cleanly underneath with a crisp `palette.seam` rule. */
@Composable
fun Op1DayTrackBar(
    title: String,
    trailing: String,
    accentTrailing: Boolean = false,
    accentColor: Color? = null,
    modifier: Modifier = Modifier
) {
    val palette = op1Palette()
    val colors = LocalKistColors.current
    val resolvedAccent = accentColor ?: colors.signal
    val isLight = palette.tileFlat.luminance() > 0.5f
    val trackStyle = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp, letterSpacing = 0.6.sp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(palette.seam)
            .padding(bottom = Op1SeamWidth)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(Op1TileCorner))
                .background(palette.trackBg)
                .op1MicroGrain(if (isLight) 0.055f else 0.042f)
                .op1TopCatchlight(isLight)
                .padding(horizontal = 10.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (accentTrailing) {
                    Box(
                        modifier = Modifier
                            .size(4.dp)
                            .clip(RoundedCornerShape(1.dp))
                            .background(resolvedAccent)
                    )
                }
                Op1RecessedText(
                    text = title,
                    style = trackStyle,
                    color = palette.trackInk.copy(alpha = if (isLight) 0.78f else 0.82f),
                    fontWeight = FontWeight.SemiBold,
                    isLight = isLight
                )
            }
            Op1RecessedText(
                text = trailing,
                style = trackStyle.copy(letterSpacing = 0.5.sp),
                color = if (accentTrailing) resolvedAccent else palette.trackInk.copy(alpha = if (isLight) 0.78f else 0.82f),
                fontWeight = FontWeight.Bold,
                isLight = isLight
            )
        }
    }
}

/** Flat monolithic tile sitting inside the modular 1.5.dp black seam grid. */
@Composable
fun Op1Tile(
    modifier: Modifier = Modifier,
    color: Color? = null,
    shape: RoundedCornerShape = RoundedCornerShape(Op1TileCorner),
    contentAlignment: Alignment = Alignment.Center,
    content: @Composable BoxScope.() -> Unit
) {
    val palette = op1Palette()
    Box(
        modifier = modifier
            .clip(shape)
            .background(color ?: palette.tileFlat),
        contentAlignment = contentAlignment,
        content = content
    )
}

/**
 * OLED terminal text field with a crisp blinking block cursor (`█`) in [cursorColor] instead of the
 * thin native line cursor. Tracks selection accurately and stops blinking immediately when focus clears.
 */
@Composable
fun Op1OledTextField(
    value: String,
    onValueChange: (String) -> Unit,
    cursorColor: Color,
    textStyle: TextStyle,
    modifier: Modifier = Modifier,
    singleLine: Boolean = false,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    onFocusChanged: (Boolean) -> Unit = {}
) {
    var tfv by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    if (tfv.text != value) {
        tfv = TextFieldValue(value, TextRange(value.length))
    }
    var isFocused by remember { mutableStateOf(false) }
    var textLayout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val touchZone = LocalComposerTouchZone.current
    androidx.compose.runtime.DisposableEffect(touchZone) {
        onDispose {
            if (isFocused) touchZone?.isFocused = false
        }
    }

    val blinkPhase = if (isFocused) {
        val transition = rememberInfiniteTransition(label = "oled-block-cursor")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1_060, easing = LinearEasing)
            ),
            label = "oled-cursor-phase"
        ).value
    } else {
        1f
    }
    // Crisp hardware step blink: lit for first 55% of cycle, dark for remaining 45%.
    val cursorOn = isFocused && blinkPhase < 0.55f

    BasicTextField(
        value = tfv,
        onValueChange = { next ->
            tfv = next
            if (next.text != value) onValueChange(next.text)
        },
        textStyle = textStyle,
        cursorBrush = SolidColor(Color.Transparent),
        singleLine = singleLine,
        maxLines = maxLines,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        onTextLayout = { textLayout = it },
        modifier = modifier
            .onFocusChanged { state ->
                val now = state.isFocused
                if (now != isFocused) {
                    isFocused = now
                    touchZone?.isFocused = now
                    onFocusChanged(now)
                }
            }
            .drawWithContent {
                drawContent()
                if (cursorOn && tfv.selection.collapsed) {
                    val blockW = 6.5.dp.toPx()
                    val padY = 1.dp.toPx()
                    val layout = textLayout
                    val idx = tfv.selection.end.coerceIn(0, tfv.text.length)
                    val caret = layout?.getCursorRect(idx)
                    val left = (caret?.left ?: 0f) + 1.dp.toPx()
                    val top = (caret?.top ?: 0f) + padY
                    val h = ((caret?.height ?: size.height).coerceAtLeast(13.dp.toPx()) - padY * 2f).coerceAtLeast(10.dp.toPx())
                    drawRoundRect(
                        color = cursorColor.copy(alpha = 0.92f),
                        topLeft = Offset(left.coerceAtMost((size.width - blockW).coerceAtLeast(0f)), top),
                        size = androidx.compose.ui.geometry.Size(blockW, h),
                        cornerRadius = CornerRadius(1.dp.toPx(), 1.dp.toPx())
                    )
                }
            }
    )
}

/**
 * Flush pitch-black glass OLED window inside the modular seam grid: crisp 1.dp inner glass rim + thin
 * function-coloured hairline meter along the bottom edge. When [busy] is true (e.g. Vault searching),
 * a luminous bar sweeps smoothly across the hairline meter.
 */
@Composable
fun Op1OledTile(
    accentColor: Color,
    modifier: Modifier = Modifier,
    tapeFraction: Float = 0.28f,
    busy: Boolean = false,
    content: @Composable () -> Unit
) {
    val colors = LocalKistColors.current
    val palette = op1Palette()
    val shape = RoundedCornerShape(Op1TileCorner)
    val litFraction by animateFloatAsState(
        targetValue = tapeFraction.coerceIn(0.08f, 1f),
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "oled-tape-bar"
    )
    val headTransition = rememberInfiniteTransition(label = "oled-tape-head")
    val headAlpha by headTransition.animateFloat(
        initialValue = 1f,
        targetValue = 0.35f,
        animationSpec = infiniteRepeatable(tween(1_200, easing = LinearEasing), RepeatMode.Reverse),
        label = "oled-tape-head-alpha"
    )
    val sweepFrac = if (busy) {
        headTransition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Reverse),
            label = "oled-busy-sweep"
        ).value
    } else 0f

    Column(
        modifier = modifier
            .clip(shape)
            .background(colors.display)
            .op1OledGlass()
            .border(1.dp, palette.oledRim, shape)
            .padding(horizontal = 9.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        content()
        Spacer(Modifier.height(3.dp))
        if (busy) {
            Canvas(modifier = Modifier.fillMaxWidth().height(2.dp)) {
                drawRoundRect(
                    color = colors.displayDim,
                    cornerRadius = CornerRadius(1.dp.toPx(), 1.dp.toPx())
                )
                val segW = size.width * 0.30f
                val left = sweepFrac * (size.width - segW)
                drawRoundRect(
                    color = accentColor,
                    topLeft = Offset(left, 0f),
                    size = androidx.compose.ui.geometry.Size(segW, size.height),
                    cornerRadius = CornerRadius(1.dp.toPx(), 1.dp.toPx())
                )
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth().height(2.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.weight(litFraction).fillMaxHeight().clip(RoundedCornerShape(1.dp)).background(accentColor))
                Box(Modifier.width(2.5.dp).fillMaxHeight().clip(RoundedCornerShape(1.dp)).background(colors.displayInk.copy(alpha = headAlpha)))
                if (litFraction < 0.99f) {
                    Box(Modifier.weight((1f - litFraction).coerceAtLeast(0.01f)).fillMaxHeight().clip(RoundedCornerShape(1.dp)).background(colors.displayDim))
                }
            }
        }
    }
}

/**
 * Monolithic extruded OP-1 circular keycap (CAM, IMG, DOC, +, ● SAVE, × remove, ENG). Spring-damped
 * mechanical travel + concave depression on press with tactile hardware haptics.
 */
@Composable
fun Op1CircleKey(
    onClick: () -> Unit,
    description: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    diameter: Dp = 32.dp,
    cornerShape: RoundedCornerShape = RoundedCornerShape(Op1TileCorner),
    onHaptic: (KistHaptics) -> Unit = { it.keyPress() },
    content: @Composable BoxScope.(ink: Color) -> Unit
) {
    val palette = op1Palette()
    val haptics = rememberKistHaptics()
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val activePress = pressed && enabled
    val scale by animateFloatAsState(
        targetValue = if (activePress) 0.97f else 1f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessHigh),
        label = "circ-press"
    )
    val travelY by animateFloatAsState(
        targetValue = if (activePress) 1.5f else 0f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessHigh),
        label = "circ-travel"
    )
    val ink = if (enabled) palette.ink.copy(alpha = 0.80f) else palette.inkMuted.copy(alpha = 0.48f)
    Op1Tile(
        shape = cornerShape,
        modifier = modifier
            .semantics { contentDescription = description }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = {
                    onHaptic(haptics)
                    onClick()
                }
            )
    ) {
        Box(
            modifier = Modifier
                .size(diameter)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationY = travelY.dp.toPx()
                }
                .neumorphicCap(palette = palette, cornerRadius = diameter / 2, pressed = activePress),
            contentAlignment = Alignment.Center
        ) {
            content(ink)
        }
    }
}

/** Crisp solid OP-1 orange record/save dot — subtle when idle, calm hardware heartbeat pulse when armed. */
@Composable
fun Op1RecordDot(armed: Boolean, color: Color = LocalKistColors.current.signal) {
    val size = if (armed) 11.dp else 9.dp
    val pulseAlpha = if (armed) {
        val t = rememberInfiniteTransition(label = "rec-pulse")
        t.animateFloat(
            initialValue = 1f,
            targetValue = 0.68f,
            animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Reverse),
            label = "rec-alpha"
        ).value
    } else {
        0.42f
    }
    Box(
        modifier = Modifier
            .size(size)
            .alpha(pulseAlpha)
            .clip(CircleShape)
            .background(color)
    )
}

/**
 * Icon-only extruded neumorphic stadium/pill key for the 3-key bottom navigation row (Active Style B):
 * spring-damped mechanical switch feel, coloured icon + crisp 6.dp pinpoint dot when active, zero wash.
 */
@Composable
fun Op1NavPillKey(
    accentColor: Color,
    active: Boolean,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    cornerShape: RoundedCornerShape = RoundedCornerShape(Op1TileCorner),
    icon: @Composable (ink: Color) -> Unit
) {
    val palette = op1Palette()
    val haptics = rememberKistHaptics()
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.98f else 1f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessHigh),
        label = "nav-press"
    )
    val travelY by animateFloatAsState(
        targetValue = if (pressed) 1.5f else 0f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessHigh),
        label = "nav-travel"
    )
    val iconColor by animateColorAsState(if (active) accentColor else palette.inkMuted, tween(180), label = "nav-icon")
    val dotSize = if (active) 6.dp else 5.dp
    val dotColor by animateColorAsState(
        if (active) accentColor else accentColor.copy(alpha = 0.30f),
        tween(180),
        label = "nav-dot"
    )

    Op1Tile(
        shape = cornerShape,
        modifier = modifier
            .height(58.dp)
            .semantics { contentDescription = description }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Tab,
                onClick = {
                    haptics.navSwitch()
                    onClick()
                }
            )
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 11.dp, vertical = 10.dp)
                .height(38.dp)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationY = travelY.dp.toPx()
                }
                .neumorphicCap(palette = palette, cornerRadius = 19.dp, pressed = pressed),
            contentAlignment = Alignment.Center
        ) {
            icon(iconColor)
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 12.dp)
                    .size(dotSize)
                    .clip(CircleShape)
                    .background(dotColor)
            )
        }
    }
}

/**
 * Compact extruded neumorphic pill key with label/content, spring press travel, and optional pinpoint dot.
 */
@Composable
fun Op1PillKey(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    dotColor: Color? = null,
    dotBright: Boolean = false,
    enabled: Boolean = true,
    height: Dp = 48.dp,
    pillHeight: Dp = 32.dp,
    contentDescriptionText: String? = null,
    onHaptic: (KistHaptics) -> Unit = { it.keyPress() },
    content: @Composable RowScope.(ink: Color) -> Unit
) {
    val palette = op1Palette()
    val haptics = rememberKistHaptics()
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val activePress = pressed && enabled
    val scale by animateFloatAsState(
        targetValue = if (activePress) 0.98f else 1f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessHigh),
        label = "pill-press"
    )
    val travelY by animateFloatAsState(
        targetValue = if (activePress) 1.5f else 0f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessHigh),
        label = "pill-travel"
    )
    val ink = if (enabled) palette.ink.copy(alpha = 0.88f) else palette.inkMuted.copy(alpha = 0.50f)

    Op1Tile(
        modifier = modifier
            .height(height)
            .then(if (contentDescriptionText != null) Modifier.semantics { contentDescription = contentDescriptionText } else Modifier)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = {
                    onHaptic(haptics)
                    onClick()
                }
            )
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 7.dp)
                .height(pillHeight)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationY = travelY.dp.toPx()
                }
                .neumorphicCap(palette = palette, cornerRadius = pillHeight / 2, pressed = activePress),
            contentAlignment = Alignment.Center
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
                modifier = Modifier.padding(horizontal = 8.dp)
            ) {
                if (dotColor != null) {
                    Box(
                        modifier = Modifier
                            .size(if (dotBright) 6.dp else 5.dp)
                            .clip(CircleShape)
                            .background(if (dotBright) dotColor else dotColor.copy(alpha = 0.55f))
                    )
                }
                content(ink)
            }
        }
    }
}
