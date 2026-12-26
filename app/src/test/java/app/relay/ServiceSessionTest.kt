package app.relay

import app.relay.audio.Meter
import app.relay.bluetooth.Devices
import app.relay.bluetooth.Output
import app.relay.session.Phase
import app.relay.session.RECONNECT_MS
import app.relay.session.SessionController
import org.junit.Assert.*
import org.junit.Test

class ServiceSessionTest {
    private var time = 600L
    private val session = SessionController { time }
    private val pods = Output(9, "Pods", "AB:CD", true)
    private fun devices(vararg outputs: Output) = Devices(true, outputs = outputs.toList())

    private fun begin(target: Output = pods) {
        assertTrue(session.start(target))
        session.running(session.generation, time)
    }

    @Test fun stopBeforeServiceStartStillWaitsForReleaseAndRejectsLateCommands() {
        session.start(pods)
        val command = session.sessionId
        val attempt = session.generation
        session.stopping()
        assertTrue(session.owns(command))
        assertFalse(session.confirmsStart(devices(pods)))
        assertFalse(session.start(pods))
        assertFalse(session.reservePractice())
        session.running(attempt, time)
        assertEquals(Phase.Stopping, session.current.phase)
        session.finish()
        assertFalse(session.owns(command))
        assertTrue(session.start(pods))
        assertFalse(session.owns(command))
        session.running(attempt, time)
        assertEquals(Phase.Starting, session.current.phase)
    }

    @Test fun staleDeviceListCannotAuthorizeARecycledIdOrAmbiguousAddress() {
        session.start(pods)
        assertTrue(session.confirmsStart(devices(pods.copy(name = "Renamed", address = "ab:cd"))))
        assertFalse(session.confirmsStart(devices(pods.copy(address = "CD:EF"))))
        assertFalse(session.confirmsStart(devices(pods.copy(a2dp = false))))
        assertFalse(session.confirmsStart(devices(pods.copy(id = 10))))
        assertFalse(session.confirmsStart(devices(pods, pods.copy(id = 10))))
        assertFalse(session.confirmsStart(devices()))
    }

    @Test fun manualAddressAllowsInitialPortOnly() {
        val manual = pods.copy(manual = true)
        session.start(manual)
        assertTrue(session.confirmsStart(devices(pods, pods.copy(id = 10))))
        session.running(session.generation, time)
        assertNull(session.reconnectAddress)
        session.waitForHeadset()
        assertNull(session.reconnectTarget(devices(pods), portReturned = true))
        assertFalse(session.resume(pods))
    }

    @Test fun reusedPortRequiresAndroidToReportItsReturn() {
        begin()
        val attempt = session.generation
        val command = session.sessionId
        session.waitForHeadset()
        assertNull(session.reconnectTarget(devices(pods), portReturned = false))
        val returned = session.reconnectTarget(devices(pods), portReturned = true)
        assertEquals(pods, returned)
        assertTrue(session.resume(requireNotNull(returned)))
        assertTrue(session.owns(command))
        session.running(session.generation, time)
        session.update(attempt, Meter(123, 1, 0, 100))
        assertNull(session.current.meter)
        session.stopping()
        assertFalse(session.resume(pods))
    }

    @Test fun expirationIsCheckedEvenBeforeTheHandlerWakesUp() {
        begin()
        session.waitForHeadset()
        val fresh = pods.copy(id = 17)
        time += RECONNECT_MS - 1
        assertEquals(fresh, session.reconnectTarget(devices(fresh), portReturned = false))
        time++
        assertTrue(session.reconnectExpired())
        assertNull(session.reconnectTarget(devices(fresh), portReturned = true))
        assertFalse(session.resume(fresh))
    }

    @Test fun revokedPermissionDuringReconnectInvalidatesTheSession() {
        begin()
        val command = session.sessionId
        session.waitForHeadset()
        session.stopping()
        session.finish(R.string.permission_error)
        assertFalse(session.owns(command))
        assertNull(session.reconnectTarget(devices(pods), portReturned = true))
        assertEquals(Phase.Failed, session.current.phase)
        assertEquals(R.string.permission_error, session.current.error)
        assertTrue(session.reservePractice())
    }

    @Test fun muteDropsPendingAudioAndResumeRechecksPort() {
        begin()
        val old = session.generation
        val oldSession = session.sessionId
        session.update(old, Meter(128, 0, 0, 70))
        assertTrue(session.mute(true))
        assertTrue(session.current.muted)
        assertEquals(time, session.current.startedAt)
        assertFalse(session.mute(true))
        assertFalse(session.reservePractice())
        assertNull(session.current.meter)
        session.update(old, Meter(255, 0, 0, 70))
        assertNull(session.current.meter)
        session.waitForHeadset()
        assertTrue(session.current.muted)
        assertEquals(Phase.Running, session.current.phase)
        assertTrue(session.mute(false))
        assertTrue(session.owns(oldSession))
        assertFalse(session.current.muted)
        assertEquals(Phase.Starting, session.current.phase)
        session.running(old, 99)
        assertEquals(Phase.Starting, session.current.phase)
        assertFalse(session.confirmsStart(devices(pods.copy(id = 33))))
        assertTrue(session.confirmsStart(devices(pods)))
        session.running(session.generation, 100)
        assertEquals(Phase.Running, session.current.phase)
    }

    @Test fun liveModesSurviveMuteAndReconnectAndExcludeRecorder() {
        assertFalse(session.start(pods, 2))
        assertTrue(session.start(pods, 3))
        session.running(session.generation, time)
        assertFalse(session.configure(2))
        assertEquals(3, session.current.mode)
        session.mute(true)
        assertTrue(session.configure(1))
        assertTrue(session.mute(false))
        session.running(session.generation, time)
        assertEquals(1, session.current.mode)
        session.waitForHeadset()
        assertEquals(1, session.current.mode)
        assertTrue(session.configure(3))
        assertTrue(session.resume(pods.copy(id = 111)))
        assertEquals(3, session.current.mode)
        assertFalse(session.mute(true))
    }

    @Test fun stopWhileMutedNeverReopensMic() {
        begin()
        session.mute(true)
        val token = session.generation
        session.stopping()
        assertFalse(session.mute(false))
        assertFalse(session.configure(3))
        assertFalse(session.start(pods))
        session.finish()
        assertFalse(session.mute(false))
        begin()
        assertFalse(session.current.muted)
        session.update(token, Meter(255, 0, 0, 70))
        assertNull(session.current.meter)
    }
}
