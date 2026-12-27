package app.relay.ui
import androidx.compose.animation.core.tween

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.relay.R

@OptIn(ExperimentalTextApi::class)
private val montserrat = FontFamily(listOf(400, 500, 600, 700, 800, 900).map {
    Font(R.font.montserrat_variable, FontWeight(it),
        variationSettings = FontVariation.Settings(FontVariation.weight(it)))
})

internal val relayType = Typography().let {
    it.copy(
        bodyLarge = it.bodyLarge.copy(lineBreak = LineBreak.Paragraph, fontFamily = montserrat, letterSpacing = 0.sp),
        bodyMedium = it.bodyMedium.copy(lineBreak = LineBreak.Paragraph, fontFamily = montserrat),
        labelLarge = it.labelLarge.copy(fontFamily = montserrat, fontWeight = FontWeight.Bold),
        titleLarge = it.titleLarge.copy(fontFamily = montserrat, fontWeight = FontWeight.ExtraBold),
    )
}

internal val CardShape = RoundedCornerShape(24.dp)
internal val InsetShape = RoundedCornerShape(12.dp)

val Ink = Color(0xff0D0D0F)
val Paper = Color(0xfff0efe7)
val Accent: Color
    @Composable get() = MaterialTheme.colorScheme.primary
val Faint = Color(0xffb6b7b6)
val Plate = Color(0xff202024)
val Line = Color(0xff333337)
val Coral = Color(0xffff9e88)

fun relayColors(accent: Color) = darkColorScheme(
    primary = accent, onPrimary = Ink, background = Ink, onBackground = Paper,
    surface = Ink, onSurface = Paper, surfaceVariant = Plate, onSurfaceVariant = Faint,
    secondaryContainer = Line, onSecondaryContainer = Paper, error = Coral,
    primaryContainer = accent, onPrimaryContainer = Ink, outline = Faint, outlineVariant = Line,
)

@Composable
fun Body(content: @Composable ColumnScope.() -> Unit) {
    val scroll = rememberScrollState()
    Column(Modifier.fillMaxSize().drawWithContent {
        drawContent()
        if (scroll.canScrollForward) {
            val h = 22.dp.toPx()
            drawRect(Brush.verticalGradient(listOf(Color.Transparent, Ink.copy(.94f)), size.height-h, size.height),
                Offset(0f,size.height-h), Size(size.width,h))
        }
    }.verticalScroll(scroll).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Spacer(Modifier.height(2.dp))
        content()
        Spacer(Modifier.height(20.dp))
    }
}

@Composable
fun Title(label: String) {
    val size = when {
        LocalDensity.current.fontScale > 1.15f -> 22
        label.length > 17 -> 23
        else -> 28
    }
    Text(label, Modifier.semantics { heading() }, style = LocalTextStyle.current.copy(lineBreak = LineBreak.Heading), fontSize = size.sp,
        lineHeight = (size + 4).sp, letterSpacing = (-1).sp, fontWeight = FontWeight.Black)
}

@Composable
fun Detail(text: String, color: Color = Faint) {
    Text(text, color = color, fontSize = 15.sp, lineHeight = 21.sp)
}

@Composable
fun Primary(label: String, enabled: Boolean = true, stop: Boolean = false, click: () -> Unit) {
    val color by androidx.compose.animation.animateColorAsState(if(stop) Coral else Accent,tween(if(LocalMotion.current) MOVE else 0),label="action")
    Button(onClick = click, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp),
        shape = CircleShape, colors = ButtonDefaults.buttonColors(
            disabledContentColor = Color(0xffbebbb6), disabledContainerColor = Plate,
            containerColor = color, contentColor = Ink)) {
        androidx.compose.animation.AnimatedVisibility(stop,enter=androidx.compose.animation.fadeIn(tween(if(LocalMotion.current) MOVE else 0)),exit=androidx.compose.animation.fadeOut(tween(if(LocalMotion.current) 120 else 0))) { Spacer(Modifier.padding(end = 10.dp).size(12.dp).background(Ink, RoundedCornerShape(3.dp))) }
        Text(label, fontSize = 16.sp, fontWeight = FontWeight.Bold, textAlign=TextAlign.Center)
    }
}

@Composable
fun Secondary(label: String, enabled: Boolean = true, click: () -> Unit) {
    TextButton(onClick = click, enabled = enabled,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        shape = CircleShape,
        colors = ButtonDefaults.textButtonColors(containerColor = Plate, contentColor = Paper)) {
        Text(label, fontSize = 14.sp, textAlign=TextAlign.Center)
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
    Row(Modifier.fillMaxWidth().heightIn(min=48.dp).toggleable(checked, role=Role.Switch, onValueChange=change),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 14.dp)) {
            Text(label, fontSize = 18.sp, fontWeight = FontWeight.Medium)
            Detail(hint)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
fun Entry(title: String, subtitle: String, selected: Boolean = false,
          leading: (@Composable () -> Unit)? = null, click: () -> Unit) {
    Surface(onClick = click, color = Plate, shape = CardShape, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            if (leading != null) {
                leading()
                Spacer(Modifier.width(14.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                Detail(subtitle, if (selected) Accent else Faint)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = Faint)
        }
    }
}

internal val LocalGlassEnabled = staticCompositionLocalOf { true }

@Composable
internal fun Glass(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val enabled = LocalGlassEnabled.current
    val accent = Accent
    val shape = CardShape
    Box(modifier.clip(shape).background(if (enabled) Ink.copy(alpha = .8f) else Plate)
        .border(1.dp, Line, shape)) {
        if (enabled) Canvas(Modifier.matchParentSize()) {
            val halo = Offset(size.width * .22f, size.height * .12f)
            drawCircle(Brush.radialGradient(listOf(accent.copy(alpha = .28f), Color.Transparent),
                center = halo, radius = size.width * .7f), size.width * .7f, halo)
            val corner = Offset(size.width, size.height)
            drawCircle(Brush.radialGradient(listOf(accent.copy(alpha = .17f), Color.Transparent),
                center = corner, radius = size.width * .62f), size.width * .62f, corner)
        }
        Box(Modifier.padding(12.dp)) { content() }
    }
}

@Composable
internal fun PhoenixGlow() {
    val accent = Accent
    Canvas(Modifier.fillMaxSize()) {
        val top = Offset(size.width * .94f, -size.height * .09f)
        val bottom = Offset(size.width * .1f, size.height * 1.08f)
        drawRect(Brush.radialGradient(listOf(accent.copy(.26f), Color(0x28DE3319), Color.Transparent), top, size.width * 1.13f))
        drawRect(Brush.radialGradient(listOf(Color(0x66F73712), Color.Transparent), bottom, size.width * .9f))
    }
}

@Composable
internal fun Options(values: List<String>, index: Int, select: (Int) -> Unit) {
    @Composable fun Choice(i: Int, modifier: Modifier) {
        val active = index == i
        Box(modifier.heightIn(min=48.dp).clip(CircleShape)
            .selectable(active, role=Role.RadioButton) { select(i) }
            .padding(vertical=4.dp).fillMaxWidth().background(if (active) Accent else Plate, CircleShape)
            .padding(horizontal=3.dp, vertical=9.dp), contentAlignment=Alignment.Center) {
            Text(values[i], color=if (active) Ink else Paper, fontSize=12.sp, lineHeight=20.sp,
                fontWeight=FontWeight.Bold, textAlign=TextAlign.Center)
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().selectableGroup()) {
        val measure = androidx.compose.ui.text.rememberTextMeasurer()
        val style = LocalTextStyle.current.copy(fontWeight=FontWeight.Bold, fontSize=12.sp)
        val width = with(LocalDensity.current) { (maxWidth / values.size - 11.dp).roundToPx() }
        val stack = values.any { measure.measure(it, style, maxLines=1, softWrap=false).size.width > width }
        if (stack) Column { values.indices.forEach { Choice(it, Modifier.fillMaxWidth()) } }
        else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            values.indices.forEach { Choice(it, Modifier.weight(1f)) }
        }
    }
}
