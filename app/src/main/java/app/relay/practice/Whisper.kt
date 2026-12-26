package app.relay.practice

import android.content.res.AssetManager
import androidx.annotation.Keep
import java.util.concurrent.atomic.AtomicLong

@Keep
class Whisper(private val assets: AssetManager, private val report: (Int) -> Unit) {
    companion object {
        private val counter = AtomicLong()
        private val lock = Any()
        init { System.loadLibrary("relay_speech") }
    }

    private val id = counter.incrementAndGet()
    private val parts = mutableListOf<Fragment>()
    private var duration = 0
    private external fun decode(assets: AssetManager, samples: ShortArray, token: Long, russian: Boolean): Boolean
    private external fun cancel(token: Long)

    @Keep
    fun progress(percent: Int) = report(percent.coerceIn(1, 99))

    fun stop() = cancel(id)

    fun transcribe(samples: ShortArray, russian: Boolean): List<Fragment> = synchronized(lock) {
        duration = samples.size / SAMPLES_PER_MS
        if (decode(assets, samples, id, russian)) parts.toList() else emptyList()
    }

    @Keep
    fun segment(from: Int, to: Int, bytes: ByteArray) {
        val label = bytes.decodeToString().trim()
        val start = maxOf(from, parts.lastOrNull()?.end ?: 0)
        val end = minOf(duration, to)
        if (end > start && label.isNotEmpty()) parts.add(Fragment(label, start, end))
    }
}
