package app.relay.ui

import android.Manifest
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.ui.unit.IntOffset
import androidx.compose.material.icons.filled.Build
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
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

enum class Page { Welcome, Access, Devices, Home, Practice, Library, Utilities, Settings, Transmission, Profiles, Behavior,
    Voice, Protection, Appearance, Performance, Storage, Data, Permissions, Privacy, Advanced, Latency, Back }
internal val tabs = if (BuildConfig.PRACTICE) listOf(Page.Home,Page.Practice,Page.Library,Page.Utilities) else listOf(Page.Home,Page.Utilities)
internal const val MOVE = 260
internal fun AnimatedContentTransitionScope<*>.horizontal(direction:Int, motion:Boolean): ContentTransform {
    if (!motion) return EnterTransition.None togetherWith ExitTransition.None
    return (slideInHorizontally(tween(MOVE)) { direction*it/10 } + fadeIn(tween(160,85)))
        .togetherWith(slideOutHorizontally(tween(170)) { -direction*it/10 } + fadeOut(tween(95)))
        .using(SizeTransform(clip=true) { _,_ -> tween(MOVE) })
}
enum class PermissionStep(val permission: String?, val title: Int, val hint: Int) {
    Bluetooth(Manifest.permission.BLUETOOTH_CONNECT, R.string.nearby, R.string.nearby_info),
    Microphone(Manifest.permission.RECORD_AUDIO, R.string.mic, R.string.mic_info),
    Notification(if (android.os.Build.VERSION.SDK_INT >= 33) Manifest.permission.POST_NOTIFICATIONS else null, R.string.notif, R.string.notif_info),
    Settings(null, R.string.notif, R.string.notifications_error),
}

@Composable
fun RelayApp(
    appearance: Appearance, onAppearance: (Appearance) -> Unit,
    bluetoothAllowed: Boolean, micAllowed: Boolean, noticesAllowed: Boolean,
    systemSettings: () -> Unit, source: () -> Unit,
    page: Page, navigate: (Page) -> Unit, step: PermissionStep?, denied: Boolean, practiceAccess: Boolean,
    request: () -> Unit, settings: () -> Unit, devices: Devices, selectedAddress: String?,
    selected: Output?, pick: (String?, Output?) -> Unit, bluetooth: () -> Unit,
    session: SessionState, test: Boolean, toggle: (Boolean) -> Unit,
    mode: Int, setMode: (Int) -> Unit,
    volume: Int, minVolume: Int, maxVolume: Int, setVolume: (Int) -> Unit,
    chat: () -> Unit, practice: Practice, auto: (Boolean) -> Unit, file: (Boolean) -> Unit,
) {
    var settingsOrigin by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(Page.Home) }
    val motion = appearance.motion && !appearance.lite
    var voiceOrigin by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(Page.Settings) }
    var latencyOrigin by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(Page.Utilities) }
    val back = {
        when (page) {
            Page.Settings -> navigate(if (session.active) Page.Home else settingsOrigin)
            Page.Library, Page.Practice, Page.Utilities -> navigate(Page.Home)
            Page.Latency -> navigate(latencyOrigin)
            Page.Voice -> navigate(voiceOrigin)
            Page.Devices,Page.Access -> navigate(Page.Back)
            else -> navigate(Page.Settings)
        }
    }
    BackHandler(enabled = page != Page.Home && page != Page.Welcome, onBack = back)
    val base = LocalDensity.current
    val scaled = remember(base, appearance.scale) { Density(base.density, base.fontScale * appearance.scale) }
    CompositionLocalProvider(LocalGlassEnabled provides (appearance.blur && !appearance.lite), LocalMotion provides motion,
        LocalDensity provides scaled) {
        MaterialTheme(typography = relayType, colorScheme = relayColors(appearance.accent.color)) {
            Surface(color = Ink, contentColor = Paper, modifier = Modifier.fillMaxSize()) {
                Reveal(motion, appearance.blur && !appearance.lite) {
                    if (appearance.blur && !appearance.lite && (page in tabs || page==Page.Welcome)) PhoenixGlow()
                    Box(Modifier.fillMaxSize().safeDrawingPadding().imePadding(), contentAlignment = Alignment.TopCenter) {
                        if (appearance.snow && motion && (page in tabs || page==Page.Welcome)) Snow(Modifier.fillMaxSize())
                        Column(Modifier.widthIn(max = 540.dp).fillMaxSize()) {
                            if(page != Page.Welcome) Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp).heightIn(min = 54.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                if (page !in tabs) BackButton(back)
                                else Icon(painterResource(R.drawable.signal), null, Modifier.padding(6.dp).size(27.dp), tint = Accent)
                                Text("Relay", fontWeight = FontWeight.Black, letterSpacing = (-0.8).sp, fontSize = 23.sp)
                                Spacer(Modifier.weight(1f))
                                if (page in tabs)
                                    IconButton({ settingsOrigin = page; navigate(Page.Settings) }) {
                                        Icon(Icons.Default.Settings, label(R.string.prefs_title), tint = Paper)
                                    }
                            }
                            AnimatedContent(page, modifier = Modifier.weight(1f), transitionSpec = {
                                horizontal(if (targetState.ordinal >= initialState.ordinal) 1 else -1,motion)
                            }, label = "page") { visible ->
                                val opaque = visible !in tabs && visible != Page.Welcome
                                Box(Modifier.fillMaxSize().background(if(opaque) Ink else androidx.compose.ui.graphics.Color.Transparent)) {
                                when (visible) {
                                    Page.Welcome -> Welcome(bluetoothAllowed,micAllowed,noticesAllowed) { allow ->
                                        navigate(if (allow && step != null) Page.Access else Page.Home)
                                    }
                                    Page.Library -> LibraryScreen(practice, selected, { navigate(Page.Practice) }, { navigate(Page.Devices) })
                                    Page.Protection -> ProtectionScreen()
                                    Page.Latency -> LatencyScreen(selected, micAllowed, systemSettings)
                                    Page.Utilities -> Body {
                                        Title("Утилиты")
                                        Detail("Диагностика")
                                        if (session.active && !test) Detail("Для проверки останови передачу.")
                                        Secondary(if(test && session.active) "Завершить проверку" else label(R.string.check),
                                            !practice.busy && (!session.active || test)) {
                                            if (session.active) toggle(true)
                                            else if (step != null) navigate(Page.Access)
                                            else if (selected == null) navigate(Page.Devices)
                                            else { navigate(Page.Home); toggle(true) }
                                        }
                                        Secondary("Задержка",!session.active && !practice.busy) { latencyOrigin=Page.Utilities; navigate(Page.Latency) }
                                        Detail("Быстрые действия")
                                        QuickActions(chat) { practice.parts.joinToString("\n") { it.text }.ifBlank { practice.text } }
                                    }
                                    Page.Settings -> SettingsScreen(source) { voiceOrigin=Page.Settings; navigate(it) }
                                    Page.Transmission,Page.Profiles,Page.Behavior,Page.Appearance,Page.Performance,
                                    Page.Advanced,Page.Voice,Page.Storage,Page.Data ->
                                        Preferences(visible,appearance,onAppearance,practice,auto,selected,mode,setMode,session) {
                                            latencyOrigin=Page.Advanced; navigate(it)
                                        }
                                    Page.Permissions -> PermissionsScreen(bluetoothAllowed, micAllowed, noticesAllowed, systemSettings)
                                    Page.Privacy -> PrivacyScreen(systemSettings)
                                    Page.Access -> step?.let {
                                        PermissionPage(it, denied, practiceAccess, request, settings, back)
                                    }
                                    Page.Devices -> DeviceList(devices, selected, selectedAddress, pick, bluetooth)
                                    Page.Practice -> PracticeScreen(practice, selected, { navigate(Page.Devices) }, { voiceOrigin=Page.Practice; navigate(Page.Voice) }, file)
                                    Page.Home -> Body {
                                        val active = session.active
                                        val phase = session.phase
                                        val headset = session.route ?: selected
                                        val ready = selected != null && step == null
                                        val title = when (phase) {
                                            Phase.Running -> if (session.muted) R.string.muted_live else if (test) R.string.check_title else R.string.running
                                            Phase.Starting -> R.string.starting
                                            Phase.Stopping -> R.string.stopping
                                            Phase.Reconnecting -> R.string.reconnecting
                                            else -> when {
                                                selected != null -> R.string.standby
                                                !bluetoothAllowed -> R.string.bluetooth_access
                                                !devices.enabled -> R.string.bt_disabled
                                                else -> R.string.need_headset
                                            }
                                        }
                                        val running = phase == Phase.Running
                                        Glass(Modifier.fillMaxWidth().animateContentSize(tween(if(motion) MOVE else 0))) {
                                            Column(Modifier.fillMaxWidth()) {
                                                AnimatedContent(title, Modifier.heightIn(min=66.dp),
                                                    transitionSpec={ horizontal(1,motion) },label="status") { Title(label(it)) }
                                                if (appearance.technical && headset != null) {
                                                    val dsp = session.meter?.p95Micros ?: 0L
                                                    Text(profile(headset)+" · 48 кГц PCM · выход "+headset.id+
                                                        if(dsp>0) " · DSP p95 $dsp мкс" else "",color=Faint,fontSize=12.sp)
                                                }
                                                SignalMic(running && !session.muted, session.meter?.peak ?: 0)
                                                androidx.compose.animation.AnimatedVisibility(running,
                                                    enter=fadeIn(tween(if(motion) MOVE else 0)),exit=fadeOut(tween(if(motion) 110 else 0))) {
                                                    Row(verticalAlignment=Alignment.CenterVertically) {
                                                        if(session.startedAt>0) Duration(session.startedAt)
                                                        Spacer(Modifier.width(10.dp))
                                                        Secondary(if(session.muted) "Продолжить" else "Пауза") { RelayService.mute(!session.muted) }
                                                    }
                                                }
                                            }
                                        }
                                        if (phase == Phase.Reconnecting) Detail(label(R.string.wait_info,headset?.name.orEmpty()))
                                        if (session.error != 0) Detail(label(session.error), Coral)
                                        if (active) {
                                            Surface(color=Plate,shape=RoundedCornerShape(18.dp),modifier=Modifier.fillMaxWidth()) { Text("Телефон → "+headset?.name.orEmpty(),Modifier.padding(horizontal=18.dp,vertical=24.dp),maxLines=1,overflow=TextOverflow.Ellipsis) }
                                        } else {
                                            Entry(headset?.name ?: label(R.string.choose),
                                                headset?.let { if(appearance.technical) label(R.string.audio_route, profile(it), it.id) else "Выбрано для передачи" }
                                                    ?: when {
                                                        !bluetoothAllowed -> "Дай доступ к Bluetooth"
                                                        !devices.enabled -> "Сначала включи Bluetooth"
                                                        else -> label(R.string.check_connection)
                                                    }, headset != null) { navigate(Page.Devices) }
                                        }
                                        if (test && active) Detail(label(R.string.check_info))
                                        val action = when {
                                            active && test -> R.string.check_end
                                            active -> R.string.stop
                                            step != null -> R.string.setup
                                            !ready -> R.string.choose
                                            else -> R.string.start
                                        }
                                        if (!active && bluetoothAllowed && !devices.enabled) Primary(label(R.string.bt_settings),click=bluetooth)
                                        else Primary(label(action), phase != Phase.Stopping && (active || !practice.busy), active) { toggle(false) }
                                        if (phase == Phase.Reconnecting) Secondary(label(R.string.bt_settings), click = bluetooth)
                                        if (test && active) session.meter?.let {
                                            Detail(label(R.string.stats, it.routeMillis, it.dropped, it.underruns))
                                            if (it.p95Micros > 0) Detail(label(R.string.dsp95, it.p95Micros))
                                        }
                                        HorizontalDivider(color = Line)
                                        val profiles = listOf(0, 1, 3)
                                        Options(listOf("Обычный", "Шумно", "Шёпот"), profiles.indexOf(mode)) { setMode(profiles[it]) }
                                        if (mode == 0) Detail("Естественный голос с ограничением пиков")
                                        if (mode == 1) Detail("Шумоподавление · держи телефон близко к лицу")
                                        if (mode == 3) Detail("Усиление тихой речи · начни с малой громкости")
                                        if (maxVolume > minVolume) Volume(volume, minVolume, maxVolume,
                                            selected != null && phase != Phase.Reconnecting, setVolume)
                                        if (practice.preparing) WorkProgress(practice)
                                    }
                                    Page.Back -> Unit
                                }
                                }
                            }
                            if (page in tabs) {
                                if (page != Page.Practice && practice.background) {
                                    Surface(onClick = { navigate(Page.Practice) }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                                        shape = RoundedCornerShape(24.dp), color = Plate) {
                                        Row(Modifier.padding(start = 16.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Text(if (practice.whole) "Запись целиком" else "Строка ${practice.index + 1}", Modifier.weight(1f))
                                            TextButton({ practice.pause(!practice.paused) }) { Text(if (practice.paused) "Играть" else "Пауза") }
                                            TextButton({ practice.stop() }) { Text("Стоп") }
                                        }
                                    }
                                }
                                RelayNav(motion, page, !session.active, navigate)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RelayNav(motion: Boolean, page: Page, practiceReady: Boolean, navigate: (Page) -> Unit) {
    val position by animateFloatAsState(tabs.indexOf(page).toFloat(),tween(if(motion) MOVE else 0),label="dock")
    BoxWithConstraints(Modifier.padding(horizontal=16.dp,vertical=10.dp).fillMaxWidth()
        .clip(RoundedCornerShape(32.dp)).background(Plate).padding(5.dp)) {
        val width = maxWidth/tabs.size
        val show = width.value >= 76 * LocalDensity.current.fontScale
        Box(Modifier.offset { IntOffset((width.toPx()*position).roundToInt(),0) }.width(width)
            .height(if(show) 60.dp else 50.dp).padding(horizontal=3.dp)
            .background(Paper.copy(.11f),RoundedCornerShape(26.dp)))
        Row(Modifier.fillMaxWidth().selectableGroup()) {
            for (target in tabs) {
                val name = when(target) { Page.Home -> "Связь"; Page.Practice -> "По строкам"; Page.Library -> "Библиотека"; else -> "Утилиты" }
                val enabled = target == Page.Home || target == Page.Utilities || practiceReady
                val color by animateColorAsState(if(target==page) Accent else if(enabled) Paper else Faint.copy(.55f),
                    tween(if(motion) MOVE else 0),label="icon")
                Column(Modifier.weight(1f).height(if(show) 60.dp else 50.dp).clip(RoundedCornerShape(25.dp))
                    .selectable(target==page, enabled=enabled,role=Role.Tab) { navigate(target) },
                    horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
                    val desc = if(show) null else name
                    if(target==Page.Home) Icon(painterResource(R.drawable.signal),desc,tint=color)
                    else Icon(when(target) { Page.Library -> Icons.AutoMirrored.Filled.List; Page.Practice -> Icons.Default.PlayArrow; else -> Icons.Default.Build },desc,tint=color)
                    if(show) Text(name,color=color,fontSize=10.sp,lineHeight=16.sp,maxLines=1,fontWeight=FontWeight.SemiBold,letterSpacing=0.sp)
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
