package app.relay.practice

import java.text.BreakIterator
import java.util.Locale

// The standalone recorder and a file opened without text use the saved trim.
// For line exercises "Слушать целиком" deliberately plays the original.
internal data class PlaybackWindow(val start: Int, val end: Int) {
    val duration get() = end - start
    fun seek(position: Int, delta: Int) = (position + delta).coerceIn(0, (duration - 100).coerceAtLeast(0))
}

internal fun playbackWindow(parts: List<Fragment>, duration: Int): PlaybackWindow {
    val clip = parts.singleOrNull()?.takeIf { it.text.isBlank() && it.start in 0 until it.end && it.end <= duration }
    return if (clip == null) PlaybackWindow(0, duration) else PlaybackWindow(clip.start, clip.end)
}

// Each non-empty user line is an explicit cut. Never infer text or cuts from PCM.
internal fun userLines(source: String, duration: Int = 0): List<Fragment> {
    val result = mutableListOf<Fragment>()
    var stanza = false
    for (line in source.replace('\u2028','\n').replace('\u2029','\n').lineSequence()) {
        if (line.isBlank()) stanza = result.isNotEmpty()
        else {
            result += Fragment(line.trim(), newStanza = stanza)
            stanza = false
        }
    }
    if (duration == 0 || result.isEmpty()) return result
    require(result.size <= duration / 100)
    val weight = result.map { it.text.count(Char::isLetterOrDigit).coerceAtLeast(1) }
    val total = weight.sum()
    val available = duration - 100 * result.size
    var prev = 0
    var used = 0L
    return result.mapIndexed { i, part ->
        used += weight[i]
        val end = 100 * (i + 1) + (used * available / total).toInt()
        part.copy(start = prev, end = end).also { prev = end }
    }
}

internal fun trimLine(parts: List<Fragment>, index: Int, start: Int, end: Int, duration: Int): List<Fragment> {
    val prev = parts.getOrNull(index - 1)
    val next = parts.getOrNull(index + 1)
    require(start >= (prev?.start?.plus(1) ?: 0) && end <= (next?.end?.minus(1) ?: duration) && end > start)
    return parts.toMutableList().apply {
        if (prev != null) this[index - 1] = prev.copy(end = start)
        this[index] = parts[index].copy(start = start, end = end)
        if (next != null) this[index + 1] = next.copy(start = end)
    }
}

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
