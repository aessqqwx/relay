package app.relay

import app.relay.practice.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream

class LibraryTest {
    private fun roundTrip(item: LibraryItem, parts: List<Fragment>) {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { it.writeDocument(item, parts) }
        DataInputStream(ByteArrayInputStream(bytes.toByteArray())).use {
            assertEquals(item, it.readHeader(item.id))
            assertEquals(parts, it.readLines(item))
        }
    }

    @Test fun restoredPackageKeepsPositionStanzasAndCuts() {
        val lines = listOf(Fragment("Название", 100, 1450), Fragment("Строка", 1500, 3300, true))
        roundTrip(LibraryItem("id", "Мой материал", "content://test/song", 4000, 2, 1), lines)
    }

    @Test fun longCyrillicLineExceedsModifiedUtfLimit() {
        roundTrip(LibraryItem("id", "Текст", null, 0, 1, 0), listOf(Fragment("я".repeat(MAX_TEXT))))
    }

    @Test fun recorderWithoutSourceAndWrongBoundariesAreRejected() {
        val item = LibraryItem("id", "Запись", null, 4000, 2, 1)
        val lines = listOf(Fragment("Раз", 0, 1100), Fragment("Два", 1100, 4000))
        assertThrows(IllegalArgumentException::class.java) { item.checkLines(lines) }
        val audio = item.copy(source = "content://test/file")
        assertThrows(IllegalArgumentException::class.java) { audio.copy(duration = 3000).checkLines(lines) }
        assertThrows(IllegalArgumentException::class.java) { audio.checkLines(lines.reversed()) }
    }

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
