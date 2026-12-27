package app.relay.practice

import java.text.BreakIterator
import java.util.Locale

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
