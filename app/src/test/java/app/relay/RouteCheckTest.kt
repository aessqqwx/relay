package app.relay

import app.relay.audio.ProcessingTimes
import app.relay.bluetooth.Output
import app.relay.bluetooth.publishedAddress
import org.junit.Assert.*
import org.junit.Test

class RouteCheckTest {
    @Test fun reusedPortAndSameLabelAloneCannotConfirmTheRoute() {
        val output = Output(9, "Pods", "AB:12", true)
        assertTrue(output.samePort(output.copy(name = "Other label", address = "ab:12")))
        assertFalse(output.samePort(output.copy(address = "AB:13")))
        assertFalse(output.samePort(output.copy(address = null)))
        assertFalse(output.samePort(output.copy(a2dp = false)))
        assertFalse(output.samePort(output.copy(id = 10)))
        assertNull(publishedAddress("02:00:00:00:00:00"))
        assertNull(publishedAddress("00:00:00:00:00:00"))
        assertNull(publishedAddress(" "))
    }

    @Test fun reportsCompleteWindowsAndResetsBetweenModes() {
        val times = ProcessingTimes()
        repeat(99) { times.record(5000L) }
        assertEquals(0L, times.p95Micros)
        times.reset()
        for (i in 100L downTo 1L) times.record(i)
        assertEquals(95L, times.p95Micros)
        repeat(100) { times.record(1000L) }
        assertEquals(1000L, times.p95Micros)
    }
}
