package app.relay.practice

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.AtomicFile
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.text.BreakIterator
import java.util.Locale
import java.util.UUID

/** Explicit opt-in for prose. Existing line breaks and blank stanza separators survive. */
internal fun sentenceLines(text: String): String {
    val sentences = BreakIterator.getSentenceInstance(Locale.forLanguageTag("ru"))
    return text.lineSequence().joinToString("\n") { line ->
        sentences.setText(line)
        buildString {
            var start = sentences.first()
            while (true) {
                val end = sentences.next()
                if (end == BreakIterator.DONE) break
                val sentence = line.substring(start, end).trim()
                if (sentence.isNotEmpty()) {
                    if (isNotEmpty()) append('\n')
                    append(sentence)
                }
                start = end
            }
        }
    }
}

internal data class LibraryItem(
    val id: String,
    val name: String,
    val source: String?,
    val duration: Int,
    val size: Int,
    val position: Int
) {
    fun checkLines(lines: List<Fragment>) {
        require(lines.size == size && position in lines.indices)
        require(lines.sumOf { it.text.length.toLong() } <= MAX_TEXT * 2L)
        if (source == null) {
            require(duration == 0 && lines.all { it.text.isNotBlank() && it.start == 0 && it.end == 0 })
        } else {
            require(source.startsWith("content://") && duration > 0)
            var cursor = 0
            lines.forEach { line ->
                require(cursor <= line.start && line.start < line.end && line.end <= duration)
                cursor = line.end
            }
        }
    }
}

// Read the short header for the list. Only the selected document needs its full text in memory.
// Body strings use explicit byte lengths so a long Cyrillic line can exceed writeUTF's 64 KiB.
internal fun DataOutputStream.writeDocument(item: LibraryItem, lines: List<Fragment>) {
    item.checkLines(lines)
    require(item.name.isNotBlank() && item.name.length <= 100 && lines.size <= MAX_TEXT * 2)
    writeUTF(item.name)
    writeUTF(item.source.orEmpty())
    writeInt(item.duration)
    writeInt(item.size)
    writeInt(item.position)
    for (line in lines) {
        writeInt(line.start)
        writeInt(line.end)
        writeBoolean(line.newStanza)
        val bytes = line.text.toByteArray()
        writeInt(bytes.size)
        write(bytes)
    }
}

internal fun DataInputStream.readHeader(id: String): LibraryItem {
    val item = LibraryItem(id, readUTF(), readUTF().ifEmpty { null }, readInt(), readInt(), readInt())
    require(item.size in 1..MAX_TEXT * 2 && item.position in 0 until item.size)
    return item
}

internal fun DataInputStream.readLines(item: LibraryItem): List<Fragment> {
    var remaining = MAX_TEXT * 2 * 4
    return List(item.size) {
        val start = readInt()
        val end = readInt()
        val stanza = readBoolean()
        val count = readInt()
        require(count in 0..remaining)
        remaining -= count
        val bytes = ByteArray(count)
        readFully(bytes)
        Fragment(bytes.toString(Charsets.UTF_8), start, end, stanza)
    }.also(item::checkLines)
}

/** Access from IO only. Never store decoded samples or recorder output. */
internal class Library(private val context: Context) {
    private val dir get() = File(context.noBackupFilesDir, "library-v1")
    private fun file(id: String) = AtomicFile(File(dir, "${UUID.fromString(id)}.relay"))

    @Synchronized
    fun list(): List<LibraryItem> = dir.listFiles().orEmpty()
        .filter { it.extension == "relay" }
        .sortedByDescending { it.lastModified() }
        .mapNotNull { path ->
            runCatching {
                val id = path.nameWithoutExtension
                file(id).openRead().buffered().let(::DataInputStream).use { it.readHeader(id) }
            }.getOrNull()
        }

    @Synchronized
    fun read(item: LibraryItem): List<Fragment> =
        file(item.id).openRead().buffered().let(::DataInputStream).use {
            require(it.readHeader(item.id) == item)
            it.readLines(item)
        }

    @Synchronized
    fun save(item: LibraryItem, lines: List<Fragment>) {
        item.checkLines(lines)
        val document = file(item.id)
        val audio = item.source?.let(Uri::parse)
        val resolver = context.contentResolver
        val read = Intent.FLAG_GRANT_READ_URI_PERMISSION
        val newAccess = audio != null && resolver.persistedUriPermissions.none { it.uri == audio && it.isReadPermission }
        if (newAccess) resolver.takePersistableUriPermission(checkNotNull(audio), read)
        try {
            val stream = document.startWrite()
            try {
                val writer = DataOutputStream(stream.buffered())
                writer.writeDocument(item, lines)
                writer.flush()
                document.finishWrite(stream)
            } catch (error: Exception) {
                document.failWrite(stream)
                throw error
            }
        } catch (error: Exception) {
            if (newAccess) runCatching { resolver.releasePersistableUriPermission(checkNotNull(audio), read) }
            throw error
        }
    }

    @Synchronized
    fun remove(item: LibraryItem) {
        val document = file(item.id)
        document.delete()
        check(!document.baseFile.exists())
        if (item.source != null && list().none { it.source == item.source }) {
            runCatching {
                context.contentResolver.releasePersistableUriPermission(
                    Uri.parse(item.source), Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
        }
    }
}
