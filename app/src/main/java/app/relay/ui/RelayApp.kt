package app.relay.ui

import android.Manifest
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.relay.BuildConfig
import app.relay.R
import app.relay.bluetooth.*
import app.relay.practice.Practice
import app.relay.session.*
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

enum class Page { Welcome, Access, Devices, Home, Practice, Back }
enum class PermissionStep(val permission: String?, val title: Int, val hint: Int) {
    Bluetooth(Manifest.permission.BLUETOOTH_CONNECT, R.string.nearby, R.string.nearby_info),
    Microphone(Manifest.permission.RECORD_AUDIO, R.string.mic, R.string.mic_info),
    Notification(if (android.os.Build.VERSION.SDK_INT >= 33) Manifest.permission.POST_NOTIFICATIONS else null, R.string.notif, R.string.notif_info),
    Settings(null, R.string.notif, R.string.notifications_error),
}

@Composable
fun RelayApp(
    page: Page, navigate: (Page) -> Unit, step: PermissionStep?, denied: Boolean, practiceAccess: Boolean,
    request: () -> Unit, settings: () -> Unit, devices: Devices, selectedAddress: String?,
    selected: Output?, pick: (String?, Output?) -> Unit, bluetooth: () -> Unit,
    session: SessionState, test: Boolean, toggle: (Boolean) -> Unit,
    classroom: Boolean, setClass: (Boolean) -> Unit,
    volume: Int, minVolume: Int, maxVolume: Int, setVolume: (Int) -> Unit,
    chat: () -> Unit, practice: Practice, auto: (Boolean) -> Unit, file: (Boolean) -> Unit,
) {
    val back = {
        if (page == Page.Practice) navigate(Page.Home) else navigate(Page.Back)
    }
    BackHandler(enabled = page != Page.Home && page != Page.Welcome, onBack = back)
    MaterialTheme(colorScheme = RelayColors) {
        Surface(color = Ink, contentColor = Paper, modifier = Modifier.fillMaxSize()) {
            Box(Modifier.safeDrawingPadding().imePadding(), contentAlignment = Alignment.TopCenter) {
                Column(Modifier.widthIn(max = 540.dp).fillMaxSize()) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp).heightIn(min = 62.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        if (page == Page.Access || page == Page.Devices) BackButton(back)
                        else Icon(painterResource(R.drawable.signal), null, Modifier.padding(6.dp).size(27.dp), tint = Accent)
                        Text("Relay", fontWeight = FontWeight.Bold, letterSpacing = (-0.8).sp, fontSize = 23.sp)
                        Spacer(Modifier.weight(1f))
                        if (BuildConfig.PRACTICE && page in listOf(Page.Home, Page.Practice)) {
                            val inPractice = page == Page.Practice
                            TextButton(onClick = { navigate(if (inPractice) Page.Home else Page.Practice) },
                                enabled = !session.active) {
                                Text(label(if (inPractice) R.string.live else R.string.practice), fontSize = 16.sp)
                            }
                        }
                    }
                    AnimatedContent(page, transitionSpec = {
                        (fadeIn(tween(190)) + slideInHorizontally(tween(210)) { it / 22 })
                            .togetherWith(fadeOut(tween(120)))
                    }, label = "page") { visible ->
                        when (visible) {
                            Page.Welcome -> Body {
                                Spacer(Modifier.weight(0.35f))
                                VoicePath(Modifier.fillMaxWidth().aspectRatio(1.25f))
                                Title(label(R.string.setupTitle))
                                Detail(label(R.string.setupIntro))
                                Spacer(Modifier.weight(1f))
                                Primary(label(R.string.setupStart)) { navigate(Page.Access) }
                                if (BuildConfig.PRACTICE) Secondary(label(R.string.practice)) { navigate(Page.Practice) }
                            }
                            Page.Access -> step?.let {
                                PermissionPage(it, denied, practiceAccess, request, settings, back)
                            }
                            Page.Devices -> DeviceList(devices, selected, selectedAddress, pick, bluetooth)
                            Page.Practice -> PracticeScreen(practice, selected, { navigate(Page.Devices) }, auto, file)
                            Page.Home -> Body {
                                val active = session.active
                                val phase = session.phase
                                val headset = session.route ?: selected
                                val ready = selected != null && step == null
                                val title = when (phase) {
                                    Phase.Running -> if (test) R.string.check_title else R.string.running
                                    Phase.Starting -> R.string.starting
                                    Phase.Stopping -> R.string.stopping
                                    Phase.Reconnecting -> R.string.reconnecting
                                    else -> if (ready) R.string.connected else R.string.standby
                                }
                                Title(label(title))
                                if (phase == Phase.Running) {
                                    Detail(label(R.string.live_info, headset?.name.orEmpty()), Accent)
                                    Duration(session.startedAt)
                                } else if (phase == Phase.Reconnecting) {
                                    Detail(label(R.string.wait_info, headset?.name.orEmpty()))
                                } else if (!active && step != null) {
                                    Detail(label(R.string.denied_live))
                                }
                                if (session.error != 0) Detail(label(session.error), Coral)
                                if (!active) {
                                    Entry(headset?.name ?: label(R.string.choose),
                                        headset?.let { label(R.string.audio_route, profile(it), it.id) }
                                            ?: label(R.string.check_connection), headset != null) { navigate(Page.Devices) }
                                }
                                if (test && active) Detail(label(R.string.check_info))
                                if (active || ready) LevelMeter(session.meter?.peak ?: 0, phase == Phase.Running)
                                val action = when {
                                    active && test -> R.string.check_end
                                    active -> R.string.stop
                                    step != null -> R.string.setup
                                    !ready -> R.string.choose
                                    else -> R.string.start
                                }
                                Primary(label(action), phase != Phase.Stopping && (active || !practice.busy), active) { toggle(false) }
                                if (!active && ready) Secondary(label(R.string.check), !practice.busy) { toggle(true) }
                                if (phase == Phase.Reconnecting) Secondary(label(R.string.bt_settings), click = bluetooth)
                                if (test && active) session.meter?.let {
                                    Detail(label(R.string.stats, it.routeMillis, it.dropped, it.underruns))
                                    if (it.p95Micros > 0) Detail(label(R.string.dsp95, it.p95Micros))
                                }
                                HorizontalDivider(color = Line)
                                Setting(label(R.string.classroom), label(R.string.class_hint), classroom, setClass)
                                if (classroom) Detail(label(R.string.speech_tip))
                                if (maxVolume > minVolume) {
                                    val titleVolume = label(R.string.volume)
                                    Row {
                                        Text(titleVolume, fontSize = 18.sp, modifier = Modifier.weight(1f))
                                        Detail(label(R.string.percent, (volume - minVolume) * 100 / (maxVolume - minVolume)))
                                    }
                                    Slider(volume.toFloat(), { setVolume(it.roundToInt()) },
                                        modifier = Modifier.semantics { contentDescription = titleVolume },
                                        valueRange = minVolume.toFloat()..maxVolume.toFloat(),
                                        enabled = selected != null && phase != Phase.Reconnecting)
                                }
                                Secondary(label(R.string.chat), click = chat)
                            }
                            Page.Back -> Unit
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Duration(since: Long) {
    var seconds by remember { mutableLongStateOf(0) }
    LaunchedEffect(since) {
        while (true) {
            seconds = (SystemClock.elapsedRealtime() - since) / 1000
            delay(1000)
        }
    }
    Text("%02d:%02d".format(seconds / 60, seconds % 60), fontSize = 22.sp, fontFamily = FontFamily.Monospace)
}

@Composable
private fun PermissionPage(step: PermissionStep, denied: Boolean, practice: Boolean, request: () -> Unit,
                           settings: () -> Unit, later: () -> Unit) {
    Body {
        val index = step.ordinal.coerceAtMost(2)
        if (!practice) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            repeat(3) { n ->
                Spacer(Modifier.weight(1f).height(4.dp).background(if (n <= index) Accent else Line, RoundedCornerShape(2.dp)))
            }
        }
        AnimatedContent(step, label = "step") { permission ->
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Spacer(Modifier.height(20.dp))
                Title(label(permission.title))
                Detail(label(permission.hint))
            }
        }
        if (practice) {
            Detail(label(R.string.practice_access))
        } else {
            listOf(PermissionStep.Bluetooth, PermissionStep.Microphone, PermissionStep.Notification)
                .forEachIndexed { n, item ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = 44.dp)) {
                        Text(label(item.title), modifier = Modifier.weight(1f),
                            color = if (n > index) Faint else Paper, fontSize = 17.sp)
                        if (n < index) Icon(Icons.Default.Check, null, tint = Accent)
                    }
                    HorizontalDivider(color = Line)
                }
        }
        if (denied) Detail(label(R.string.blocked), Coral)
        if (step == PermissionStep.Settings || denied) Primary(label(R.string.settings), click = settings)
        else Primary(label(R.string.grant), click = request)
        Secondary(label(R.string.later), click = later)
    }
}

private fun profile(route: Output) = if (route.a2dp) "A2DP" else "LE Audio"

@Composable
private fun DeviceList(devices: Devices, selected: Output?, address: String?,
                       choose: (String?, Output?) -> Unit, settings: () -> Unit) {
    Body {
        Title(label(R.string.device))
        if (devices.outputs.isEmpty()) {
            Detail(label(when {
                !devices.enabled -> R.string.bt_disabled
                devices.callOnly -> R.string.call_only
                devices.paired.isEmpty() -> R.string.no_devices
                else -> R.string.no_media
            }))
        } else {
            Detail(label(R.string.media))
            devices.outputs.forEach { route ->
                val selectedNow = selected?.samePort(route) == true
                val routeInfo = label(R.string.audio_route, profile(route), route.id)
                Entry(route.name, if (selectedNow) label(R.string.device_selected) + " · " + routeInfo else routeInfo,
                    selectedNow) {
                    if (route.address != null && devices.match(route.address) == route) choose(route.address, null)
                    else choose(null, route)
                }
            }
        }
        Secondary(label(R.string.bt_settings), click = settings)
        if (devices.paired.isNotEmpty()) Detail(label(R.string.paired))
        devices.paired.forEach { device ->
            val route = devices.match(device.address)
            val chosen = device.address == address
            val note = if (route == null) label(R.string.paired_only) else profile(route)
            Entry(device.name, note + " · " + device.address.takeLast(5) +
                if (chosen) " · " + label(R.string.device_selected) else "", chosen) { choose(device.address, null) }
        }
    }
}
