package app.relay

import app.relay.audio.Meter
import app.relay.bluetooth.*
import app.relay.practice.*
import app.relay.session.*
import org.junit.Assert.*
import org.junit.Test

class RelayTest {
    private val first = Output(8, "Pods", "AB:CD", true)
    private val second = Output(9, "Pods", "ED:FA", true)

    @Test fun usesOnlyDefiniteMatch() {
        val catalog = Devices(true, outputs = listOf(first, second))
        assertEquals(second, catalog.match("ed:fa"))
        assertNull(catalog.match(null))
        assertNull(catalog.match("FB:FB"))
        assertNull(catalog.copy(outputs = listOf(first, first.copy(id = 1))).match("AB:CD"))
        assertEquals(first, catalog.copy(outputs = listOf(first, first.copy(id = 12, a2dp = false))).match("AB:CD"))
    }

    @Test fun stopDropsLateCallbacksAndAllowsRestart() {
        val controller = SessionController()
        assertTrue(controller.start(first))
        assertFalse(controller.start(second))
        val old = controller.generation
        controller.running(old, 42L)
        assertEquals(Phase.Running, controller.current.phase)
        controller.stopping()
        controller.stopping()
        controller.finish()
        assertTrue(controller.start(second))
        controller.running(old, 67L)
        controller.update(old, Meter(100, 0, 0, 88))
        assertNull(controller.current.meter)
        assertEquals(Phase.Starting, controller.current.phase)
    }

    @Test fun reconnectAndTimeout() {
        val controller = SessionController()
        controller.start(first)
        controller.running(controller.generation, 1)
        controller.waitForHeadset()
        assertFalse(controller.resume(second))
        assertTrue(controller.resume(first.copy(id = 22)))
        assertFalse(controller.resume(second))
        controller.running(controller.generation, 100)
        controller.waitForHeadset()
        controller.stopping()
        controller.finish(R.string.reconnect_error)
        assertFalse(controller.resume(first))
        assertEquals(R.string.reconnect_error, controller.current.error)
        assertEquals(Phase.Failed, controller.current.phase)
    }

    @Test fun neverResumeAnUnidentifiedPortEvenWhenItsIdReturns() {
        val controller = SessionController()
        val manual = first.copy(address = null)
        controller.start(manual)
        controller.running(controller.generation, 123)
        controller.waitForHeadset()
        assertFalse(controller.resume(manual))
        assertFalse(controller.resume(first))
        assertEquals(Phase.Reconnecting, controller.current.phase)
    }

    @Test fun sessionModesExcludeOneAnother() {
        val controller = SessionController()
        assertTrue(controller.reservePractice())
        assertFalse(controller.start(first))
        controller.releasePractice()
        assertTrue(controller.start(first))
        assertFalse(controller.reservePractice())
        controller.finish(R.string.permission_error)
        assertFalse(controller.current.active)
        assertTrue(controller.start(first))
        controller.finish(R.string.audio_error)
        assertEquals(Phase.Failed, controller.current.phase)
    }

    @Test fun splitKeepsPhrasesAndHonorsManualBoundary() {
        assertEquals(listOf("Строка", "Другая.", "Ещё?"), splitText("Строка\n\nДругая. Ещё?").map { it.text })
        val split = splitPart(Fragment("две части", 100, 900), 300)
        assertEquals(listOf(Fragment("две", 100, 300), Fragment("части", 300, 900)), split)
        assertEquals(2, splitPart(Fragment("раз два"), 3).size)
        assertTrue(splitText("слово ".repeat(100)).all { it.text.length <= 110 })
    }

    @Test fun pausesAndContinuousSound() {
        val audio = ShortArray(PRACTICE_RATE * 3) { if (it / PRACTICE_RATE == 1) 0 else 3000 }
        val chunks = byPauses(audio)
        assertEquals(2, chunks.size)
        assertTrue(chunks.first().end <= chunks.last().start)
        assertEquals(3000, chunks.last().end)
        assertEquals(1, byPauses(ShortArray(16000) { 600 }).size)
    }

    @Test fun quietOrSingleTransientCannotAdvance() {
        val gate = SpeechGate()
        val frame = ShortArray(480)
        repeat(1500) {
            frame.fill(if (it == 50) 2500 else 70)
            assertEquals(Answer.Waiting, gate.observe(frame, it * 10L))
        }
        assertEquals(Answer.Manual, gate.observe(frame, 15_000))
    }

    @Test fun pausesRequireSpeechThenSustainedQuiet() {
        val gate = SpeechGate()
        val frame = ShortArray(480) { 3000 }
        repeat(22) { gate.observe(frame, it * 10L) }
        frame.fill(50)
        assertEquals(Answer.Speaking, gate.observe(frame, 1109))
        assertEquals(Answer.Done, gate.observe(frame, 1110))
    }

    @Test fun continuousNoiseFallsBackToManual() {
        val gate = SpeechGate()
        val frame = ShortArray(480) { 1800 }
        repeat(12) { gate.observe(frame, it * 10L) }
        assertEquals(Answer.Manual, gate.observe(frame, 30_110))
    }

    @Test fun quietBackgroundVoicesAndLoudNonSpeechCannotAdvance() {
        val gate = SpeechGate()
        val frame = ShortArray(480)
        repeat(300) {
            frame.fill(if (it < 150) 850 else 5400)
            val probability = if (it < 150) 940 else 100
            assertEquals(Answer.Waiting, gate.observe(frame, it * 10L, probability))
        }
    }
}
