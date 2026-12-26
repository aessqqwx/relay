package app.relay.audio

import android.annotation.SuppressLint
import android.media.*
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import app.relay.R
import app.relay.bluetooth.Output
import app.relay.bluetooth.matches
import java.io.Closeable

const val RATE = 48_000
const val FRAME = 480
const val FRAME_BYTES = FRAME * 2
private const val PCM = AudioFormat.ENCODING_PCM_16BIT

class AudioFault(val messageId: Int) : RuntimeException()

val speechAttributes: AudioAttributes = AudioAttributes.Builder()
    .setUsage(AudioAttributes.USAGE_MEDIA)
    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()

class AudioFocus(private val manager: AudioManager, lost: () -> Unit) : Closeable {
    private val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(speechAttributes)
        .setWillPauseWhenDucked(true)
        .setOnAudioFocusChangeListener({ if (it < 0) lost() }, Handler(Looper.getMainLooper()))
        .build()

    fun acquire() {
        if (manager.requestAudioFocus(request) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            throw AudioFault(R.string.focus_error)
        }
    }

    override fun close() { manager.abandonAudioFocusRequest(request) }
}

private fun format(rate: Int, mask: Int) = AudioFormat.Builder()
    .setChannelMask(mask).setSampleRate(rate).setEncoding(PCM).build()

class PhoneMic(private val manager: AudioManager, private val muteOutput: () -> Unit = {}) : Closeable {
    lateinit var record: AudioRecord
        private set
    @Volatile private var silenced = false
    private val watcher = object : AudioManager.AudioRecordingCallback() {
        override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>) {
            if (configs.any { it.clientAudioSessionId == record.audioSessionId && it.isClientSilenced }) {
                silenced = true
                muteOutput()
            }
        }
    }
    @Volatile private var confirmed = false
    @Volatile private var invalidated = false
    private fun builtIn() = record.routedDevice?.type == AudioDeviceInfo.TYPE_BUILTIN_MIC
    private val listener = AudioRouting.OnRoutingChangedListener {
        if (confirmed && !runCatching { builtIn() }.getOrDefault(false)) {
            invalidated = true
            muteOutput()
        }
    }

    @SuppressLint("MissingPermission")
    fun open() {
        val input = manager.getDevices(AudioManager.GET_DEVICES_INPUTS)
            .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC } ?: throw AudioFault(R.string.no_mic)
        val mask = AudioFormat.CHANNEL_IN_MONO
        val minBytes = AudioRecord.getMinBufferSize(RATE, mask, PCM)
        check(minBytes > 0)
        record = AudioRecord.Builder().setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
            .setAudioFormat(format(RATE, mask))
            .setBufferSizeInBytes(maxOf(minBytes, FRAME_BYTES * 2)).build()
        if (!record.setPreferredDevice(input)) throw AudioFault(R.string.no_mic)
        record.addOnRoutingChangedListener(listener, Handler(Looper.getMainLooper()))
        record.registerAudioRecordingCallback({ it.run() }, watcher)
        record.startRecording()
        check(record.recordingState == AudioRecord.RECORDSTATE_RECORDING)
        if (record.activeRecordingConfiguration?.isClientSilenced == true) silenced = true
    }

    fun verified(): Boolean {
        if (silenced) throw AudioFault(R.string.silenced)
        if (invalidated) throw AudioFault(R.string.no_mic)
        if (!builtIn()) return false
        confirmed = true
        return !invalidated && !silenced
    }

    override fun close() {
        if (!::record.isInitialized) return
        runCatching { record.unregisterAudioRecordingCallback(watcher) }
        runCatching { record.removeOnRoutingChangedListener(listener) }
        runCatching { record.stop() }
        record.release()
    }
}

class Headphones(private val manager: AudioManager, private val route: Output, private val rate: Int, private val blocks:Int = 4) : Closeable {
    lateinit var track: AudioTrack
        private set
    @Volatile private var armed = false
    @Volatile private var invalidated = false
    private val listener = AudioRouting.OnRoutingChangedListener {
        if (armed && !runCatching { matches() }.getOrDefault(false)) {
            // A transient loss must not reopen an old queue, even if the ID returns.
            invalidated = true
            silence()
        }
    }
    private val devices = object : AudioDeviceCallback() {
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) {
            if (removed.any { it.id == route.id }) silence()
        }
    }
    private val zeros = ShortArray(rate / 100)
    var framesQueued = 0L
        private set

    fun open() {
        val selected = manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .firstOrNull { it.matches(route) } ?: throw AudioFault(R.string.lost)
        val mask = AudioFormat.CHANNEL_OUT_MONO
        val minBytes = AudioTrack.getMinBufferSize(rate, mask, PCM)
        check(minBytes > 0)
        track = AudioTrack.Builder().setAudioAttributes(speechAttributes)
            .setAudioFormat(format(rate, mask))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(maxOf(minBytes, zeros.size * blocks))
            .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY).build()
        check(track.setVolume(0f) == AudioTrack.SUCCESS)
        if (!track.setPreferredDevice(selected)) throw AudioFault(R.string.route_error)
        val main = Handler(Looper.getMainLooper())
        track.addOnRoutingChangedListener(listener, main)
        manager.registerAudioDeviceCallback(devices, main)
        track.play()
        check(track.playState == AudioTrack.PLAYSTATE_PLAYING)
    }

    private fun matches(): Boolean {
        val current = track.routedDevice ?: return false
        return current.matches(route)
    }

    fun verified() = !invalidated && matches() && !invalidated

    fun checkAvailable() {
        if (invalidated) throw AudioFault(R.string.lost)
    }

    // Android may report no routedDevice for an intentionally paused AudioTrack.
    // Still watch the physical device and verify it again with zero gain on resume.
    fun pausePlayback() {
        armed = false
        checkAvailable()
        check(track.setVolume(0f) == AudioTrack.SUCCESS)
        track.pause()
    }

    fun prime() {
        val count = track.write(zeros, 0, zeros.size, AudioTrack.WRITE_NON_BLOCKING)
        check(count >= 0)
        framesQueued += count
    }

    fun unmute(gain:Float=1f) {
        armed = true
        if (!verified()) throw AudioFault(R.string.lost)
        check(track.setVolume(gain) == AudioTrack.SUCCESS)
        if (invalidated) {
            silence()
            throw AudioFault(R.string.lost)
        }
    }

    // Terminal. A stop during waitForRoute/unmute must never reopen the queue.
    fun silence() {
        invalidated = true
        if (!::track.isInitialized) return
        armed = false
        runCatching { track.setVolume(0f) }
        runCatching { track.pause() }
        runCatching { track.flush() }
    }

    override fun close() {
        if (!::track.isInitialized) return
        silence()
        runCatching { manager.unregisterAudioDeviceCallback(devices) }
        runCatching { track.removeOnRoutingChangedListener(listener) }
        track.release()
    }
}

fun waitForRoute(active: () -> Boolean, phones: Headphones?, mic: PhoneMic?) {
    val end = SystemClock.elapsedRealtime() + 3000
    val discard = ShortArray(FRAME)
    while (active()) {
        phones?.checkAvailable()
        val micReady = mic == null || mic.verified()
        if (mic != null) {
            for (attempt in 1..8) {
                val read = mic.record.read(discard, 0, FRAME, AudioRecord.READ_NON_BLOCKING)
                check(read >= 0)
                if (read < FRAME) break
            }
            discard.fill(0)
        }
        if (micReady && (phones == null || phones.verified())) return
        if (SystemClock.elapsedRealtime() >= end) throw AudioFault(R.string.route_error)
        phones?.prime()
        Thread.sleep(4)
    }
    throw java.util.concurrent.CancellationException()
}
