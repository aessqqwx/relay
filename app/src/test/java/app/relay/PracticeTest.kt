package app.relay

import app.relay.audio.AudioFault
import app.relay.practice.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import org.junit.Assert.*
import org.junit.Test
import java.nio.charset.MalformedInputException

class PracticeTest {
    @Test fun singleRecordingPlaysTheTrimAndSeeksRelativeToIt() {
        val trimmed = trimLine(listOf(Fragment("",0,60000)),0,3250,15250,60000)
        val window = playbackWindow(trimmed,60000)
        assertEquals(PlaybackWindow(3250,15250),window)
        assertEquals(12000,window.duration)
        assertEquals(0,window.seek(2500,-10000))
        assertEquals(11900,window.seek(2500,10000))
        assertEquals(0,PlaybackWindow(99,101).seek(0,10000))
        assertEquals(PlaybackWindow(0,60000),playbackWindow(splitPart(trimmed.single(),9000),60000))
        assertEquals(PlaybackWindow(0,60000),playbackWindow(listOf(Fragment("Строка",400,950)),60000))
    }

    @Test fun verseSeparatorsAndContinuousPhrases() {
        val lines = listOf("Одна строка", "Ещё одна", "Третья строка", "Четвёртая")
        assertEquals(lines, userLines(lines.joinToString("\u2028")).map { it.text })
        val plain = "длинная строка без знаков ".repeat(9).trim()
        val parts = userLines(plain)
        assertEquals(1,parts.size)
        assertEquals(plain, parts.joinToString(" ") { it.text })
    }

    @Test fun manualBreaksPreserveAudioRange() {
        val lines = markedLines(Fragment("", 310, 2810, true), "раз\nдва\n\nтри")
        assertEquals(3, lines.size)
        assertEquals(310, lines.first().start)
        assertEquals(2810, lines.last().end)
        assertTrue(lines.zipWithNext().all { (a, b) -> a.end == b.start })
        assertTrue(lines.first().newStanza)
        assertTrue(markedLines(Fragment("", 1, 2), "а\nб").isEmpty())
    }

    @Test fun titleNeverDisappearsAndLinesAreExplicit() {
        val lines = userLines("Заголовок\nСтрока. Не делить!\nКонец", 9000)
        assertEquals(3,lines.size)
        assertEquals("Заголовок",lines.first().text)
        assertEquals("Строка. Не делить!",lines[1].text)
    }

    @Test fun recordingWaitsAfterEachLine() = runBlocking {
        val lines = userLines("Первая\nВторая",4000)
        assertEquals(4000, lines.last().end)
        val played = mutableListOf<Int>()
        val actions = Channel<Boolean>()
        val player = launch(start = CoroutineStart.UNDISPATCHED) {
            playSequence(0, lines.lastIndex, { played.add(it) }) {
                awaitReply(actions, false, {}) { error("manual mode") }
            }
        }
        assertEquals(listOf(0), played)
        actions.send(true)
        yield()
        assertEquals(listOf(0, 0), played)
        actions.send(false)
        yield()
        assertEquals(listOf(0, 0, 1), played)
        assertTrue(player.isActive)
        actions.send(false)
        player.join()
    }

    @Test fun overviewKeepsSilentSectionsAndFullScalePeaks() {
        val recording = shortArrayOf(Short.MIN_VALUE, 0, 0, 0, 8192, 0)
        assertArrayEquals(floatArrayOf(1f, 0f, 0.5f), recordingPeaks(recording, 3), 0.001f)
        assertEquals(6, recordingPeaks(recording).size)
    }

    @Test fun noMicPermissionLeavesReplayAndNextAvailable() = runBlocking {
        withTimeout(3_000) {
            for (replay in listOf(true, false)) {
                val commands = Channel<Boolean>(1)
                val result = awaitReply(commands, false, manual = { commands.trySend(replay) }) {
                    throw AssertionError("Microphone opened without permission")
                }
                assertEquals(replay, result)
            }
        }
    }

    @Test fun timeoutAndRecordingErrorDoNotAdvance() = runBlocking {
        withTimeout(3_000) {
            for (recordingFailed in listOf(true, false)) {
                val commands = Channel<Boolean>(1)
                val manual = CompletableDeferred<Unit>()
                val answer = async {
                    awaitReply(commands, true, manual = { manual.complete(Unit) }) {
                        if (recordingFailed) throw SecurityException()
                        false
                    }
                }
                manual.await()
                assertFalse(answer.isCompleted)
                commands.send(true)
                assertTrue(answer.await())
            }
        }
    }

    @Test fun nextReplayAndStopWaitForMicRelease() = runBlocking {
        withTimeout(3_000) {
            for (command in listOf(true, false, null)) {
                val commands = Channel<Boolean>(1)
                val opened = CompletableDeferred<Unit>()
                val closed = CompletableDeferred<Unit>()
                val answer = async {
                    awaitReply(commands, true, manual = { error("Unexpected fallback") }) {
                        opened.complete(Unit)
                        try {
                            awaitCancellation()
                        } finally {
                            closed.complete(Unit)
                        }
                    }
                }
                opened.await()
                if (command == null) {
                    answer.cancelAndJoin()
                    assertTrue(answer.isCancelled)
                } else {
                    commands.send(command)
                    assertEquals(command, answer.await())
                }
                assertTrue(closed.isCompleted)
            }
        }
    }

    @Test fun endOfSpeechAdvancesWithoutACommand() = runBlocking {
        withTimeout(3_000) {
            assertFalse(awaitReply(Channel(1), true, manual = { error("Unexpected fallback") }) { true })
        }
    }

    @Test fun blankLinesMarkStanzasWithoutAddingEmptyAudio() {
        val poem = userLines("  \nПервая строка\r\nВторая строка\n \n\nТретья строка. Дальше?\n")
        assertEquals(listOf(false, false, true), poem.map { it.newStanza })
        assertTrue(poem.none { it.text.isBlank() })
        assertEquals(listOf(true, false), splitPart(poem[2], 6).map { it.newStanza })
        val line = "а".repeat(109) + "📖" + "я".repeat(100)
        assertEquals(line, userLines(line).joinToString("") { it.text })
        assertTrue(userLines(line).none { it.text.last().isHighSurrogate() })
    }

    @Test fun readTextAcceptsBomAndRejectsOversizeOrBrokenFiles() {
        val text = "А".repeat(MAX_TEXT)
        assertEquals(text, readExerciseText(("\uFEFF" + text).byteInputStream()))
        assertThrows(AudioFault::class.java) { readExerciseText((text + "Б").byteInputStream()) }
        assertThrows(MalformedInputException::class.java) {
            readExerciseText(byteArrayOf(0xc3.toByte(), 0x28).inputStream())
        }
    }
}
