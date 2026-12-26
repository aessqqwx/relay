package app.relay

import app.relay.audio.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class LoopbackTest {
    @Test fun delayedSweep() {
        val ref = sweep()
        val recording = ShortArray(RATE / 2) { Random(it).nextInt(-20,21).toShort() }
        assertNull(detectDelay(recording,ref))
        ref.copyInto(recording, RATE / 5 + 2)
        assertEquals(200,detectDelay(recording,ref))
        ref.copyInto(recording, RATE / 3)
        assertNull(detectDelay(recording,ref))
    }
}
