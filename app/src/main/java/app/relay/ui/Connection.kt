package app.relay.ui

import android.Manifest
import app.relay.R
import app.relay.bluetooth.Devices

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

internal val Devices.disconnected: List<app.relay.bluetooth.Paired>
    get() = paired.filter { device -> outputs.none { device.address.equals(it.address, ignoreCase = true) } }
