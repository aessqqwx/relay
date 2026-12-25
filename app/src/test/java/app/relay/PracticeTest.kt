package app.relay

import app.relay.audio.AudioFault
import app.relay.practice.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import org.junit.Assert.*
import org.junit.Test
import java.nio.charset.MalformedInputException

class PracticeTest {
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
        val poem = splitText("  \nПервая строка\r\nВторая строка\n \n\nТретья строка. Дальше?\n")
        assertEquals(listOf(false, false, true, false), poem.map { it.newStanza })
        assertTrue(poem.none { it.text.isBlank() })
        assertEquals(listOf(true, false), splitPart(poem[2], 6).map { it.newStanza })
        val line = "а".repeat(109) + "📖" + "я".repeat(100)
        assertEquals(line, splitText(line).joinToString("") { it.text })
        assertTrue(splitText(line).none { it.text.last().isHighSurrogate() })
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
