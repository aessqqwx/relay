package app.relay.practice

import android.content.Context
import android.media.*
import android.net.Uri
import app.relay.R
import app.relay.audio.AudioFault
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.nio.ByteBuffer
import java.nio.ByteOrder

private const val MAX_SECONDS = 600

// Keep just the mono PCM needed for off-line alignment and interval playback.
private class MonoBuffer {
    private var samples = ShortArray(PRACTICE_RATE * 10)
    private var size = 0
    private var phase = 0
    private var sum = 0.0
    private var count = 0

    fun append(bytes: ByteBuffer, format: MediaFormat) {
        val rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        val channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        val encoding = format.getInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
        require(rate in 8000..192000 && channels in 1..8)
        require(encoding == AudioFormat.ENCODING_PCM_16BIT || encoding == AudioFormat.ENCODING_PCM_FLOAT)
        bytes.order(ByteOrder.LITTLE_ENDIAN)
        val stride = channels * if (encoding == AudioFormat.ENCODING_PCM_FLOAT) 4 else 2
        while (bytes.remaining() >= stride) {
            var mono = 0f
            repeat(channels) {
                mono += if (encoding == AudioFormat.ENCODING_PCM_FLOAT) bytes.float * 32767 else bytes.short.toFloat()
            }
            sum += mono / channels
            count++
            phase += PRACTICE_RATE
            if (phase < rate) continue
            val average = (sum / count).toInt().coerceIn(-32768, 32767).toShort()
            while (phase >= rate) {
                if (size >= MAX_SECONDS * PRACTICE_RATE) throw AudioFault(R.string.too_long)
                if (size == samples.size) samples = samples.copyOf(minOf(size * 2, MAX_SECONDS * PRACTICE_RATE))
                samples[size++] = average
                phase -= rate
            }
            count = 0
            sum = 0.0
        }
    }

    fun finish(): ShortArray {
        require(size >= 16)
        return samples.copyOf(size)
    }
}

suspend fun decodeAudio(context: Context, uri: Uri, progress: (Int) -> Unit = {}): ShortArray {
    val source = MediaExtractor()
    try {
        source.setDataSource(context, uri, null)
        val index = (0 until source.trackCount).first {
            source.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
        }
        source.selectTrack(index)
        val format = source.getTrackFormat(index)
        val mime = requireNotNull(format.getString(MediaFormat.KEY_MIME))
        val mono = MonoBuffer()
        val duration = format.getLong(MediaFormat.KEY_DURATION, 0)
        var last = 0
        fun report() {
            if (duration <= 0) return
            val percent = (source.sampleTime * 85 / duration).toInt().coerceIn(1, 85)
            if (percent > last) {
                last = percent
                progress(percent)
            }
        }
        if (mime == MediaFormat.MIMETYPE_AUDIO_RAW) {
            val data = ByteBuffer.allocateDirect(256 * 1024)
            while (true) {
                currentCoroutineContext().ensureActive()
                data.clear()
                val count = source.readSampleData(data, 0)
                if (count < 0) break
                data.position(0).limit(count)
                mono.append(data, format)
                report()
                if (!source.advance()) break
            }
            return mono.finish()
        }

        val codec = MediaCodec.createDecoderByType(mime)
        try {
            codec.configure(format, null, null, 0)
            codec.start()
            val info = MediaCodec.BufferInfo()
            var inputEnded = false
            var idle = 0
            var decoded = format
            while (true) {
                currentCoroutineContext().ensureActive()
                if (!inputEnded) {
                    val slot = codec.dequeueInputBuffer(5000)
                    if (slot >= 0) {
                        val count = source.readSampleData(checkNotNull(codec.getInputBuffer(slot)), 0)
                        if (count < 0) {
                            codec.queueInputBuffer(slot, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputEnded = true
                        } else {
                            codec.queueInputBuffer(slot, 0, count, source.sampleTime, 0)
                            report()
                            source.advance()
                        }
                        idle = 0
                    }
                }
                val slot = codec.dequeueOutputBuffer(info, 5000)
                if (slot == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) decoded = codec.outputFormat
                if (slot >= 0) {
                    if (info.size > 0) {
                        val bytes = checkNotNull(codec.getOutputBuffer(slot))
                        bytes.position(info.offset).limit(info.offset + info.size)
                        mono.append(bytes, decoded)
                    }
                    codec.releaseOutputBuffer(slot, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                    idle = 0
                }
                check(++idle < 1000)
            }
        } finally {
            codec.release()
        }
        return mono.finish()
    } finally {
        source.release()
    }
}
