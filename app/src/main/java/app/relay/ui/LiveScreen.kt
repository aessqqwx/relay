package app.relay.ui

import android.os.SystemClock
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.relay.R
import app.relay.bluetooth.Devices
import app.relay.bluetooth.Output
import app.relay.practice.Practice
import app.relay.session.*
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

@Composable
internal fun LiveScreen(
    session: SessionState, test: Boolean, toggle: (Boolean) -> Unit, step: PermissionStep?,
    devices: Devices, selected: Output?, technical: Boolean, navigate: (Page) -> Unit,
    bluetooth: () -> Unit, mode: Int, setMode: (Int) -> Unit, practice: Practice,
    volume: Int, minVolume: Int, maxVolume: Int, setVolume: (Int) -> Unit,
) = Body {
    val motion = LocalMotion.current
    val phase = session.phase
    val active = session.active
    val running = phase == Phase.Running
    val headset = session.route ?: selected
    val prompt = connectionPrompt(devices, selected, step)
    val status = when (phase) {
        Phase.Running -> label(if (session.muted) R.string.muted_live else if (test) R.string.check_title else R.string.running)
        Phase.Starting -> label(R.string.starting)
        Phase.Stopping -> label(R.string.stopping)
        Phase.Reconnecting -> label(R.string.reconnecting)
        else -> prompt.title
    }
    Glass(Modifier.fillMaxWidth()) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(4.dp)) {
            val density = LocalDensity.current
            // Reserve enough room for both "Передача идёт" and "Микрофон на паузе".
            // The stop button should stay within reach throughout the transition.
            val compact = maxWidth.value / density.fontScale < 280f
            val stacked = maxWidth.value / density.fontScale < 165f
            val detailHeight = with(density) { (if (stacked) 72.sp else 42.sp).toDp() }.coerceAtLeast(48.dp)
            Column(Modifier.fillMaxWidth().animateContentSize(tween(if (motion) MOVE else 0))) {
                AnimatedContent(status, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    transitionSpec = { horizontal(1, motion) }, label = "status") {
                    Text(it, minLines = if (compact) 2 else 1, fontSize=23.sp, lineHeight=27.sp,
                        letterSpacing=(-.65).sp, fontWeight=FontWeight.ExtraBold)
                }
                SignalMic(running && !session.muted, session.meter?.peak ?: 0)
                if (technical && headset != null) {
                    val dsp = session.meter?.p95Micros ?: 0L
                    Text(profile(headset) + " · 48 кГц PCM · выход " + headset.id +
                        if (dsp > 0) " · DSP p95 $dsp мкс" else "", color=Faint, fontSize=12.sp)
                }
                Box(Modifier.fillMaxWidth().heightIn(min = detailHeight), contentAlignment=Alignment.CenterStart) {
                    Crossfade(phase, animationSpec=tween(if (motion) MOVE else 0), label="live-controls") { state ->
                        when (state) {
                            Phase.Running -> {
                                val action = if (session.muted) "Продолжить" else "Пауза"
                                if (stacked) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Duration(session.startedAt)
                                    Secondary(action, running) { RelayService.mute(!session.muted) }
                                } else Row(verticalAlignment = Alignment.CenterVertically) {
                                    Duration(session.startedAt)
                                    Spacer(Modifier.width(14.dp))
                                    Secondary(action, running) { RelayService.mute(!session.muted) }
                                }
                            }
                            Phase.Reconnecting -> Detail(label(R.string.wait_info))
                            Phase.Starting -> Detail("Проверяем микрофон и наушники.")
                            Phase.Stopping -> Detail("Выключаем микрофон.")
                            else -> Detail(prompt.hint, Paper)
                        }
                    }
                }
            }
        }
    }
    if (session.error != 0 && !active) Detail(label(session.error), Coral)
    if (headset != null) {
        if (active) {
            Box(Modifier.fillMaxWidth().heightIn(min=52.dp), contentAlignment = Alignment.CenterStart) {
                Text("Телефон → " + headset.name, maxLines=1, overflow=TextOverflow.Ellipsis, color=Accent)
            }
        } else {
            Surface(onClick = { navigate(Page.Devices) }, color=Plate, shape=RoundedCornerShape(18.dp)) {
                Row(Modifier.fillMaxWidth().heightIn(min=52.dp).padding(horizontal=16.dp),
                    verticalAlignment=Alignment.CenterVertically) {
                    Text(headset.name, Modifier.weight(1f), maxLines=1, overflow=TextOverflow.Ellipsis)
                    Text("Сменить", color=Accent, fontSize=14.sp)
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint=Accent)
                }
            }
        }
    }
    val action = when {
        active && test -> label(R.string.check_end)
        active -> label(R.string.stop)
        else -> prompt.button
    }
    Primary(action, phase != Phase.Stopping && (active || !practice.busy), active) {
        if (active) toggle(false)
        else when (prompt.action) {
            NextAction.Permissions -> navigate(Page.Access)
            NextAction.Select -> navigate(Page.Devices)
            NextAction.Bluetooth -> bluetooth()
            NextAction.Start -> toggle(false)
        }
    }
    if (phase == Phase.Reconnecting) Secondary(label(R.string.bt_settings), click=bluetooth)
    if (test && active) {
        Detail(label(R.string.check_info))
        session.meter?.let {
            Detail(label(R.string.stats, it.routeMillis, it.dropped, it.underruns))
            if (it.p95Micros > 0) Detail(label(R.string.dsp95, it.p95Micros))
        }
    }
    if (practice.preparing) WorkProgress(practice)
    else if (practice.busy && !active) Detail("Для передачи голоса останови воспроизведение.")
    HorizontalDivider(color=Line)
    val profiles = listOf(0, 1, 3)
    Options(listOf("Обычный", "Шумно", "Шёпот"), profiles.indexOf(mode)) { setMode(profiles[it]) }
    Detail(when (mode) {
        1 -> "Приглушает фоновый шум."
        3 -> "Усиливает тихую речь."
        else -> "Для разговора в тихом месте."
    })
    if (maxVolume > minVolume) Volume(volume, minVolume, maxVolume,
        selected != null && phase != Phase.Reconnecting, setVolume)
}

@Composable
private fun Duration(since: Long) {
    var seconds by remember(since) { mutableLongStateOf(0) }
    LaunchedEffect(since) {
        if (since <= 0) return@LaunchedEffect
        while (true) {
            seconds = (SystemClock.elapsedRealtime() - since) / 1000
            delay(1000)
        }
    }
    Text("%02d:%02d".format(seconds / 60, seconds % 60), fontSize = 19.sp, fontFamily = FontFamily.Monospace)
}

internal fun profile(route: Output) = if (route.a2dp) "A2DP" else "LE Audio"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Volume(volume: Int, min: Int, max: Int, enabled: Boolean, change: (Int) -> Unit) {
    val title = label(R.string.volume)
    val color = if (enabled) Accent else Faint
    val current = volume.coerceIn(min, max)
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = if (enabled) Paper else Faint, modifier = Modifier.weight(1f))
            Detail(label(R.string.percent, (current - min) * 100 / (max - min)), color)
        }
        Slider(current.toFloat(), { change(it.roundToInt()) },
            modifier = Modifier.semantics { contentDescription = title },
            valueRange = min.toFloat()..max.toFloat(), enabled = enabled,
            track = { state ->
                Canvas(Modifier.fillMaxWidth().height(8.dp)) {
                    val y = center.y
                    val position = size.width * ((state.value - min) / (max - min)).coerceIn(0f,1f)
                    drawLine(Line, Offset(0f,y),Offset(size.width,y),size.height,StrokeCap.Round)
                    if (position > 0f) drawLine(color, Offset(0f,y), Offset(position,y),size.height,StrokeCap.Round)
                }
            },
            thumb = { Box(Modifier.size(20.dp).background(color, RoundedCornerShape(50))) })
    }
}
