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
    for (line in text.lineSequence()) {
        if (line.isBlank()) {
            stanza = result.isNotEmpty()
            continue
        }
        val sentences = line.trim().split(sentenceBoundary)
        for (sentence in sentences) {
            var start = 0
            while (start < sentence.length) {
                val window = sentence.substring(start, minOf(start + 110, sentence.length))
                val punctuation = window.indexOfLast { it in ",;:—" }
                val split = when {
                    start + window.length == sentence.length -> window.length
                    punctuation > 30 -> punctuation + 1
                    window.lastIndexOf(' ') > 0 -> window.lastIndexOf(' ')
                    window.last().isHighSurrogate() -> 109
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

fun byPauses(samples: ShortArray): List<Fragment> {
    val total = samples.size / SAMPLES_PER_MS
    require(total > 0)
    val chunks = mutableListOf<Fragment>()
    var start = 0
    var silence = 0
    var heard = false
    for (ms in 0 until total) {
        val offset = ms * SAMPLES_PER_MS
        var peak = 0
        for (i in offset until offset + SAMPLES_PER_MS) peak = max(peak, abs(samples[i].toInt()))
        if (peak < 420) {
            silence++
        } else {
            if (heard && silence >= 420 && ms - start > 750) {
                chunks.add(Fragment("", start, ms - silence + 150))
                start = ms - 120
            }
            heard = true
            silence = 0
        }
    }
    // Avoid waiting through a long silent tail before the last answer.
    val end = if (heard && silence >= 420) total - silence + 150 else total
    return chunks + Fragment("", start, end)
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
