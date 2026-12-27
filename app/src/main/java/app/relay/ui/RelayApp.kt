package app.relay.ui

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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.relay.BuildConfig
import app.relay.R
import app.relay.bluetooth.*
import app.relay.practice.Practice
import app.relay.session.*
import kotlin.math.roundToInt

enum class Page { Welcome, Access, Devices, Home, Practice, Library, Utilities, Settings, Transmission, Profiles, Behavior,
    Voice, Protection, Appearance, Performance, Storage, Data, Permissions, Privacy, Advanced, Latency, Guide, Back }
internal val tabs = if (BuildConfig.PRACTICE) listOf(Page.Home,Page.Practice,Page.Library,Page.Utilities) else listOf(Page.Home,Page.Utilities)
internal const val MOVE = 260
internal fun AnimatedContentTransitionScope<*>.horizontal(direction:Int, motion:Boolean): ContentTransform {
    if (!motion) return EnterTransition.None togetherWith ExitTransition.None
    return (slideInHorizontally(tween(MOVE)) { direction*it/10 } + fadeIn(tween(160,85)))
        .togetherWith(slideOutHorizontally(tween(170)) { -direction*it/10 } + fadeOut(tween(95)))
        .using(SizeTransform(clip=true) { _,_ -> tween(MOVE) })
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
    var voiceOrigin by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(Page.Settings) }
    var latencyOrigin by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(Page.Utilities) }
    val settingsState = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    val back = {
        when (page) {
            Page.Settings, Page.Guide -> navigate(if (session.active && settingsOrigin in listOf(Page.Library, Page.Practice)) Page.Home else settingsOrigin)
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
                                if (page in tabs) {
                                    IconButton({ settingsOrigin = page; navigate(Page.Guide) }) {
                                        Icon(Icons.Outlined.Info, "Как пользоваться Relay", tint = Paper)
                                    }
                                    IconButton({ settingsOrigin = page; navigate(Page.Settings) }) {
                                        Icon(Icons.Default.Settings, label(R.string.prefs_title), tint = Paper)
                                    }
                                }
                            }
                            AnimatedContent(page, modifier = Modifier.weight(1f), transitionSpec = {
                                horizontal(if (targetState.ordinal >= initialState.ordinal) 1 else -1,motion)
                            }, label = "page") { visible ->
                                val opaque = visible !in tabs && visible != Page.Welcome
                                Box(Modifier.fillMaxSize().background(if(opaque) Ink else androidx.compose.ui.graphics.Color.Transparent)) {
                                when (visible) {
                                    Page.Welcome -> Welcome({ navigate(Page.Access) }, { navigate(Page.Home) })
                                    Page.Guide -> Guide(navigate)
                                    Page.Library -> LibraryScreen(practice, selected, { navigate(Page.Practice) }, { navigate(Page.Devices) })
                                    Page.Protection -> ProtectionScreen()
                                    Page.Latency -> LatencyScreen(selected, micAllowed, { navigate(Page.Access) }, { navigate(Page.Devices) })
                                    Page.Utilities -> Body {
                                        Title("Утилиты")
                                        Detail("Проверка наушников", Accent)
                                        when {
                                            session.active && test -> Primary("Завершить проверку",stop=true) { toggle(true) }
                                            session.active -> Entry("Идёт передача", "Перейди на вкладку «Связь» и останови передачу для проверки.") { navigate(Page.Home) }
                                            practice.busy -> Entry("Аудио занято", "Заверши работу с аудио перед проверкой.") { navigate(Page.Practice) }
                                            else -> {
                                                Entry("Проверить звук", "Включить микрофон телефона и услышать свой голос в наушниках.") {
                                                    if (step != null) navigate(Page.Access)
                                                    else if (selected == null) navigate(Page.Devices)
                                                    else { navigate(Page.Home); toggle(true) }
                                                }
                                                Entry("Измерить задержку", "Узнать, сколько времени звук идёт до наушника и обратно.") {
                                                    latencyOrigin = Page.Utilities
                                                    navigate(Page.Latency)
                                                }
                                            }
                                        }
                                        Detail("Быстрые действия", Accent)
                                        QuickActions(chat) { practice.parts.joinToString("\n") { it.text }.ifBlank { practice.text } }
                                    }
                                    Page.Settings -> settingsState.SaveableStateProvider("menu") {
                                        SettingsScreen(source) { voiceOrigin=Page.Settings; navigate(it) }
                                    }
                                    Page.Transmission,Page.Profiles,Page.Behavior,Page.Appearance,Page.Performance,
                                    Page.Advanced,Page.Voice,Page.Storage,Page.Data ->
                                        Preferences(visible,appearance,onAppearance,practice,auto,selected,mode,setMode,session) {
                                            latencyOrigin=Page.Advanced; navigate(it)
                                        }
                                    Page.Permissions -> PermissionsScreen(bluetoothAllowed, micAllowed, noticesAllowed, systemSettings)
                                    Page.Privacy -> PrivacyScreen(systemSettings)
                                    Page.Access -> step?.let {
                                        PermissionPage(it, purpose, denied, bluetoothAllowed, micAllowed, noticesAllowed,
                                            request, settings) { navigate(if (purpose == AccessPurpose.Welcome) Page.Home else Page.Back) }
                                    }
                                    Page.Devices -> DeviceList(devices, selected, selectedAddress, appearance.technical, pick, bluetooth)
                                    Page.Practice -> PracticeScreen(practice, selected, { navigate(Page.Devices) }, { voiceOrigin=Page.Practice; navigate(Page.Voice) }, file)
                                    Page.Home -> LiveScreen(session, test, toggle, step, devices, selected,
                                        appearance.technical, navigate, bluetooth, mode, setMode, practice,
                                        volume, minVolume, maxVolume, setVolume)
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
                                            TextButton(practice::togglePlayback) { Text(practice.playLabel) }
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
        // Keep the names visible on narrow phones. The icons carry full TalkBack labels
        // only in the very narrow multi-window layout.
        val show = width >= 62.dp
        val labelSize = minOf(11f, width.value / 6.9f / LocalDensity.current.fontScale)
        Box(Modifier.offset { IntOffset((width.toPx()*position).roundToInt(),0) }.width(width)
            .height(if(show) 60.dp else 50.dp).padding(horizontal=3.dp)
            .background(Paper.copy(.11f),RoundedCornerShape(26.dp)))
        Row(Modifier.fillMaxWidth().selectableGroup()) {
            for (target in tabs) {
                val name = when(target) { Page.Home -> "Связь"; Page.Practice -> "По строкам"; Page.Library -> "Библиотека"; else -> "Утилиты" }
                val enabled = target == Page.Home || target == Page.Utilities || practiceReady
                val color by animateColorAsState(if(target==page) Accent else if(enabled) Paper else Faint.copy(.82f),
                    tween(if(motion) MOVE else 0),label="icon")
                Column(Modifier.weight(1f).height(if(show) 60.dp else 50.dp).clip(RoundedCornerShape(25.dp))
                    .selectable(target==page,role=Role.Tab) { navigate(target) },
                    horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
                    val desc = if(show) null else name
                    if(target==Page.Home) Icon(painterResource(R.drawable.signal),desc,tint=color)
                    else Icon(when(target) { Page.Library -> Icons.AutoMirrored.Filled.List; Page.Practice -> Icons.Default.PlayArrow; else -> Icons.Default.Build },desc,tint=color)
                    if(show) Text(name, color=color, fontSize=labelSize.sp, lineHeight=(labelSize*1.5f).sp,
                        maxLines=1, overflow=TextOverflow.Ellipsis, fontWeight=FontWeight.SemiBold, letterSpacing=0.sp)
                }
            }
        }
    }
}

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
                val status = if (selectedNow) "Выбрано" else "Выбрать для звука"
                val info = if (technical) " · " + label(R.string.audio_route, profile(route), route.id)
                    else if (devices.outputs.count { it.name == route.name } > 1) " · ${profile(route)} · ${route.id}" else ""
                Entry(route.name, status + info, selectedNow) {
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
            val suffix = if (technical || offline.count { it.name == device.name } > 1)
                " · " + device.address.takeLast(5) else ""
            Entry(device.name, label(R.string.paired_only) + suffix, chosen) { choose(device.address, null) }
        }
    }
}
