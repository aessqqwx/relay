package app.relay.audio

import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.os.Process
import android.os.SystemClock
import app.relay.R
import app.relay.bluetooth.Output
import java.nio.ByteBuffer
import java.util.concurrent.CancellationException
import kotlin.math.max

data class Meter(val peak: Int, val dropped: Int, val underruns: Int, val p95Micros: Long,
                 val routeMillis: Long = 0)

// Non-overlapping windows of 100 complete blocks. Never mix the A/B modes.
internal class ProcessingTimes {
    private val samples = LongArray(100)
    private var count = 0
    var p95Micros = 0L
        private set

    fun record(micros: Long) {
        samples[count++] = micros
        if (count == samples.size) {
            samples.sort()
            p95Micros = samples[94]
            count = 0
        }
    }

    fun reset() {
        p95Micros = 0
        count = 0
    }
}

// Native mode 2 is reserved for the recorder and produces a different block length.
internal fun isLiveMode(mode: Int) = mode == 0 || mode == 1 || mode == 3

internal class LiveTransport(
    private val manager: AudioManager,
    output: Output,
    initialMode: Int,
    preferences: android.content.SharedPreferences,
    private val running: () -> Unit,
    private val meter: (Meter) -> Unit,
    private val finished: (Int) -> Unit,
) : Runnable {
    @Volatile var requestedMode = initialMode
        set(value) {
            if (value == field || !isLiveMode(value)) return
            // Prepare the next filter on the control thread, before the audio
            // thread sees the new mode. Engine load errors are handled by run().
            try { NativeEngine.prepareReset() } catch (_: LinkageError) { return }
            field = value
        }
    @Volatile private var stopped = false
    private val headphones = Headphones(manager, output, RATE, 2 shl preferences.getInt("buffer",1).coerceIn(0,2))
    private val thresholds=IntArray(4) { preferences.getInt("threshold$it",-18) }
    private val reduction=preferences.getInt("reduction",0)
    private val gains = FloatArray(4) { preferences.getInt("gain$it",100).coerceIn(25,100)/100f }
    private val mic = PhoneMic(manager, headphones::silence)

    fun stop() {
        stopped = true
        headphones.silence()
    }

    override fun run() {
        var handle = 0L
        var error = 0
        try {
            Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
            val mode = requestedMode
            require(isLiveMode(mode))
            handle = NativeEngine.create(mode)
            if (handle == 0L || NativeEngine.tune(handle,thresholds[mode],reduction)!=0) throw AudioFault(R.string.engine_error)
            if (stopped) return
            val routeStart = SystemClock.elapsedRealtime()
            headphones.open()
            if (stopped) return
            mic.open()
            waitForRoute({ !stopped }, headphones, mic)
            if (stopped) return
            headphones.unmute(gains[mode])
            pump(handle, mode, SystemClock.elapsedRealtime() - routeStart)
        } catch (_: CancellationException) {
            // Stop during route verification.
        } catch (fault: AudioFault) {
            error = fault.messageId
        } catch (_: SecurityException) {
            error = R.string.permission_error
        } catch (_: LinkageError) {
            error = R.string.engine_error
        } catch (_: Exception) {
            error = R.string.audio_error
        } finally {
            runCatching { headphones.close() }
            runCatching { mic.close() }
            if (handle != 0L) runCatching { NativeEngine.destroy(handle) }
            finished(error)
        }
    }

    private fun pump(handle: Long, initial: Int, routeMillis: Long) {
        val scratch = ByteBuffer.allocateDirect(FRAME_BYTES)
        val input = ByteBuffer.allocateDirect(FRAME_BYTES)
        val output = ByteBuffer.allocateDirect(FRAME_BYTES)
        output.limit(0)
        var mode = initial
        var started = false
        var pendingSince = 0L
        var previousReport = SystemClock.elapsedRealtime()
        var lastProgress = previousReport
        var dropped = 0
        var peak = 0
        val times = ProcessingTimes()
        try {
            while (!stopped) {
                val now = SystemClock.elapsedRealtime()
                if (now - lastProgress > 2_000) throw AudioFault(R.string.audio_error)
                if (output.hasRemaining() && now - pendingSince >= 30) {
                    dropped++
                    output.limit(0)
                }
                if (!output.hasRemaining()) {
                    val count = mic.record.read(scratch, input.remaining(), AudioRecord.READ_NON_BLOCKING)
                    check(count >= 0)
                    if (count == 0) {
                        Thread.sleep(3)
                        continue
                    }
                    scratch.position(0).limit(count)
                    input.put(scratch)
                    scratch.clear()
                    if (input.hasRemaining()) continue
                    input.flip()
                    output.clear()
                    val next = requestedMode
                    val begin = System.nanoTime()
                    val level = NativeEngine.process(handle, input, output)
                    if (level < 0) throw AudioFault(R.string.engine_error)
                    times.record((System.nanoTime() - begin) / 1000)
                    peak = max(peak, level)
                    input.clear()
                    if (mode != next) {
                        output.order(java.nio.ByteOrder.LITTLE_ENDIAN)
                        for (i in 0 until FRAME) {
                            val value = output.getShort(i * 2).toInt() * (FRAME - i) / FRAME
                            output.putShort(i * 2, value.toShort())
                        }
                        if (NativeEngine.reset(handle, next) != 0 || NativeEngine.tune(handle,thresholds[next],reduction)!=0) throw AudioFault(R.string.engine_error)
                        times.reset()
                        mode = next
                        if (!headphones.verified() || stopped) throw AudioFault(R.string.lost)
                        headphones.unmute(gains[next])
                    }
                    pendingSince = now
                }
                if (stopped) break
                if (!mic.verified()) throw AudioFault(R.string.no_mic)
                if (!headphones.verified()) throw AudioFault(R.string.lost)
                val sent = headphones.track.write(output, output.remaining(), AudioTrack.WRITE_NON_BLOCKING)
                check(sent >= 0)
                if (sent == 0) {
                    Thread.sleep(3)
                    continue
                }
                lastProgress = now
                if (!started) {
                    running()
                    started = true
                }
                if (now - previousReport >= 100) {
                    meter(Meter(peak, dropped, headphones.track.underrunCount, times.p95Micros, routeMillis))
                    peak = 0
                    previousReport = now
                }
            }
        } finally {
            for (buffer in arrayOf(scratch, input, output)) {
                buffer.clear()
                while (buffer.hasRemaining()) buffer.put(0)
            }
        }
    }
}
