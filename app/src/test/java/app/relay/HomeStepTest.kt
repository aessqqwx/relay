package app.relay

import app.relay.bluetooth.Devices
import app.relay.bluetooth.Output
import app.relay.session.Phase
import app.relay.session.SessionState
import app.relay.ui.*
import org.junit.Assert.*
import org.junit.Test

class HomeStepTest {
    private val headphones = Output(1, "Наушники", "00:11", true)
    private val connected = Devices(true, outputs = listOf(headphones))

    @Test fun oldNavigationAndLiveOnlyFallbackToHome() {
        for (page in listOf(null, "Library", "FuturePage", "Back")) assertEquals(Page.Home, restorePage(page))
        assertEquals(Page.Practice, restorePage("Practice", true))
        assertEquals(Page.Home, restorePage("Practice", false))
        assertEquals(Page.Home, restorePage("Voice", false))
        assertEquals(Page.Utilities, restorePage("Utilities", false))
        val expected = if (BuildConfig.PRACTICE) listOf(Page.Home, Page.Practice, Page.Utilities)
            else listOf(Page.Home, Page.Utilities)
        assertEquals(expected, tabs)
    }

    @Test fun setupPrioritizesBluetoothThenPermissionsThenExplicitSelection() {
        val idle = SessionState()
        assertEquals(HomeStep.BluetoothAccess, homeStep(idle, false, false, false, Devices(), true, null))
        assertEquals(HomeStep.EnableBluetooth, homeStep(idle, false, false, true, Devices(), true, null))
        assertEquals(HomeStep.Permissions, homeStep(idle, false, false, true, connected, true, headphones))
        assertEquals(HomeStep.Connect, homeStep(idle, false, false, true, Devices(true), false, null))
        assertEquals(HomeStep.Choose, homeStep(idle, false, false, true, connected, false, null))
        assertEquals(HomeStep.Ready, homeStep(idle, false, false, true, connected, false, headphones))
        assertEquals(HomeStep.Player, homeStep(idle, false, true, true, connected, false, headphones))
        val failed = SessionState(Phase.Failed, error = R.string.audio_error)
        assertEquals(HomeStep.Retry, homeStep(failed, false, false, true, connected, false, headphones))
    }

    @Test fun liveSessionTakesPriorityEvenWhenPermissionsOrHeadphonesDisappear() {
        fun current(phase: Phase, test: Boolean = false, muted: Boolean = false) =
            homeStep(SessionState(phase, muted = muted), test, false, false, Devices(), true, null)
        assertEquals(HomeStep.Starting, current(Phase.Starting))
        assertEquals(HomeStep.Live, current(Phase.Running))
        assertEquals(HomeStep.Paused, current(Phase.Running, muted = true))
        assertEquals(HomeStep.Test, current(Phase.Running, test = true))
        assertEquals(HomeStep.Reconnecting, current(Phase.Reconnecting))
        assertEquals(HomeStep.Stopping, current(Phase.Stopping))
    }
}
