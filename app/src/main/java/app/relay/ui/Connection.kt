package app.relay.ui

import android.Manifest
import app.relay.R
import app.relay.bluetooth.Devices
import app.relay.bluetooth.Output

enum class PermissionStep(val permission: String?, val title: Int, val hint: Int) {
    Bluetooth(Manifest.permission.BLUETOOTH_CONNECT, R.string.nearby, R.string.nearby_info),
    Microphone(Manifest.permission.RECORD_AUDIO, R.string.mic, R.string.mic_info),
    Notification(if (android.os.Build.VERSION.SDK_INT >= 33) Manifest.permission.POST_NOTIFICATIONS else null, R.string.notif, R.string.notif_info),
    Settings(null, R.string.notif, R.string.notifications_error),
}

// Device selection and text playback have no need for a recording permission.
enum class AccessPurpose { Welcome, Live, Devices, Measurement }

internal data class AccessState(
    val bluetooth: Boolean,
    val microphone: Boolean,
    val notices: Boolean,
    val canAskForNotifications: Boolean,
) {
    fun next(purpose: AccessPurpose): PermissionStep? = when {
        !bluetooth -> PermissionStep.Bluetooth
        purpose == AccessPurpose.Devices -> null
        !microphone -> PermissionStep.Microphone
        purpose == AccessPurpose.Measurement || notices -> null
        canAskForNotifications -> PermissionStep.Notification
        else -> PermissionStep.Settings
    }
}

internal enum class NextAction { Permissions, Bluetooth, Select, Start }

internal data class ConnectionPrompt(val title: String, val hint: String, val button: String, val action: NextAction)

internal fun connectionPrompt(devices: Devices, output: Output?, step: PermissionStep?): ConnectionPrompt =
    when {
        step == PermissionStep.Bluetooth -> ConnectionPrompt(
            "Связь через Bluetooth", "Разреши доступ к устройствам поблизости, чтобы выбрать наушники.",
            "Настроить доступ", NextAction.Permissions)
        !devices.enabled -> ConnectionPrompt(
            "Bluetooth выключен", "Включи Bluetooth на телефоне и подключи наушники.",
            "Открыть Bluetooth", NextAction.Bluetooth)
        devices.outputs.isEmpty() -> ConnectionPrompt(
            "Подключи наушники", if (devices.callOnly) "Включи «Мультимедиа» в настройках наушников. Сейчас доступны только звонки."
            else "Подключи их в настройках Bluetooth. Затем вернись в Relay.",
            if (devices.paired.isEmpty()) "Открыть Bluetooth" else "Выбрать наушники",
            if (devices.paired.isEmpty()) NextAction.Bluetooth else NextAction.Select)
        output == null -> ConnectionPrompt(
            "Выбери наушники", "Твой голос с микрофона телефона будет слышен в выбранных наушниках.",
            "Выбрать наушники", NextAction.Select)
        step == PermissionStep.Microphone -> ConnectionPrompt(
            "Нужен микрофон", "Разреши доступ, чтобы передавать голос с телефона в наушники.",
            "Настроить доступ", NextAction.Permissions)
        step != null -> ConnectionPrompt(
            "Нужны уведомления", "Включи их, чтобы останавливать передачу, когда Relay свёрнут.",
            "Настроить уведомления", NextAction.Permissions)
        else -> ConnectionPrompt(
            "Микрофон выключен", "Начни передачу и говори в телефон.",
            "Начать передачу", NextAction.Start)
    }

internal val Devices.disconnected: List<app.relay.bluetooth.Paired>
    get() = paired.filter { device -> outputs.none { device.address.equals(it.address, ignoreCase = true) } }
