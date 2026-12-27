package app.relay.ui

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import kotlin.math.*
import kotlin.random.Random

private val glyphs = "··:÷+×=o0#".map { it.toString() }

@Composable
internal fun GlyphField(modifier: Modifier, wave: State<Float>? = null) {
    val ink = Accent.toArgb()
    val paint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.MONOSPACE
            textAlign = Paint.Align.CENTER
        }
    }
    Canvas(modifier.graphicsLayer()) {
        val pitch = (if (wave == null) 7 else 23).dp.toPx()
        val reach = hypot(center.x, center.y).coerceAtLeast(1f)
        val progress = wave?.value ?: 0f
        paint.color = ink
        paint.textSize = pitch * 1.12f
        for (row in 0..(size.height / pitch).toInt()) {
            for (col in 0..(size.width / pitch).toInt()) {
                val x = col * pitch - center.x
                val y = row * pitch - center.y
                val density = if (wave != null) {
                    (1f - abs(hypot(x, y) / reach - progress * 1.24f) * 5.6f)
                } else {
                    val u = x / center.x.coerceAtLeast(1f)
                    val v = y / center.y.coerceAtLeast(1f)
                    val edge = (1f - abs(u)).coerceAtLeast(0f)
                    val fold = sin(u * 5f + v) * edge * 0.8f
                    val distance = min(abs(v - fold - edge * 0.18f), abs(v + fold * 0.7f + edge * 0.3f))
                    (1f - distance / (edge * 0.42f + 0.07f)) * edge
                }.coerceIn(0f, 1f)
                if (density < 0.08f && (wave != null || (row + col * 3) % 17 != 0)) continue
                paint.alpha = (sqrt(density) * (225 - progress * 110) + 28).toInt()
                drawContext.canvas.nativeCanvas.drawText(
                    glyphs[(row * 13 + col * 7) % glyphs.size], x + center.x, y + center.y, paint,
                )
            }
        }
    }
}

@Composable
internal fun Reveal(motion: Boolean, blur: Boolean, content: @Composable () -> Unit) {
    val progress = remember { Animatable(if (motion) 0f else 1f) }
    LaunchedEffect(motion) {
        if (motion && progress.value < 1f) progress.animateTo(1f, tween(660, easing = LinearEasing))
        else progress.snapTo(1f)
    }
    Box(Modifier.fillMaxSize()) {
        val blurred by remember { derivedStateOf { progress.value < .36f } }
        val radius = if (blur && blurred) 5.dp else 0.dp
        Box(Modifier.fillMaxSize().blur(radius).graphicsLayer {
            alpha = (progress.value * 1.65f + 0.08f).coerceAtMost(1f)
        }) { content() }
        val revealing by remember { derivedStateOf { progress.value < 1f } }
        if (revealing) GlyphField(Modifier.fillMaxSize(), progress.asState())
    }
}

@Composable
internal fun Snow(modifier: Modifier) {
    val seconds = remember { mutableFloatStateOf(0f) }
    val flakes = remember {
        val rng = Random(231)
        List(27) { FloatArray(4) { rng.nextFloat() } }
    }
    LaunchedEffect(Unit) {
        if (coroutineContext[MotionDurationScale]?.scaleFactor == 0f) return@LaunchedEffect
        val start = withFrameNanos { it }

        while (true) {
            kotlinx.coroutines.delay(24)
            val now = withFrameNanos { it }
            seconds.floatValue = (now - start) / 1e9f
        }
    }
    Canvas(modifier.graphicsLayer()) {
        val t = seconds.floatValue
        for (f in flakes) {
            val x = f[0] * size.width + sin(t * 0.4f + f[2] * 6f) * 9.dp.toPx()
            val y = (f[1] + t * (0.015f + f[2] * 0.035f)) % 1f * size.height
            drawCircle(Paper.copy(alpha = 0.28f), (0.65f + f[3]).dp.toPx(), androidx.compose.ui.geometry.Offset(x, y))
        }
    }
}

// Keep the silhouette fixed and only change its weight and the two side waves.
@Composable
internal fun SignalMic(active: Boolean, peak: Int) {
    val level = if (active && peak > 0) ((20 * log10(peak / 32768.0) + 60) / 60).toFloat().coerceIn(0f,1f) else 0f
    val accent = Accent
    val animated by androidx.compose.animation.core.animateFloatAsState(level,
        tween(if (LocalMotion.current) 100 else 0), label = "voice")
    val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.MONOSPACE
        textAlign = Paint.Align.CENTER
    } }
    val shape = remember { listOf("    .:::.    ", "   :+++++:   ", "   +##=##+   ", "   +##=##+   ",
        " : +##=##+ : ", " + +#####+ + ", " +  :###:  + ", "  +.     .+  ", "   :+++++:   ", "      #      ", "   .++#++.   ") }
    val steps = remember { listOf(".",":","+","#") }
    val description = androidx.compose.ui.res.stringResource(app.relay.R.string.level)
    val screen = androidx.compose.ui.platform.LocalConfiguration.current
    val space = if (androidx.compose.ui.platform.LocalDensity.current.fontScale <= 1.2f)
        ((screen.screenHeightDp - 730) * .4f).coerceIn(0f, 54f) else 0f
    Canvas(Modifier.fillMaxWidth().height((96 + space).dp).semantics {
        contentDescription = description
        progressBarRangeInfo = androidx.compose.ui.semantics.ProgressBarRangeInfo(level,0f..1f)
    }) {
        val pitch = minOf(size.height / 12, size.width / 37)
        val canvas = drawContext.canvas.nativeCanvas
        paint.textSize = pitch * 1.28f
        paint.color = if (active) accent.toArgb() else Paper.copy(alpha=.45f).toArgb()
        for ((i, row) in shape.withIndex()) canvas.drawText(row,center.x,center.y + pitch*(i-4.6f),paint)
        if (!active) return@Canvas
        val power = animated
        for (i in 0..10) {
            val h = (power * (4.6f - i * .30f) * (.8f + .2f * sin(i*4f + power*6f))).coerceAtLeast(0f)
            for (j in -h.toInt()..h.toInt()) {
                val weight = (h-abs(j)).coerceIn(0f,3f)
                paint.alpha = (80 + weight*57).toInt()
                val x = pitch*(7+i)
                val y = center.y + (j+.35f)*pitch
                canvas.drawText(steps[weight.roundToInt()], center.x+x,y,paint)
                canvas.drawText(steps[weight.roundToInt()], center.x-x,y,paint)
            }
        }
    }
}
