package app.relay

import app.relay.practice.Fragment
import app.relay.practice.MAX_TEXT
import app.relay.practice.readLegacyText
import org.junit.Assert.*
import org.junit.Test
import java.io.*

class LegacyTextsTest {
    // Fixture matches the binary format written by Relay 1.5/1.6.
    private fun document(vararg lines: Fragment, audio: Boolean = false): ByteArray {
        val buffer = ByteArrayOutputStream()
        DataOutputStream(buffer).use { out ->
            out.writeUTF("Стих")
            out.writeUTF(if (audio) "content://test/song" else "")
            out.writeInt(if (audio) 4000 else 0)
            out.writeInt(lines.size)
            out.writeInt(lines.lastIndex)
            for (line in lines) {
                out.writeInt(line.start)
                out.writeInt(line.end)
                out.writeBoolean(line.newStanza)
                val bytes = line.text.toByteArray()
                out.writeInt(bytes.size)
                out.write(bytes)
            }
        }
        return buffer.toByteArray()
    }

    private fun read(bytes: ByteArray) = DataInputStream(bytes.inputStream()).use { it.readLegacyText() }

    @Test fun exportPreservesStanzasWithoutAudioMetadata() {
        val bytes = document(Fragment("Раз", 0, 1000), Fragment("Два", 1000, 1500),
            Fragment("Три", 1500, 3300, true), audio = true)
        assertEquals("Стих\n\nРаз\nДва\n\nТри", read(bytes))
        assertNull(read(document(Fragment("", 0, 4000), audio = true)))
    }

    @Test fun longCyrillicLineExceedsModifiedUtfLimit() {
        val text = "я".repeat(MAX_TEXT)
        assertEquals("Стих\n\n$text", read(document(Fragment(text))))
    }

    @Test fun rejectsTruncationOversizeAndInvalidCuts() {
        val bytes = document(Fragment("текст"))
        assertThrows(EOFException::class.java) { read(bytes.copyOf(bytes.size - 1)) }
        assertThrows(IllegalArgumentException::class.java) {
            read(document(Fragment("я".repeat(MAX_TEXT * 2 + 1))))
        }
        assertThrows(IllegalArgumentException::class.java) { read(document(Fragment("Раз", 0, 200))) }
        assertThrows(IllegalArgumentException::class.java) {
            read(document(Fragment("Раз", 0, 200), Fragment("Два", 100, 400), audio = true))
        }
        assertThrows(IllegalArgumentException::class.java) {
            read(document(Fragment("Раз", 0, 4001), audio = true))
        }
    }
}
