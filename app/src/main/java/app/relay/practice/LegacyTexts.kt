package app.relay.practice

import android.content.Context
import android.content.Intent
import android.util.AtomicFile
import java.io.DataInputStream
import java.io.File
import java.io.Writer
import java.nio.ByteBuffer

// The v1 header used modified UTF, but each line used an explicit UTF-8 byte count.
// Only the text and stanza breaks are needed. Never open the original audio.
internal fun DataInputStream.readLegacyText(onSource: (String) -> Unit = {}): String? {
    val name = readUTF()
    require(name.isNotBlank() && name.length <= 100)
    val source = readUTF()
    val duration = readInt()
    val count = readInt()
    require(count in 1..MAX_TEXT * 2 && readInt() in 0 until count)
    if (source.isNotEmpty()) {
        require(source.startsWith("content://") && duration > 0)
        onSource(source)
    } else require(duration == 0)

    val text = StringBuilder()
    var cursor = 0
    var remaining = MAX_TEXT * 2
    val decoder = Charsets.UTF_8.newDecoder()
    repeat(count) {
        val start = readInt()
        val end = readInt()
        if (source.isEmpty()) require(start == 0 && end == 0)
        else require(cursor <= start && start < end && end <= duration)
        cursor = end
        val stanza = readBoolean()
        val length = readInt()
        require(length in 0..remaining * 4)
        val bytes = ByteArray(length)
        readFully(bytes)
        val line = decoder.decode(ByteBuffer.wrap(bytes)).toString()
        remaining -= line.length
        require(remaining >= 0)
        if (line.isNotBlank()) {
            if (text.isNotEmpty()) text.append(if (stanza) "\n\n" else "\n")
            text.append(line)
        } else require(source.isNotEmpty())
    }
    return if (text.isEmpty()) null else "$name\n\n$text"
}

internal data class TextScan(val found: Int, val failed: Int)

// Run on IO. Read one document at a time even when the collection exceeds the JSON size limit.
internal fun scanLegacyTexts(context: Context, writer: Writer? = null): TextScan {
    val dir = File(context.noBackupFilesDir, "library-v1")
    if (!dir.exists()) return TextScan(0, 0)
    val paths = dir.listFiles() ?: return TextScan(0, 1)
    val sources = mutableSetOf<String>()
    var found = 0
    var failed = 0
    paths.map { it.name.removeSuffix(".bak") }.distinct().filter { it.endsWith(".relay") }
        .sorted().forEach { path ->
            val text = try {
                AtomicFile(File(dir, path)).openRead().buffered().let(::DataInputStream).use { input ->
                    input.readLegacyText { sources.add(it) }
                }
            } catch (_: Exception) {
                failed++
                return@forEach
            }
            if (text != null) {
                if (found > 0) writer?.write("\n\n———\n\n")
                writer?.write(text)
                found++
            }
        }
    if (writer == null && sources.isNotEmpty()) {
        // The removed feature was the sole owner of these persistent audio grants.
        val resolver = context.contentResolver
        resolver.persistedUriPermissions.filter { it.isReadPermission && it.uri.toString() in sources }.forEach {
            try {
                resolver.releasePersistableUriPermission(it.uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: SecurityException) { /* Already revoked. */ }
        }
    }
    return TextScan(found, failed)
}
