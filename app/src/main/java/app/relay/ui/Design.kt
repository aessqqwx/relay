package app.relay.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.relay.R
import kotlin.math.*

val Ink = Color(0xff101314)
val Paper = Color(0xfff2f4ef)
val Accent = Color(0xffb8f46e)
val Faint = Color(0xffa4aba8)
val Plate = Color(0xff1d2122)
val Line = Color(0xff343939)
val Coral = Color(0xffff9e88)

val RelayColors = darkColorScheme(
    primary = Accent, onPrimary = Ink, background = Ink, onBackground = Paper,
    surface = Ink, onSurface = Paper, surfaceVariant = Plate, onSurfaceVariant = Faint,
    secondaryContainer = Line, onSecondaryContainer = Paper, error = Coral,
    primaryContainer = Accent, onPrimaryContainer = Ink, outline = Faint, outlineVariant = Line,
)

@Composable
fun Body(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Spacer(Modifier.height(2.dp))
        content()
        Spacer(Modifier.height(10.dp))
    }
}

@Composable
fun Title(label: String) {
    Text(label, fontSize = 32.sp, lineHeight = 37.sp, letterSpacing = (-1).sp, fontWeight = FontWeight.SemiBold)
}

@Composable
fun Detail(text: String, color: Color = Faint) {
    Text(text, color = color, fontSize = 15.sp, lineHeight = 21.sp)
}

@Composable
fun Primary(label: String, enabled: Boolean = true, stop: Boolean = false, click: () -> Unit) {
    Button(onClick = click, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp),
        shape = RoundedCornerShape(18.dp), colors = ButtonDefaults.buttonColors(
            containerColor = if (stop) Coral else Accent, contentColor = Ink)) {
        if (stop) Spacer(Modifier.padding(end = 10.dp).size(12.dp).background(Ink, RoundedCornerShape(3.dp)))
        Text(label, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun Secondary(label: String, enabled: Boolean = true, click: () -> Unit) {
    TextButton(onClick = click, enabled = enabled,
        modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
        shape = RoundedCornerShape(15.dp),
        colors = ButtonDefaults.textButtonColors(containerColor = Plate, contentColor = Paper)) {
        Text(label, fontSize = 16.sp)
    }
}

@Composable
fun BackButton(click: () -> Unit) {
    IconButton(onClick = click) {
        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
    }
}

@Composable
fun Setting(label: String, hint: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 14.dp)) {
            Text(label, fontSize = 18.sp, fontWeight = FontWeight.Medium)
            Detail(hint)
        }
        Switch(checked = checked, onCheckedChange = change, modifier = Modifier.semantics { contentDescription = label })
    }
}

@Composable
fun Entry(title: String, subtitle: String, selected: Boolean = false, click: () -> Unit) {
    Surface(onClick = click, color = Plate, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 18.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = 18.sp, fontWeight = FontWeight.Medium)
                Detail(subtitle, if (selected) Accent else Faint)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = Faint)
        }
    }
}

// A diagram of the physical path on the welcome screen.
@Composable
fun VoicePath(modifier: Modifier) {
    Canvas(modifier) {
        val scale = min(size.width / 330f, size.height / 220f)
        translate(center.x - 165f * scale, center.y - 110f * scale) {
            scale(scale, pivot = Offset.Zero) {
                for (i in 0..30) for (j in 0..18) {
                    drawCircle(Line, 0.9f, Offset(i * 11f, 11f + 11f * j))
                }
                rotate(-9f, Offset(63f,110f)) {
                    drawRoundRect(Ink, Offset(24f,33f), Size(78f,154f), CornerRadius(14f))
                    drawRoundRect(Paper, Offset(24f,33f), Size(78f,154f), CornerRadius(14f), style = Stroke(2.6f))
                    drawRoundRect(Line, Offset(53f,41f), Size(20f,4f), CornerRadius(3f))
                    drawCircle(Accent, 16f, Offset(63f,112f))
                    drawRoundRect(Ink, Offset(60f,103f), Size(6f,12f), CornerRadius(3f))
                    drawArc(Ink, 0f, 180f, false, Offset(56f,105f), Size(14f,14f), style = Stroke(1.7f))
                    drawLine(Ink, Offset(63f,119f), Offset(63f,123f), 1.7f)
                }
                val heights = listOf(4,8,13,7,18,31,16,11,26,38,19,8,14,9,4)
                heights.forEachIndexed { index, h ->
                    val x = 119f + 7f * index
                    drawLine(Accent, Offset(x,110f-h), Offset(x,110f+h), 3.8f, StrokeCap.Round)
                }
                rotate(18f, Offset(268f,100f)) {
                    drawRoundRect(Paper, Offset(273f,84f), Size(23f,93f), CornerRadius(14f))
                    drawRoundRect(Paper, Offset(227f,55f), Size(77f,64f), CornerRadius(30f))
                    drawOval(Ink, Offset(231f,73f), Size(21f,33f))
                    drawRoundRect(Ink, Offset(273f,68f), Size(20f,6f), CornerRadius(4f))
                    drawCircle(Line, 3f, Offset(284f,165f))
                }
            }
        }
    }
}

@Composable
fun LevelMeter(peak: Int, active: Boolean) {
    val level = if (active && peak > 0) ((20 * log10(peak / 32768.0) + 60) / 60).toFloat().coerceIn(0f, 1f) else 0f
    val current by animateFloatAsState(level, tween(90), label = "meter")
    val accessibility = stringResource(R.string.level)
    val history = remember(active) { mutableStateListOf<Float>() }
    LaunchedEffect(peak, active) {
        if (active) {
            history.add(level)
            if (history.size > 49) history.removeAt(0)
        }
    }
    Canvas(Modifier.fillMaxWidth().height(100.dp).semantics {
        contentDescription = accessibility
        progressBarRangeInfo = ProgressBarRangeInfo(level, 0f..1f)
    }) {
        val gap = size.width / 49
        repeat(49) { i ->
            val x = gap * (i + 0.5f)
            val h = if (i == 48) current else history.getOrNull(history.size - 49 + i) ?: 0f
            val radius = 1.dp.toPx() + h * size.height * 0.46f
            drawLine(if (h > 0.9f) Coral else if (h > 0f) Accent else Line,
                Offset(x, center.y - radius), Offset(x, center.y + radius), gap * 0.53f, StrokeCap.Round)
        }
    }
}
