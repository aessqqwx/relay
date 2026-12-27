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
        assertEquals(NextAction.Permissions, connectionPrompt(Devices(), null, PermissionStep.Bluetooth).action)
        assertEquals(NextAction.Bluetooth, connectionPrompt(Devices(), null, null).action)
        assertEquals(NextAction.Bluetooth, connectionPrompt(Devices(enabled = true), null, null).action)
        assertEquals(NextAction.Select, connectionPrompt(connected, null, null).action)
        for (step in PermissionStep.entries) {
            assertEquals(NextAction.Permissions, connectionPrompt(connected, route, step).action)
        }
        assertEquals(NextAction.Start, connectionPrompt(connected, route, null).action)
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
