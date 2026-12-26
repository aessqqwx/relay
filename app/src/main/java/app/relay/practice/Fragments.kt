package app.relay.practice

import app.relay.R
import app.relay.audio.AudioFault
import java.io.InputStream
import java.io.InputStreamReader
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

const val SAMPLES_PER_MS = 16
const val PRACTICE_RATE = 16000
data class Fragment(val text: String, val start: Int = 0, val end: Int = 0, val newStanza: Boolean = false)

internal const val MAX_TEXT = 50_000
private val sentenceBoundary = Regex("(?<=[.!?…])\\s+")

internal fun readExerciseText(stream: InputStream): String {
    // Fail on malformed UTF-8 rather than turning a corrupted file into spoken replacement symbols.
    val reader = InputStreamReader(stream, Charsets.UTF_8.newDecoder())
    val buffer = CharArray(MAX_TEXT + 2) // allow the UTF-8 BOM and detect overflow
    var used = 0
    while (used < buffer.size) {
        val n = reader.read(buffer, used, buffer.size - used)
        if (n <= 0) break
        used += n
    }
    val text = buffer.concatToString(0, used).removePrefix("\uFEFF")
    if (text.length > MAX_TEXT) throw AudioFault(R.string.too_long)
    require('\u0000' !in text)
    return text
}

fun splitText(text: String): List<Fragment> {
    val result = mutableListOf<Fragment>()
    var stanza = false
    for (line in text.replace('\u2028', '\n').replace('\u2029', '\n').lineSequence()) {
        if (line.isBlank()) {
            stanza = result.isNotEmpty()
            continue
        }
        val sentences = line.trim().split(sentenceBoundary)
        for (sentence in sentences) {
            var start = 0
            while (start < sentence.length) {
                val limit = if (sentence.substring(start, minOf(start + 48, sentence.length)).contains(' ')) 48 else 110
                val window = sentence.substring(start, minOf(start + limit, sentence.length))
                val punctuation = window.indexOfLast { it in ",;:—" }
                val split = when {
                    punctuation >= 15 && window.length >= 34 && punctuation < window.length - 4 -> punctuation + 1
                    start + window.length == sentence.length -> window.length
                    punctuation > 15 -> punctuation + 1
                    window.lastIndexOf(' ') > 0 -> window.lastIndexOf(' ')
                    window.last().isHighSurrogate() -> window.length - 1
                    else -> 110
                }
                val phrase = window.take(split).trim()
                if (phrase.isNotEmpty()) {
                    result.add(Fragment(phrase, newStanza = stanza))
                    stanza = false
                }
                start += split
                while (start < sentence.length && sentence[start].isWhitespace()) start++
            }
        }
    }
    return result
}

fun byPauses(samples: ShortArray, progress: (Int) -> Unit = {}): List<Fragment> {
    val total = samples.size / SAMPLES_PER_MS
    require(total > 0)
    // 10 ms RMS windows tolerate clicks and low-level background audio.
    val levels = IntArray((total + 9) / 10) { frame ->
        val from = frame * 160
        val to = minOf(from + 160, samples.size)
        var energy = 0L
        for (i in from until to) energy += samples[i].toLong() * samples[i]
        if (frame % 600 == 0) progress(frame * 500 / total)
        sqrt(energy.toDouble() / (to - from)).toInt()
    }
    val sorted = levels.sortedArray()
    val noise = sorted[sorted.size / 10]
    val voice = sorted[sorted.size * 9 / 10]
    val threshold = minOf(noise * 2 + 60, voice / 4).coerceAtLeast(45)
    val chunks = mutableListOf<Fragment>()
    var start = 0
    var silence = 0
    var heard = false
    for ((frame, level) in levels.withIndex()) {
        val ms = frame * 10
        if (frame % 600 == 0) progress(50 + frame * 490 / total)
        if (level < threshold) {
            silence += minOf(10, total - ms)
        } else {
            if (heard && silence >= 210 && ms - silence - start >= 450) {
                val pad = minOf(120, silence / 2)
                chunks.add(Fragment("", start, ms - silence + pad))
                start = ms - pad
            }
            heard = true
            silence = 0
        }
    }
    val end = if (heard && silence >= 420) total - silence + 150 else total
    return chunks + Fragment("", start, end)
}

// Manual line breaks override punctuation. Keep the original audio interval intact.
internal fun markedLines(part: Fragment, value: String): List<Fragment> {
    val lines = value.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
    if (lines.isEmpty()) return emptyList()
    val duration = part.end - part.start
    if (duration > 0 && duration < lines.size) return emptyList()
    val length = lines.sumOf { it.length }
    var cursor = part.start
    var chars = 0
    return lines.mapIndexed { i, line ->
        chars += line.length
        val end = if (duration == 0) 0 else
            (part.start + (duration.toLong() * chars / length).toInt())
                .coerceIn(cursor + 1, part.end - (lines.lastIndex - i))
        Fragment(line, cursor, end, i == 0 && part.newStanza).also { cursor = end }
    }
}

// Compact overview for the editor and repeat screen. Indexes refer to the original recording.
internal fun recordingPeaks(samples: ShortArray, bars: Int = 72): FloatArray {
    val count = minOf(bars, samples.size)
    return FloatArray(count) { i ->
        val start = i.toLong() * samples.size / count
        val end = (i + 1L) * samples.size / count
        var peak = 0
        for (j in start.toInt() until end.toInt()) peak = max(peak, abs(samples[j].toInt()))
        sqrt(peak / 32768f)
    }
}

fun splitPart(part: Fragment, at: Int): List<Fragment> {
    val timed = part.end > 0
    val position = if (timed) {
        require(at in (part.start + 1) until part.end)
        part.text.length * ((at - part.start).toFloat() / (part.end - part.start))
    } else at.toFloat()
    val pivot = position.toInt().coerceIn(0, part.text.length)
    val split = if (timed) part.text.indices.filter { part.text[it].isWhitespace() }
        .minByOrNull { abs(it - pivot) } ?: pivot else pivot
    val left = part.copy(text = part.text.take(split).trim(), end = if (timed) at else 0)
    val right = part.copy(text = part.text.drop(split).trim(), start = if (timed) at else 0, newStanza = false)
    require(timed || left.text.isNotEmpty() && right.text.isNotEmpty())
    return listOf(left, right)
}

enum class Answer { Waiting, Speaking, Done, Manual }

class SpeechGate {
    private var floor = 90f
    private var onset = 0
    private var started = -1L
    private var lastSpeech = 0L
    private var recentLoud = 0
    private var reference = 0f

    // One 10 ms block at a time. Only silence following a stable onset can advance.
    fun observe(frame: ShortArray, elapsed: Long, speech: Int = 1000): Answer {
        var energy = 0.0
        for (value in frame) energy += value.toDouble() * value
        val rms = sqrt(energy / frame.size).toFloat()
        if (started < 0) {
            if (elapsed >= 15_000) return Answer.Manual
            // Require a nearby voice peak as well as sustained speech. At a distance
            // the recognizer can classify an entire background conversation as speech.
            if (speech >= 550 && rms >= max(1500f, floor * 3f)) {
                recentLoud = 18
                reference = rms
            } else if (recentLoud > 0) recentLoud--
            if (speech >= 550 && rms > max(300f, floor * 2.4f)) {
                onset = minOf(onset + 1, 12)
            } else {
                onset = max(0, onset - 2)
                if (speech < 350) floor += (rms - floor) * 0.05f
            }
            if (onset < 12 || recentLoud == 0) return Answer.Waiting
            started = elapsed
            lastSpeech = elapsed
        }
        if (elapsed - started >= 30_000) return Answer.Manual
        if (speech >= 300 && rms > maxOf(180f, floor * 1.3f, reference * 0.13f)) {
            reference = max(rms, reference * 0.999f)
            lastSpeech = elapsed
        }
        return if (elapsed - lastSpeech >= 900) Answer.Done else Answer.Speaking
    }
}
