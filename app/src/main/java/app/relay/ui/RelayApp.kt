package app.relay.ui

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.material.icons.filled.Build
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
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
import androidx.compose.runtime.saveable.rememberSaveable
import app.relay.BuildConfig
import app.relay.R
import app.relay.bluetooth.*
import app.relay.practice.Practice
import app.relay.session.*
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

enum class Page { Welcome, Access, Devices, Home, Practice, Utilities, Settings, Transmission, Profiles, Behavior,
    Voice, Protection, Appearance, Performance, Storage, Data, Permissions, Privacy, Advanced, Latency, Guide, Back }
internal val tabs = if (BuildConfig.PRACTICE) listOf(Page.Home,Page.Practice,Page.Utilities) else listOf(Page.Home,Page.Utilities)

internal fun restorePage(name: String?, practiceEnabled: Boolean = BuildConfig.PRACTICE): Page =
    Page.entries.firstOrNull {
        it.name == name && it != Page.Back && (practiceEnabled || it != Page.Practice && it != Page.Voice)
    } ?: Page.Home

internal const val MOVE = 260
internal fun AnimatedContentTransitionScope<*>.horizontal(direction:Int, motion:Boolean): ContentTransform {
    if (!motion) return (EnterTransition.None togetherWith ExitTransition.None).using(null)
    val enter = slideInHorizontally(tween(MOVE)) { direction * it / 12 } +
        fadeIn(tween(190, easing = LinearOutSlowInEasing))
    val exit = slideOutHorizontally(tween(175)) { -direction * it / 12 } +
        fadeOut(tween(165, easing = LinearEasing))
    return (enter togetherWith exit).using(null)
}

@Composable
fun RelayApp(
    appearance: Appearance, onAppearance: (Appearance) -> Unit,
    bluetoothAllowed: Boolean, micAllowed: Boolean, noticesAllowed: Boolean,
    systemSettings: () -> Unit, source: () -> Unit,
    page: Page, navigate: (Page) -> Unit, step: PermissionStep?, denied: Boolean, purpose: AccessPurpose,
    request: () -> Unit, settings: () -> Unit, devices: Devices, selectedAddress: String?,
    selected: Output?, pick: (String?, Output?) -> Unit, bluetooth: () -> Unit,
    session: SessionState, test: Boolean, toggle: (Boolean) -> Unit,
    mode: Int, setMode: (Int) -> Unit,
    volume: Int, minVolume: Int, maxVolume: Int, setVolume: (Int) -> Unit,
    chat: () -> Unit, practice: Practice, auto: (Boolean) -> Unit, file: (Boolean) -> Unit,
) {
    var settingsOrigin by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(Page.Home) }
    val motion = appearance.motion && !appearance.lite
    var expanded by rememberSaveable { mutableStateOf<Page?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var diagnostics by rememberSaveable { mutableStateOf(false) }
    var latencyOrigin by rememberSaveable { mutableStateOf(Page.Utilities) }
    val screenState = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    fun openSettings(section: Page? = null) {
        settingsOrigin = page
        if (section != null) screenState.removeState(Page.Settings.name)
        query = ""
        expanded = section
        navigate(Page.Settings)
    }
    fun switchTab(tab: Page) {
        if (tab != page) diagnostics = false
        navigate(tab)
    }
    val back: () -> Unit = {
        when (page) {
            Page.Settings -> if (expanded != null) expanded = null else {
                query = ""
                navigate(if (session.active && settingsOrigin == Page.Practice) Page.Home else settingsOrigin)
            }
            Page.Guide -> navigate(if (session.active && settingsOrigin == Page.Practice) Page.Home else settingsOrigin)
            Page.Practice -> navigate(Page.Home)
            Page.Utilities -> if (diagnostics) {
                diagnostics = false
                navigate(Page.Settings)
            } else navigate(Page.Home)
            Page.Latency -> navigate(latencyOrigin)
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
            val exportTexts = rememberTextExport(page == Page.Home && !session.active && !practice.busy)
            Surface(color = Ink, contentColor = Paper, modifier = Modifier.fillMaxSize()) {
                Reveal(motion, appearance.blur && !appearance.lite) {
                    if (appearance.blur && !appearance.lite && (page in tabs || page==Page.Welcome)) PhoenixGlow()
                    Box(Modifier.fillMaxSize().safeDrawingPadding().imePadding(), contentAlignment = Alignment.TopCenter) {
                        if (appearance.snow && motion && (page in tabs || page==Page.Welcome)) Snow(Modifier.fillMaxSize())
                        Column(Modifier.widthIn(max = 540.dp).fillMaxSize()) {
                            if(page != Page.Welcome) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).heightIn(min = 54.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                if (page !in tabs) BackButton(back)
                                else Icon(painterResource(R.drawable.signal), null, Modifier.padding(6.dp).size(27.dp), tint = Accent)
                                Text("Relay", fontWeight = FontWeight.Black, letterSpacing = (-0.8).sp, fontSize = 23.sp)
                                Spacer(Modifier.weight(1f))
                                if (page in tabs) {
                                    IconButton({ settingsOrigin = page; navigate(Page.Guide) }) {
                                        Icon(Icons.Outlined.Info, label(R.string.help_relay), tint = Paper)
                                    }
                                    IconButton({ openSettings() }) {
                                        Icon(Icons.Default.Settings, label(R.string.prefs_title), tint = Paper)
                                    }
                                }
                            }
                            AnimatedContent(page, modifier = Modifier.weight(1f), transitionSpec = {
                                horizontal(if (targetState.ordinal >= initialState.ordinal) 1 else -1,motion)
                            }, label = "page") { visible ->
                                val opaque = visible !in tabs && visible != Page.Welcome
                                Box(Modifier.fillMaxSize().background(if(opaque) Ink else androidx.compose.ui.graphics.Color.Transparent)) {
                                screenState.SaveableStateProvider(visible.name) {
                                when (visible) {
                                    Page.Welcome -> Welcome({ navigate(Page.Access) }, { navigate(Page.Home) })
                                    Page.Guide -> Guide(navigate)
                                    Page.Latency -> LatencyScreen(selected, micAllowed, appearance.technical, { navigate(Page.Access) }, { navigate(Page.Devices) })
                                    Page.Utilities -> Body {
                                        Title(label(R.string.utilities))
                                        Detail(label(R.string.test_output), Accent)
                                        when {
                                            session.active && test -> Primary(label(R.string.check_end), stop = true) { toggle(true) }
                                            session.active -> Entry(label(R.string.live_in_progress), label(R.string.stop_live_first)) { navigate(Page.Home) }
                                            practice.busy -> Entry(label(R.string.busy_audio), label(R.string.stop_audio)) { navigate(Page.Practice) }
                                            else -> {
                                                Entry(label(R.string.check), label(R.string.check_hint)) {
                                                    if (step != null) navigate(Page.Access)
                                                    else if (selected == null) navigate(Page.Devices)
                                                    else { navigate(Page.Home); toggle(true) }
                                                }
                                                Entry(label(R.string.measure), label(R.string.latency_hint)) {
                                                    latencyOrigin = Page.Utilities
                                                    navigate(Page.Latency)
                                                }
                                            }
                                        }
                                    }
                                    Page.Settings,Page.Transmission,Page.Profiles,Page.Behavior,Page.Appearance,Page.Performance,
                                    Page.Advanced,Page.Voice,Page.Storage,Page.Data,Page.Protection,Page.Permissions,Page.Privacy ->
                                        SettingsScreen(source,expanded,{ expanded=it },query,{query=it}) { section ->
                                            when(section) {
                                                Page.Protection -> ProtectionScreen()
                                                Page.Permissions -> PermissionsScreen(bluetoothAllowed, micAllowed, noticesAllowed, systemSettings)
                                                Page.Privacy -> PrivacyScreen(systemSettings)
                                                else -> Preferences(section,appearance,onAppearance,practice,auto,selected,mode,setMode,session,exportTexts) {
                                                    if (it == Page.Latency) latencyOrigin = Page.Settings
                                                    if (it == Page.Utilities) diagnostics = true
                                                    navigate(it)
                                                }
                                            }
                                        }
                                    Page.Access -> step?.let {
                                        PermissionPage(it, purpose, denied, bluetoothAllowed, micAllowed, noticesAllowed,
                                            request, settings) { navigate(if (purpose == AccessPurpose.Welcome) Page.Home else Page.Back) }
                                    }
                                    Page.Devices -> DeviceList(devices, selected, selectedAddress, appearance.technical, pick, bluetooth)
                                    Page.Practice -> PracticeScreen(practice, selected, { navigate(Page.Devices) }, { openSettings(Page.Voice) }, file)
                                    Page.Home -> HomeScreen(
                                        session, test, practice, appearance.technical,
                                        bluetoothAllowed, devices, step, selected,
                                        navigate, bluetooth, toggle, chat, mode, setMode,
                                        volume, minVolume, maxVolume, setVolume,
                                    )
                                    Page.Back -> Unit
                                }
                                }
                                }
                            }
                            val showBar = if (motion) slideInVertically(tween(210)) { it } + fadeIn(tween(150)) else EnterTransition.None
                            val hideBar = if (motion) slideOutVertically(tween(180)) { it } + fadeOut(tween(170)) else ExitTransition.None
                            AnimatedVisibility(page in tabs, enter = showBar, exit = hideBar) {
                                Column {
                                    AnimatedVisibility(page != Page.Practice && practice.background, enter = showBar, exit = hideBar) {
                                        Surface(onClick = { navigate(Page.Practice) }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                                            shape = RoundedCornerShape(24.dp), color = Plate) {
                                            Row(Modifier.padding(start = 16.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                                Text(if (practice.whole) label(R.string.entire_audio) else label(R.string.chunk, practice.index + 1), Modifier.weight(1f))
                                                TextButton(practice::togglePlayback) { Text(practice.playLabel) }
                                                TextButton({ practice.stop() }) { Text(label(R.string.stop_short)) }
                                            }
                                        }
                                    }
                                    RelayNav(motion, page, !session.active, ::switchTab)
                                }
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
    // Stay on the last tab while the dock slides out below a detail screen.
    var last by remember { mutableIntStateOf(0) }
    val target = tabs.indexOf(page).takeIf { it >= 0 } ?: last
    SideEffect { last = target }
    val move = updateTransition(target, label = "dock")
    @Composable fun edge(right: Boolean) = move.animateFloat(transitionSpec = {
        val leading = (targetState > initialState) == right
        if (!motion) snap() else spring(dampingRatio = .92f, stiffness = if (leading) 960f else 540f)
    }, label = if (right) "end" else "start") { it.toFloat() }
    val start = edge(false)
    val end = edge(true)
    BoxWithConstraints(Modifier.padding(horizontal = 16.dp, vertical = 10.dp).fillMaxWidth()
        .clip(RoundedCornerShape(32.dp)).background(Plate).padding(6.dp)) {
        val width = maxWidth / tabs.size
        val show = width >= 62.dp
        val labelSize = minOf(12f, width.value / 6.9f / LocalDensity.current.fontScale)
        val fill = Paper.copy(alpha = .11f)
        // Sample both springs in draw, without measuring the labels on every frame.
        Row(Modifier.fillMaxWidth().selectableGroup().drawBehind {
            val cell = size.width / tabs.size
            val left = (cell * start.value).coerceIn(0f, size.width)
            val right = (cell * (end.value + 1)).coerceIn(left, size.width)
            drawRoundRect(fill, Offset(left, 0f), Size(right - left, size.height), CornerRadius(26.dp.toPx()))
        }) {
            for (tab in tabs) {
                val name = label(when (tab) {
                    Page.Home -> R.string.live
                    Page.Practice -> R.string.practice
                    else -> R.string.utilities
                })
                val enabled = tab != Page.Practice || practiceReady
                val color by animateColorAsState(if (tabs[target] == tab) Accent else if (enabled) Paper else Faint.copy(.82f),
                    tween(if (motion) 190 else 0), label = "icon")
                val source = remember(tab) { MutableInteractionSource() }
                val pressed by source.collectIsPressedAsState()
                val scale = animateFloatAsState(if (pressed && motion) .92f else 1f,
                    if (motion) spring(.78f, 900f) else snap(), label = "press")
                Column(Modifier.weight(1f).height(if (show) 60.dp else 50.dp)
                    .selectable(selected = tab == page, interactionSource = source, indication = null,
                        role = Role.Tab, onClick = { navigate(tab) })
                    .graphicsLayer { scaleX = scale.value; scaleY = scale.value },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    val desc = if (show) null else name
                    if (tab == Page.Home) Icon(painterResource(R.drawable.signal), desc, tint = color)
                    else Icon(if (tab == Page.Practice) Icons.Default.PlayArrow else Icons.Default.Build, desc, tint = color)
                    if (show) Text(name, color = color, fontSize = labelSize.sp, lineHeight = (labelSize * 1.5f).sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp)
                }
            }
        }
    }
}

@Composable
internal fun Duration(since: Long) {
    var seconds by remember { mutableLongStateOf(0) }
    LaunchedEffect(since) {
        while (true) {
            seconds = (SystemClock.elapsedRealtime() - since) / 1000
            delay(1000)
        }
    }
    Text("%02d:%02d".format(seconds / 60, seconds % 60), fontSize = 22.sp, fontFamily = FontFamily.Monospace)
}

internal fun profile(route: Output) = if (route.a2dp) "A2DP" else "LE Audio"

@Composable
private fun DeviceList(devices: Devices, selected: Output?, address: String?, technical: Boolean,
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
                val routeInfo = when {
                    technical -> label(R.string.audio_route, profile(route), route.id)
                    devices.outputs.count { it.name == route.name } > 1 -> label(R.string.device_number, route.id)
                    else -> label(R.string.device_connected)
                }
                Entry(route.name, if (selectedNow) label(R.string.device_selected) + " · " + routeInfo else routeInfo,
                    selectedNow) {
                    if (route.address != null && devices.match(route.address) == route) choose(route.address, null)
                    else choose(null, route)
                }
            }
        }
        Secondary(label(R.string.bt_settings), click = settings)
        val offline = devices.disconnected
        if (offline.isNotEmpty()) Detail(label(R.string.paired))
        offline.forEach { device ->
            val chosen = device.address.equals(address, ignoreCase = true)
            val note = label(R.string.paired_only)
            val suffix = if (technical || offline.count { it.name == device.name } > 1)
                " · " + device.address.takeLast(5) else ""
            Entry(device.name, note + suffix +
                if (chosen) " · " + label(R.string.device_selected) else "", chosen) { choose(device.address, null) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Volume(volume: Int, min: Int, max: Int, enabled: Boolean, change: (Int) -> Unit) {
    val title = label(R.string.volume)
    val color = if (enabled) Accent else Faint.copy(alpha = .46f)
    val current = volume.coerceIn(min, max)
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = if (enabled) Paper else Faint.copy(alpha = .65f), modifier = Modifier.weight(1f))
            Detail(label(R.string.percent, (current - min) * 100 / (max - min)), color)
        }
        Slider(current.toFloat(), { change(it.roundToInt()) },
            modifier = Modifier.semantics { contentDescription = title },
            valueRange = min.toFloat()..max.toFloat(), enabled = enabled,
            track = { state ->
                Canvas(Modifier.fillMaxWidth().height(8.dp)) {
                    val y = center.y
                    val position = size.width * ((state.value - min) / (max - min)).coerceIn(0f,1f)
                    // Material subtracts half the 20 dp thumb from each end.
                    val extension = 10.dp.toPx() - size.height / 2
                    drawLine(if (enabled) Line else Line.copy(.64f), Offset(-extension, y),
                        Offset(size.width + extension, y), size.height, StrokeCap.Round)
                    if (enabled && position > 0f) drawLine(color, Offset(-extension,y), Offset(position,y),size.height,StrokeCap.Round)
                }
            },
            thumb = { Box(Modifier.size(20.dp).background(color, RoundedCornerShape(50))) })
    }
}
