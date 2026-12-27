package app.relay.practice

import android.util.AtomicFile
import java.io.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import kotlinx.coroutines.Dispatchers

// Only metadata changes when the user moves a boundary. The original PCM is immutable.
internal data class MaterialInfo(
    val id: String, val title: String, val duration: Int, val count: Int,
    val index: Int, val position: Int, val recorded: Boolean, val resumeMs: Int = 0,
)
internal data class Material(val info: MaterialInfo, val parts: List<Fragment>)

internal fun displayTitle(file: String): String =
    file.substringAfterLast('/').trim().replace(Regex("""(?i)\.(mp3|m4a|aac|ogg|flac|wav|opus|mp4|amr|webm|txt)$"""), "")
        .replace(Regex("""\s+"""), " ").trim().take(120)

internal class MaterialStore(private val dir: File) {
    companion object {
        // Serialize revisions across Activity recreation, including delete and undo.
        val io = Dispatchers.IO.limitedParallelism(1)
        private const val VERSION = 1
    }
    private fun path(id: String, suffix: String): File {
        require(UUID.fromString(id).toString() == id)
        return File(dir, "$id.$suffix")
    }
    private fun atomic(file: File, write: (DataOutputStream) -> Unit) {
        check(dir.isDirectory || dir.mkdirs())
        val target = AtomicFile(file)
        val out = target.startWrite()
        try {
            val stream = DataOutputStream(out.buffered())
            write(stream)
            stream.flush()
            target.finishWrite(out)
        } catch (e: Throwable) {
            target.failWrite(out)
            throw e
        }
    }

    private fun header(s: DataInputStream): MaterialInfo = with(s) {
        require(readInt() == VERSION)
        val info = MaterialInfo(readUTF(), readUTF(), readInt(), readInt(), readInt(), readInt(), readBoolean(), readInt())
        require(info.duration in 0..600000 && info.count in 1..maxOf(MAX_TEXT, info.duration))
        require(info.index in 0 until info.count && info.position in 0..info.duration)
        info
    }

    fun list(): List<MaterialInfo> = dir.listFiles().orEmpty().filter { it.extension == "meta" }
        .sortedByDescending { it.lastModified() }.mapNotNull { file ->
            runCatching {
                val info = AtomicFile(file).openRead().use { header(DataInputStream(it.buffered())) }
                require(path(info.id, "meta") == file)
                info
            }.getOrNull()
        }

    fun write(doc: Material, audio: ShortArray? = null) {
        val info = doc.info
        require(doc.parts.size == info.count && info.index in doc.parts.indices)
        val pcm = path(info.id,"pcm")
        if (audio != null) {
            require(!pcm.exists() && audio.size / SAMPLES_PER_MS == info.duration && info.duration > 0)
            atomic(pcm) { out ->
                val buffer = ByteBuffer.allocate(32768).order(ByteOrder.LITTLE_ENDIAN)
                val shorts = buffer.asShortBuffer()
                var i = 0
                while (i < audio.size) {
                    val n = minOf(audio.size - i, shorts.capacity())
                    shorts.clear()
                    shorts.put(audio, i, n)
                    out.write(buffer.array(), 0, n * 2)
                    i += n
                }
            }
        }
        try {
            require(info.duration == 0 || pcm.isFile)
            atomic(path(info.id, "meta")) { out ->
                with(out) {
                    writeInt(VERSION)
                    writeUTF(info.id)
                    writeUTF(info.title)
                    writeInt(info.duration)
                    writeInt(info.count)
                    writeInt(info.index)
                    writeInt(info.position)
                    writeBoolean(info.recorded)
                    writeInt(info.resumeMs)
                    doc.parts.forEach { part ->
                        writeInt(part.start)
                        writeInt(part.end)
                        writeBoolean(part.newStanza)
                        writeInt(part.pause)
                        val bytes = part.text.toByteArray()
                        writeInt(bytes.size)
                        write(bytes)
                    }
                }
            }
        } catch (e: Throwable) {
            if (audio != null) pcm.delete()
            throw e
        }
    }

    fun read(id: String): Material {
        val file = AtomicFile(path(id,"meta"))
        return DataInputStream(file.openRead().buffered()).use { s ->
            val info = header(s)
            require(info.id == id)
            var previous = 0
            val parts = List(info.count) {
                val start = s.readInt()
                val end = s.readInt()
                val stanza = s.readBoolean()
                val pause = s.readInt()
                val size = s.readInt()
                require(size in 0..MAX_TEXT * 4 && pause in MATCH_LENGTH..3600)
                if (info.duration > 0) require(start >= previous && start < end && end <= info.duration)
                else require(start == 0 && end == 0 && size > 0)
                previous = end
                Fragment(ByteArray(size).also(s::readFully).decodeToString(throwOnInvalidSequence = true),
                    start, end, stanza, pause)
            }
            Material(info,parts)
        }
    }

    fun audio(info: MaterialInfo): ShortArray? {
        if (info.duration == 0) return null
        val file = path(info.id, "pcm")
        require(file.length() / (2 * SAMPLES_PER_MS) == info.duration.toLong())
        val samples = ShortArray((file.length()/2).toInt())
        DataInputStream(file.inputStream().buffered()).use { input ->
            val buffer = ByteBuffer.allocate(32768).order(ByteOrder.LITTLE_ENDIAN)
            val shorts = buffer.asShortBuffer()
            var i = 0
            while (i < samples.size) {
                val n = minOf(samples.size - i, shorts.capacity())
                input.readFully(buffer.array(), 0, n * 2)
                shorts.clear()
                shorts.get(samples, i, n)
                i += n
            }
        }
        return samples
    }

    fun rename(id: String, title: String) {
        val doc = read(id)
        write(doc.copy(info = doc.info.copy(title = title)))
    }

    fun hide(id: String) { check(path(id, "meta").renameTo(path(id, "trash"))) }
    fun restore(id: String) { check(path(id, "trash").renameTo(path(id, "meta"))) }
    fun purge(id: String) {
        if (path(id,"trash").isFile) {
            val pcm = path(id, "pcm")
            check(!pcm.exists() || pcm.delete())
            check(path(id,"trash").delete())
        }
    }
    fun cleanTrash() {
        dir.listFiles().orEmpty().filter { it.extension == "trash" }.forEach { purge(it.nameWithoutExtension) }
    }
}
