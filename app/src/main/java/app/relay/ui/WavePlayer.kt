package app.relay.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.relay.practice.Practice
import kotlin.math.*

internal val LocalMotion = staticCompositionLocalOf { true }

@Composable
internal fun WavePlayer(player: Practice) {
    val animate = LocalMotion.current
    val playing = !player.paused
    val shape by animateFloatAsState(if (playing) 16f else 30f, tween(if (animate) 220 else 0), label = "shape")
    val wave = animateFloatAsState(if (playing && animate) 1f else 0f, tween(240), label = "height")
    val progress = animateFloatAsState(player.playbackMs.toFloat() / player.playbackDuration.coerceAtLeast(1),
        tween(if (animate && playing) 85 else 0, easing = LinearEasing), label = "position")
    val accent = Accent
    val source = remember { List(3) { MutableInteractionSource() } }
    Glass(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            GlyphField(Modifier.fillMaxWidth().height(132.dp))
            Canvas(Modifier.fillMaxWidth().height(24.dp)) {
                val x = size.width * progress.value.coerceIn(0f,1f)
                if (x == 0f) { drawLine(Line,Offset(0f,center.y),Offset(size.width,center.y),3.dp.toPx()); return@Canvas }
                val width = 3.dp.toPx()
                drawLine(Line, Offset(x,center.y), Offset(size.width,center.y),width, StrokeCap.Round)
                val path = Path()
                val step = 2.dp.toPx()
                var u = 0f
                while (u < x) {
                    val y = center.y + sin((u - x) / 4.dp.toPx()) * 4.dp.toPx() * wave.value
                    if (u == 0f) path.moveTo(u,y) else path.lineTo(u,y)
                    u += step
                }
                path.lineTo(x,center.y)
                if (x > 0) drawPath(path, accent, style = Stroke(width, cap = StrokeCap.Round))
                drawLine(accent,Offset(x,0f),Offset(x,size.height),width,StrokeCap.Round)
            }
            Row {
                fun clock(ms: Int) = "%d:%02d".format(ms / 60000, ms / 1000 % 60)
                Detail(clock(player.playbackMs))
                Spacer(Modifier.weight(1f))
                Detail(clock(player.playbackDuration))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                repeat(3) { i ->
                    val pressed by source[i].collectIsPressedAsState()
                    val extra by animateFloatAsState(if (pressed && animate) .42f else 0f,
                        spring(dampingRatio = .72f, stiffness = 520f), label = "press")
                    val center = i == 1
                    val title = when (i) {
                        0 -> "Назад на 10 секунд"
                        1 -> if (playing) "Пауза" else "Продолжить"
                        else -> "Вперёд на 10 секунд"
                    }
                    Button(onClick = {
                        if (center) player.pause(playing) else player.jump((i - 1) * 10000)
                    }, modifier = Modifier.weight((if (center) 1.65f else 1f) + extra).height(60.dp)
                        .semantics { contentDescription = title },
                        interactionSource = source[i], shape = RoundedCornerShape(if (center) shape.dp else 30.dp),
                        contentPadding = PaddingValues(0.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = if (center) Accent else Plate,
                            contentColor = if (center) Ink else Paper)) {
                        if (!center) Text(if (i == 0) "−10 с" else "+10 с")
                        else if (!playing) Icon(Icons.Default.PlayArrow,null,Modifier.size(34.dp))
                        else Canvas(Modifier.size(24.dp)) {
                            for (side in listOf(.3f,.7f))
                                drawLine(Ink,Offset(size.width * side,3.dp.toPx()),Offset(size.width * side,size.height-3.dp.toPx()),5.dp.toPx(),StrokeCap.Round)
                        }
                    }
                }
            }
        }
    }
}
