package app.relay.practice

import android.media.AudioManager
import android.media.AudioRecord
import android.os.SystemClock
import app.relay.audio.*
import app.relay.R
import kotlinx.coroutines.*
import java.nio.ByteBuffer
import java.nio.ByteOrder

internal suspend fun capture(manager: AudioManager, finished: () -> Boolean, minutes:Int, elapsed: (Int) -> Unit): ShortArray {
    val job = currentCoroutineContext()
    val data = ShortArray(PRACTICE_RATE * 60 * minutes.coerceIn(1,5))
    var size = 0
    PhoneMic(manager).use { mic ->
        mic.open()
        waitForRoute({ job.isActive }, null, mic)
        val input = ByteBuffer.allocateDirect(FRAME_BYTES).order(ByteOrder.nativeOrder())
        val output = ByteBuffer.allocateDirect(FRAME_BYTES).order(ByteOrder.nativeOrder())
        val shorts = output.asShortBuffer()
        val handle = NativeEngine.create(2)
        check(handle > 0)
        try {
            var last = SystemClock.elapsedRealtime()
            while (!finished() && size + 160 <= data.size) {
                job.ensureActive()
                if (!mic.verified()) throw AudioFault(R.string.no_mic)
                val n = mic.record.read(input, FRAME_BYTES, AudioRecord.READ_BLOCKING)
                if (n <= 0 || SystemClock.elapsedRealtime() - last > 2000) throw AudioFault(R.string.no_mic)
                last = SystemClock.elapsedRealtime()
                if (n != FRAME_BYTES) throw AudioFault(R.string.no_mic)
                check(NativeEngine.process(handle, input, output) >= 0)
                shorts.rewind()
                shorts.get(data, size, 160)
                size += 160
                if (size % PRACTICE_RATE == 0) elapsed(size / PRACTICE_RATE)
            }
        } finally { NativeEngine.destroy(handle) }
    }
    require(size >= 1600)
    return data.copyOf(size)
}
