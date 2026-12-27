package app.relay.ui

import androidx.annotation.StringRes
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.relay.R
import app.relay.bluetooth.Devices
import app.relay.bluetooth.Output
import app.relay.practice.Practice
import app.relay.session.Phase
import app.relay.session.RelayService
import app.relay.session.SessionState

internal enum class HomeStep(@StringRes val title: Int, @StringRes val hint: Int, @StringRes val button: Int) {
    BluetoothAccess(R.string.bluetooth_access, R.string.bluetooth_hint, R.string.setup),
    EnableBluetooth(R.string.bt_disabled, R.string.enable_bt_hint, R.string.bt_settings),
    Permissions(R.string.access_needed, R.string.access_hint, R.string.setup),
    Connect(R.string.need_headset, R.string.connect_hint, R.string.connect),
    Choose(R.string.headphones_ready, R.string.choose_hint, R.string.choose),
    Ready(R.string.standby, R.string.ready_hint, R.string.start),
    Retry(R.string.failed, R.string.ready_hint, R.string.retry),
    Player(R.string.player_busy, R.string.player_hint, R.string.open_player),
    Starting(R.string.starting, R.string.starting_hint, R.string.stop),
    Live(R.string.running, R.string.live_hint, R.string.stop),
    Test(R.string.check_title, R.string.check_info, R.string.check_end),
    Paused(R.string.muted_live, R.string.paused_hint, R.string.stop),
    Reconnecting(R.string.reconnecting, R.string.wait_info, R.string.stop),
    Stopping(R.string.stopping, R.string.stopping_hint, R.string.stop),
}

internal fun homeStep(
    session: SessionState, test: Boolean, playerBusy: Boolean, bluetoothAllowed: Boolean,
    devices: Devices, missingPermission: Boolean, selected: Output?,
): HomeStep = when (session.phase) {
    Phase.Starting -> HomeStep.Starting
    Phase.Running -> when {
        session.muted -> HomeStep.Paused
        test -> HomeStep.Test
        else -> HomeStep.Live
    }
    Phase.Reconnecting -> HomeStep.Reconnecting
    Phase.Stopping -> HomeStep.Stopping
    Phase.Idle, Phase.Failed -> when {
        playerBusy -> HomeStep.Player
        !bluetoothAllowed -> HomeStep.BluetoothAccess
        !devices.enabled -> HomeStep.EnableBluetooth
        missingPermission -> HomeStep.Permissions
        selected == null && devices.outputs.isEmpty() -> HomeStep.Connect
        selected == null -> HomeStep.Choose
        session.error != 0 -> HomeStep.Retry
        else -> HomeStep.Ready
    }
}

@Composable
private fun SetupChecklist(bluetooth: Boolean, permissions: Boolean, headphones: Boolean) {
    val items = listOf(R.string.bluetooth to bluetooth, R.string.prefs_permissions to permissions,
        R.string.headphones to headphones)
    val next = items.indexOfFirst { !it.second }
    items.forEachIndexed { index, (title, done) ->
        val color = if (done || index == next) Accent else Faint
        Row(Modifier.heightIn(min = 34.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(24.dp).background(color.copy(.14f), CircleShape), contentAlignment = Alignment.Center) {
                if (done) Icon(Icons.Default.Check, label(R.string.done), Modifier.size(16.dp), tint = color)
                else Text((index + 1).toString(), fontSize = 12.sp, lineHeight = 16.sp, color = color)
            }
            Text(label(title), fontWeight = if (index == next) FontWeight.Bold else FontWeight.Medium,
                color = if (index == next) Paper else Faint, fontSize = 15.sp)
        }
    }
}

@Composable
internal fun HomeScreen(
    session: SessionState, test: Boolean, practice: Practice, technical: Boolean,
    bluetoothAllowed: Boolean, devices: Devices, missing: PermissionStep?, selected: Output?,
    navigate: (Page) -> Unit, bluetooth: () -> Unit, toggle: (Boolean) -> Unit, chat: () -> Unit,
    mode: Int, setMode: (Int) -> Unit, volume: Int, minVolume: Int, maxVolume: Int, setVolume: (Int) -> Unit,
) = Body {
    val step = homeStep(session, test, practice.busy, bluetoothAllowed, devices, missing != null, selected)
    val headset = session.route ?: selected
    val running = session.phase == Phase.Running
    val setup = !session.active && step != HomeStep.Player && step != HomeStep.Ready && step != HomeStep.Retry
    val card = Modifier.fillMaxWidth()
    Glass(if (LocalMotion.current) card.animateContentSize(tween(MOVE)) else card) {
        Column(Modifier.fillMaxWidth().padding(4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(label(step.title), fontWeight = FontWeight.Black, fontSize = 25.sp, lineHeight = 30.sp)
            when {
                step == HomeStep.Retry -> Detail(label(session.error), Coral)
                step == HomeStep.Permissions && missing == PermissionStep.Microphone -> Detail(label(R.string.mic_hint))
                step == HomeStep.Reconnecting -> Detail(label(step.hint, headset?.name.orEmpty()))
                else -> Detail(label(step.hint))
            }
            if (setup) {
                SetupChecklist(bluetoothAllowed && devices.enabled, missing == null, selected != null)
            } else if (step != HomeStep.Player) {
                SignalMic(running && !session.muted, session.meter?.peak ?: 0)
                if (headset != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(headset.name, Modifier.weight(1f), color = Accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (!session.active) TextButton({ navigate(Page.Devices) }) { Text(label(R.string.change_device)) }
                        if (step == HomeStep.Reconnecting) TextButton(bluetooth) { Text(label(R.string.bluetooth)) }
                    }
                    if (technical) {
                        Detail(label(R.string.audio_route, profile(headset), headset.id) + " · 48 кГц PCM")
                        session.meter?.let { meter ->
                            if (test) Detail(label(R.string.stats, meter.routeMillis, meter.dropped, meter.underruns))
                            if (meter.p95Micros > 0) Detail(label(R.string.dsp95, meter.p95Micros))
                        }
                    }
                }
                if (running) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween) {
                        if (session.startedAt > 0) Duration(session.startedAt)
                        TextButton({ RelayService.mute(!session.muted) }) {
                            Text(label(if (session.muted) R.string.resume else R.string.pause))
                        }
                    }
                }
            }
        }
    }
    Primary(label(step.button), enabled = step != HomeStep.Stopping, stop = session.active) {
        when (step) {
            HomeStep.BluetoothAccess, HomeStep.Permissions -> navigate(Page.Access)
            HomeStep.EnableBluetooth, HomeStep.Connect -> bluetooth()
            HomeStep.Choose -> navigate(Page.Devices)
            HomeStep.Player -> navigate(Page.Practice)
            else -> toggle(false)
        }
    }
    QuickActions(chat) { practice.parts.joinToString("\n") { it.text }.ifBlank { practice.text } }

    HorizontalDivider(color = Line)
    VoiceModes(mode, setMode, technical)
    if (maxVolume > minVolume) Volume(volume, minVolume, maxVolume,
        selected != null && session.phase != Phase.Reconnecting, setVolume)
    if (practice.preparing) WorkProgress(practice)
}

@Composable
internal fun VoiceModes(mode: Int, setMode: (Int) -> Unit, technical: Boolean) {
    val modes = listOf(0, 1, 3)
    Options(listOf(label(R.string.normal), label(R.string.noisy), label(R.string.whisper)), modes.indexOf(mode)) {
        setMode(modes[it])
    }
    Detail(label(when (mode) {
        1 -> if (technical) R.string.noisy_technical else R.string.noisy_hint
        3 -> if (technical) R.string.whisper_technical else R.string.whisper_hint
        else -> if (technical) R.string.normal_technical else R.string.normal_hint
    }))
}
