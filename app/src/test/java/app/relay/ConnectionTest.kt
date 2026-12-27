package app.relay

import app.relay.bluetooth.Devices
import app.relay.bluetooth.Output
import app.relay.bluetooth.Paired
import app.relay.ui.*
import org.junit.Assert.*
import org.junit.Test

class ConnectionTest {
    private val route = Output(4, "Наушники", "AA:BB", a2dp = true)
    private val connected = Devices(true, listOf(Paired("Наушники","aa:bb")), listOf(route))

    @Test fun prerequisitesAreSpecificToTheAction() {
        val none = AccessState(false, false, false, true)
        AccessPurpose.entries.forEach { assertEquals(PermissionStep.Bluetooth, none.next(it)) }
        val bluetooth = none.copy(bluetooth = true)
        assertNull(bluetooth.next(AccessPurpose.Devices))
        assertEquals(PermissionStep.Microphone, bluetooth.next(AccessPurpose.Live))
        val recording = bluetooth.copy(microphone = true)
        assertNull(recording.next(AccessPurpose.Measurement))
        assertEquals(PermissionStep.Notification, recording.next(AccessPurpose.Welcome))
        assertEquals(PermissionStep.Settings, recording.copy(canAskForNotifications = false).next(AccessPurpose.Live))
        AccessPurpose.entries.forEach { assertNull(recording.copy(notices = true).next(it)) }
    }

    @Test fun transferIsNeverOfferedUntilReady() {
        val ready = AccessState(true, true, true, true)
        fun step(access: AccessState) = homeStep(app.relay.session.SessionState(), false, false,
            access.bluetooth, connected, access.next(AccessPurpose.Live) != null, route)
        assertEquals(HomeStep.BluetoothAccess, step(ready.copy(bluetooth = false)))
        assertEquals(HomeStep.Permissions, step(ready.copy(microphone = false)))
        assertEquals(HomeStep.Permissions, step(ready.copy(notices = false)))
        assertEquals(HomeStep.Ready, step(ready))
    }

    @Test fun duplicateDeviceRowsUseAddressesAndNeverGuessFromTheName() {
        val another = Paired(route.name, "CC:DD")
        assertTrue(connected.disconnected.isEmpty())
        val pair = connected.copy(paired = connected.paired + another)
        assertEquals(listOf(another), pair.disconnected)
        assertEquals(pair.paired, pair.copy(outputs = listOf(route.copy(address = null))).disconnected)
        assertEquals(pair.paired, pair.copy(outputs = emptyList()).disconnected)
    }
}
