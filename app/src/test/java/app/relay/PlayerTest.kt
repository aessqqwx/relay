package app.relay

import app.relay.practice.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import org.junit.Assert.*
import org.junit.Test

class PlayerTest {
    @Test fun sentenceOptionRespectsBlankVerses() {
        val shared = "Привет! Как дела?\n\nТри. Четыре."
        assertEquals("Привет!\nКак дела?\n\nТри.\nЧетыре.", sentenceLines(shared))
        assertEquals(2, userLines(shared).size)
    }

    @Test fun steppingCancelsAndClosesBeforeStartingNewLine() = runBlocking {
        withTimeout(3_000) {
            val movements = Channel<Int>(Channel.CONFLATED)
            val hits = Channel<Int>(1)
            var released = 0
            val player = launch {
                playWithSteps(0, 1, movements, play = { line ->
                    try {
                        hits.send(line)
                        awaitCancellation()
                    } finally {
                        withContext(NonCancellable) {
                            delay(10)
                            released++
                        }
                    }
                }, awaitReplay = { error("Interrupted before waiting") })
            }
            assertEquals(0, hits.receive())
            movements.send(-1)
            assertEquals(0, hits.receive())
            assertEquals(1, released)
            movements.send(1)
            assertEquals(1, hits.receive())
            assertEquals(2, released)
            movements.send(1)
            player.join()
            assertEquals(3, released)
        }
    }

    @Test fun skipWhileWaitingAndStopReleaseWaiter() = runBlocking {
        withTimeout(3_000) {
            val movements = Channel<Int>(Channel.CONFLATED)
            val played = Channel<Int>(1)
            var closed = 0
            val player = launch {
                playWithSteps(1, 2, movements, play = { played.send(it) }, awaitReplay = {
                    try { awaitCancellation() } finally { closed++ }
                })
            }
            assertEquals(1, played.receive())
            movements.send(-1)
            assertEquals(0, played.receive())
            assertEquals(1, closed)
            player.cancelAndJoin()
            assertEquals(2, closed)
        }
    }
}
