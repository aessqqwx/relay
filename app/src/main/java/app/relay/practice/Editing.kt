package app.relay.practice

// Zero follows the player setting. Positive values are explicit seconds.
internal const val MATCH_LENGTH = -2
internal const val WAIT_FOR_NEXT = -1

internal fun Fragment.delayMs(timer: Int, voiceLength: Int): Int = when (pause) {
    MATCH_LENGTH -> if (end > start) end - start else voiceLength
    WAIT_FOR_NEXT -> 0
    0 -> timer * 1000
    else -> pause * 1000
}

internal data class Revision(val lines: List<Fragment>, val index: Int, val cursor: Int) {
    fun split(): Revision {
        val part = lines[index]
        require(cursor > part.start && cursor < part.end)
        val left = part.copy(end = cursor)
        val right = part.copy(text = "", start = cursor, newStanza = false)
        return copy(lines = lines.take(index) + left + right + lines.drop(index+1), index = index + 1)
    }

    fun join(): Revision {
        val a = lines[index]
        val b = lines[index+1]
        require(a.end == b.start)
        val joined = a.copy(end = b.end, text = listOf(a.text,b.text).filter(String::isNotBlank).joinToString(" "),
            pause = b.pause)
        require(joined.text.length <= MAX_TEXT)
        return copy(lines = lines.take(index) + joined + lines.drop(index+2))
    }

    fun remove(): Revision {
        require(lines.size > 1)
        val remaining = lines.filterIndexed { i, _ -> i != index }
        val next = minOf(index,remaining.lastIndex)
        return Revision(remaining,next,remaining[next].start)
    }

    fun boundary(i: Int, start: Boolean, ms: Int): Revision {
        val a = lines[i]
        val prev = lines.getOrNull(i - 1)
        val next = lines.getOrNull(i + 1)
        val updated = lines.toMutableList()
        if (start) {
            val joined = prev != null && prev.end == a.start
            val lower = if (joined) prev!!.start + 1 else prev?.end ?: 0
            val value = ms.coerceIn(lower,a.end-1)
            if (joined) updated[i-1] = prev!!.copy(end = value)
            updated[i] = a.copy(start = value)
        } else {
            val joined = next != null && next.start == a.end
            val upper = if (joined) next!!.end - 1 else next?.start ?: Int.MAX_VALUE
            val value = ms.coerceIn(a.start+1,upper)
            if (joined) updated[i+1] = next!!.copy(start = value)
            updated[i] = a.copy(end = value)
        }
        return copy(lines = updated)
    }
}

internal class History {
    private val past = ArrayDeque<Revision>()
    private val future = ArrayDeque<Revision>()
    fun save(before: Revision) {
        future.clear()
        if (past.size == 64) past.removeFirst()
        past.addLast(before)
    }
    fun undo(current: Revision) = past.removeLastOrNull()?.also { future.addLast(current) }
    fun redo(current: Revision) = future.removeLastOrNull()?.also { past.addLast(current) }
    val canUndo get() = past.isNotEmpty()
    val canRedo get() = future.isNotEmpty()
}
