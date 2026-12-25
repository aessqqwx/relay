package app.relay.session

import app.relay.audio.Meter
import app.relay.bluetooth.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class Phase { Idle, Starting, Running, Reconnecting, Stopping, Failed }

internal const val RECONNECT_MS = 30_000L

data class SessionState(
    val phase: Phase = Phase.Idle,
    val route: Output? = null,
    val error: Int = 0,
    val startedAt: Long = 0,
    val meter: Meter? = null,
) {
    val active get() = phase != Phase.Idle && phase != Phase.Failed
}

// All mutations happen on the main looper. The last snapshot survives service teardown.
class SessionController(private val elapsedMillis: () -> Long = { System.nanoTime() / 1_000_000 }) {
    private val snapshots = MutableStateFlow(SessionState())
    val state = snapshots.asStateFlow()
    val current get() = snapshots.value
    var generation = 0L
        private set
    // Notification Stop stays valid across transport restarts, but never a new user start.
    var sessionId = System.nanoTime()
        private set
    private var waitingSince = 0L
    var practice = false
        private set

    fun reservePractice(): Boolean {
        if (current.active || practice) return false
        practice = true
        return true
    }

    fun releasePractice() { practice = false }

    fun start(route: Output): Boolean {
        if (practice || current.active) return false
        sessionId++
        generation++
        snapshots.value = SessionState(Phase.Starting, route)
        return true
    }

    fun owns(id: Long) = current.active && sessionId == id

    fun confirmsStart(devices: Devices): Boolean {
        val target = current.route ?: return false
        if (current.phase != Phase.Starting) return false
        if (target.manual) return devices.outputs.any { it.samePort(target) }
        return devices.match(target.address)?.samePort(target) == true
    }

    fun running(token: Long, time: Long) {
        if (generation == token && current.phase == Phase.Starting) {
            snapshots.value = current.copy(phase = Phase.Running, startedAt = time)
        }
    }

    fun update(token: Long, meter: Meter) {
        if (generation == token && current.phase == Phase.Running) snapshots.value = current.copy(meter = meter)
    }

    fun waitForHeadset() {
        if (current.phase != Phase.Running) return
        waitingSince = elapsedMillis()
        generation++
        snapshots.value = SessionState(Phase.Reconnecting, current.route)
    }

    val reconnectAddress get() = current.route?.takeUnless { it.manual }?.address?.takeIf { it.isNotBlank() }

    fun reconnectExpired() =
        current.phase == Phase.Reconnecting && elapsedMillis() - waitingSince >= RECONNECT_MS

    fun reconnectTarget(devices: Devices, portReturned: Boolean): Output? {
        if (current.phase != Phase.Reconnecting || reconnectExpired()) return null
        val target = devices.match(reconnectAddress) ?: return null
        // A stale device list can still contain the disconnected port.
        return target.takeIf { portReturned || it.id != current.route?.id }
    }

    fun resume(route: Output): Boolean {
        if (current.phase != Phase.Reconnecting || reconnectExpired() || route.manual) return false
        val address = reconnectAddress ?: return false
        if (!address.equals(route.address, ignoreCase = true)) return false
        generation++
        snapshots.value = SessionState(Phase.Starting, route)
        return true
    }

    fun stopping() {
        if (current.active && current.phase != Phase.Stopping) {
            generation++
            snapshots.value = SessionState(Phase.Stopping)
        }
    }

    fun finish(error: Int = 0) {
        generation++
        snapshots.value = if (error == 0) SessionState() else SessionState(Phase.Failed, error = error)
    }
}
