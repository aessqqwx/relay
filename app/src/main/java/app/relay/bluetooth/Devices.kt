package app.relay.bluetooth

import android.Manifest
import app.relay.audio.isLiveMode
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager

data class Output(
    val id: Int,
    val name: String,
    val address: String?,
    val a2dp: Boolean,
    val manual: Boolean = false,
) {
    fun samePort(other: Output): Boolean = matchesPort(other.id, other.a2dp, other.address)

    internal fun matchesPort(port: Int, classic: Boolean, currentAddress: String?) =
        id == port && a2dp == classic && address.equals(currentAddress, ignoreCase = true)
}
data class Paired(val name: String, val address: String)

data class Devices(
    val enabled: Boolean = false,
    val paired: List<Paired> = emptyList(),
    val outputs: List<Output> = emptyList(),
    val callOnly: Boolean = false,
) {
    fun match(address: String?): Output? {
        if (address.isNullOrBlank()) return null
        val matching = outputs.filter { address.equals(it.address, ignoreCase = true) }
        val classic = matching.filter { it.a2dp }
        return classic.ifEmpty { matching }.singleOrNull()
    }
}

fun AudioDeviceInfo.isMediaHeadset() =
    type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || type == AudioDeviceInfo.TYPE_BLE_HEADSET

internal fun publishedAddress(value: String?): String? = value?.takeUnless {
    it.isBlank() || it == "02:00:00:00:00:00" || it == "00:00:00:00:00:00"
}

fun AudioDeviceInfo.mediaOutput(): Output? {
    if (!isSink || !isMediaHeadset()) return null
    return Output(id, productName.toString(), publishedAddress(address),
        type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)
}

// Avoid constructing an Output and reading productName on every 10 ms block.
fun AudioDeviceInfo.matches(expected: Output): Boolean =
    isSink && isMediaHeadset() &&
        expected.matchesPort(id, type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, publishedAddress(address))

fun Context.allowed(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

@SuppressLint("MissingPermission")
fun Context.devices(): Devices {
    if (!allowed(Manifest.permission.BLUETOOTH_CONNECT)) return Devices()
    return try {
        val adapter = getSystemService(BluetoothManager::class.java)?.adapter
        if (adapter?.isEnabled != true) return Devices()
        val outputs = getSystemService(AudioManager::class.java).getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val media = outputs.mapNotNull { it.mediaOutput() }
        val paired = adapter.bondedDevices.map { Paired(it.name ?: "Bluetooth", it.address) }
        Devices(true, paired.sortedBy { it.name }, media,
            outputs.any { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO } && media.isEmpty())
    } catch (_: SecurityException) {
        Devices()
    }
}

class Selection(context: Context) {
    private val saved = context.getSharedPreferences("relay", Context.MODE_PRIVATE)
    val address get() = saved.getString("address", null)
    var manual: Output? = null
        private set
    var mode: Int
        get() = saved.getInt("mode", if (saved.getBoolean("classroom", false)) 1 else 0)
            .takeIf(::isLiveMode) ?: 0
        set(value) {
            require(isLiveMode(value))
            saved.edit().putInt("mode", value).apply()
        }

    fun select(address: String?, route: Output? = null) {
        saved.edit().putString("address", address).apply()
        manual = route?.copy(manual = true)
    }

    fun resolve(devices: Devices): Output? {
        manual = manual?.let { previous ->
            devices.outputs.singleOrNull { it.samePort(previous) }?.copy(manual = true)
        }
        return manual ?: devices.match(address)
    }
}
