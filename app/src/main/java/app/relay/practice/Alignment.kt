package app.relay.practice

import kotlin.math.abs

// Silence is excluded from the speech clock. Original PCM, including all gaps,
// remains available for full-length playback and manual boundary adjustments.
internal fun alignRecording(pcm: ShortArray, transcript: List<Fragment>, reference: String): List<Fragment> {
    val total = pcm.size / SAMPLES_PER_MS
    if (total < 10) return transcript
    val windows = byPauses(pcm)
    val quiet = windows.zipWithNext().filter { (a,b) -> b.start - a.end >= 200 }
    val lines = reference.lineSequence().map { it.trim() }.filter { it.isNotBlank() }.toList()
    if (lines.isEmpty()) {
        val result = mutableListOf<Fragment>()
        for (part in transcript) {
            var start = part.start
            var end = part.end
            for ((before, after) in quiet) {
                if (start in before.end until after.start && end > after.start) start = after.start
                if (end in (before.end + 1)..(after.start + 120) && start < before.end) end = before.end
            }
            if (part === transcript.last() && start < windows.last().end)
                end = minOf(end, windows.last().end)
            val prev = result.lastOrNull()
            if (prev != null && start - prev.end in 0..180 && prev.text.length + part.text.length < 55 &&
                part.text.length < 12 && prev.text.lastOrNull() !in listOf('.', '!', '?', ':') &&
                part.text.firstOrNull()?.isLowerCase() == true) {
                result[result.lastIndex] = prev.copy(end = end, text = prev.text + " " + part.text)
            } else if (end > start) result.add(part.copy(start = start, end = end))
        }
        return result
    }
    require(lines.size <= 1000)
    if (lines.size == windows.size) return windows.zip(lines) { w, text -> w.copy(text = text) }
    val weights = lines.map { it.count(Char::isLetterOrDigit).coerceAtLeast(1) }
    val sum = weights.sum()
    val duration = windows.sumOf { it.end - it.start }
    require(duration >= lines.size * 100)
    var used = 0
    var start = 0
    return lines.mapIndexed { i, line ->
        used += weights[i]
        var offset = (used.toLong() * duration / sum).toInt()
        var target = windows.last().end
        for (w in windows) {
            if (offset <= w.end - w.start) { target = w.start + offset; break }
            offset -= w.end - w.start
        }
        val bound = windows.last().end - (lines.lastIndex - i) * 100
        val near = windows.dropLast(1).filter { it.end in (start + 100)..bound }.minByOrNull { abs(it.end - target) }
        val cut = if (i == lines.lastIndex) bound else
            (if (near != null && abs(near.end - target) < 650) near.end else target).coerceIn(start + 100, bound)
        val part = Fragment(line, start, cut)
        start = if (near?.end == cut) minOf(bound, windows.first { it.start >= cut }.start) else cut
        part
    }
}
