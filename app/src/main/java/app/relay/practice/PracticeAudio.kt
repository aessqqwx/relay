package app.relay.practice

import android.content.Context
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import app.relay.R
import app.relay.audio.*
import app.relay.bluetooth.Output
import kotlinx.coroutines.*
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class Narrator(private val context: Context) : AutoCloseable {
    companion object {
        private val rendering = mutableSetOf<File>()

        fun cleanCache(context: Context) = synchronized(rendering) {
            context.cacheDir.listFiles()?.forEach {
                if (it.name.startsWith("relay-voice-") && it.name.endsWith(".wav") && it !in rendering) {
                    it.delete()
                }
            }
        }

        private fun newFile(context: Context) = synchronized(rendering) {
            File.createTempFile("relay-voice-", ".wav", context.cacheDir).also { rendering.add(it) }
        }
    }

    private val ready = CompletableDeferred<Int>()
    private val speaker = TextToSpeech(context) { ready.complete(it) }

    suspend fun render(text: String): ShortArray {
        if (text.length > TextToSpeech.getMaxSpeechInputLength()) throw AudioFault(R.string.tts_length)
        if (withTimeoutOrNull(10_000) { ready.await() } != TextToSpeech.SUCCESS) {
            throw AudioFault(R.string.tts_error)
        }
        val language = if (text.any { it in 'А'..'я' || it == 'ё' || it == 'Ё' }) "ru" else "en"
        val prefs = context.getSharedPreferences("public",0)
        val preferred = if(prefs.getBoolean("systemVoice",true)) speaker.defaultVoice else null
        speaker.setSpeechRate(prefs.getInt("speed",100).coerceIn(60,160)/100f)
        val voice = (listOfNotNull(preferred) + speaker.voices.orEmpty()).firstOrNull {
            it.locale.language == language && !it.isNetworkConnectionRequired &&
                TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty()
        } ?: throw AudioFault(R.string.tts_error)
        if (speaker.setVoice(voice) != TextToSpeech.SUCCESS) throw AudioFault(R.string.tts_error)
        val file = newFile(context)
        try {
            val done = CompletableDeferred<Boolean>()
            speaker.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) = Unit
                override fun onDone(id: String?) {
                    if (id == file.name) done.complete(true)
                }
                @Deprecated("Legacy TTS callback")
                override fun onError(id: String?) {
                    if (id == file.name) done.complete(false)
                }
            })
            if (speaker.synthesizeToFile(text, Bundle(), file, file.name) != TextToSpeech.SUCCESS ||
                withTimeoutOrNull(30_000) { done.await() } != true) throw AudioFault(R.string.tts_error)
            return decodeAudio(context, Uri.fromFile(file))
        } finally {
            runCatching { speaker.stop() }
            synchronized(rendering) {
                rendering.remove(file)
                file.delete()
            }
        }
    }

    override fun close() {
        runCatching { speaker.stop() }
        speaker.shutdown()
    }
}

suspend fun playPart(manager: AudioManager, route: Output, pcm: ShortArray, from: Int, until: Int,
                     moved: ((Int) -> Unit)? = null, seeking: () -> Boolean = { false }, paused: () -> Boolean = { false }) {
    require(from >= 0 && from < until && until <= pcm.size)
    val context = currentCoroutineContext()
    Headphones(manager, route, PRACTICE_RATE).use { output ->
        context.ensureActive()
        output.open()
        waitForRoute({ context.isActive }, output, null)
        context.ensureActive()
        // Android may otherwise wait forever for a full buffer on short edited clips.
        val frames = until - from
        if (frames < output.track.startThresholdInFrames) output.track.setStartThresholdInFrames(frames)
        suspend fun awaitResume() {
            while (paused() && !seeking()) {
                output.checkAvailable()
                delay(50)
            }
        }
        awaitResume()
        if (seeking()) return
        // At most 70 ms of lead-in per fresh playback. Never keep a background
        // stream alive. Position and end calculations exclude all priming frames.
        val primeDeadline = SystemClock.elapsedRealtime() + 1000
        while (output.framesQueued < 70L * SAMPLES_PER_MS) {
            context.ensureActive()
            if (seeking()) return
            if (!output.verified()) throw AudioFault(R.string.lost)
            if (SystemClock.elapsedRealtime() >= primeDeadline) throw AudioFault(R.string.audio_error)
            val previous = output.framesQueued
            output.prime()
            if (output.framesQueued == previous) delay(3)
        }
        output.unmute()
        var cursor = from
        var lastPosition = -100
        fun position() {
            if (moved == null) return
            val frame = (output.track.playbackHeadPosition.toLong() - output.framesQueued).coerceAtLeast(0)
            val ms = (from + frame.toInt()) / SAMPLES_PER_MS
            if (ms - lastPosition >= 80) {
                moved(ms)
                lastPosition = ms
            }
        }
        var deadline = SystemClock.elapsedRealtime() + 2000
        suspend fun checkPause() {
            if (!paused()) return
            output.pausePlayback()
            awaitResume()
            if (seeking()) return
            output.checkAvailable()
            output.track.play()
            if (!output.verified()) throw AudioFault(R.string.lost)
            output.unmute()
            deadline = SystemClock.elapsedRealtime() + 2000
        }
        while (cursor < until) {
            checkPause()
            if (seeking()) return
            position()
            context.ensureActive()
            if (!output.verified()) throw AudioFault(R.string.lost)
            val sent = output.track.write(pcm, cursor, minOf(320, until - cursor), AudioTrack.WRITE_NON_BLOCKING)
            check(sent >= 0)
            if (sent == 0) {
                check(SystemClock.elapsedRealtime() < deadline)
                delay(4)
            } else {
                cursor += sent
                deadline = SystemClock.elapsedRealtime() + 2000
            }
        }
        val end = output.framesQueued + until - from
        while (output.track.playbackHeadPosition.toLong() < end) {
            checkPause()
            if (seeking()) return
            position()
            if (!output.verified()) throw AudioFault(R.string.lost)
            check(SystemClock.elapsedRealtime() < deadline)
            delay(10)
        }
        // Keep the output open while the final packet travels through the Bluetooth stack.
        delay(300)
        if (!output.verified()) throw AudioFault(R.string.lost)
    }
}

// This loop stays on one IO worker for the lifetime of the thread-local Rust handle.
fun listenForAnswer(manager: AudioManager, context: kotlin.coroutines.CoroutineContext, onStage: (Stage) -> Unit): Boolean {
    PhoneMic(manager).use { mic ->
        context.ensureActive()
        mic.open()
        waitForRoute({ context.isActive }, null, mic)
        context.ensureActive()
        val gate = SpeechGate()
        val frame = ShortArray(FRAME)
        val input = ByteBuffer.allocateDirect(FRAME_BYTES).order(ByteOrder.LITTLE_ENDIAN)
        val shorts = input.asShortBuffer()
        val output = ByteBuffer.allocateDirect(FRAME_BYTES)
        val handle = NativeEngine.create(1)
        check(handle != 0L)
        val began = SystemClock.elapsedRealtime()
        var offset = 0
        var speaking = false
        var lastRead = began
        try {
            context.ensureActive()
            onStage(Stage.Repeat)
            while (true) {
                context.ensureActive()
                if (!mic.verified()) throw AudioFault(R.string.no_mic)
                val read = mic.record.read(frame, offset, FRAME - offset, AudioRecord.READ_NON_BLOCKING)
                check(read >= 0)
                val now = SystemClock.elapsedRealtime()
                if (read == 0) {
                    check(now - lastRead < 2000)
                    Thread.sleep(4)
                    continue
                }
                lastRead = now
                offset += read
                if (offset < FRAME) continue
                offset = 0
                shorts.clear()
                shorts.put(frame)
                check(NativeEngine.process(handle, input, output) >= 0)
                val probability = NativeEngine.voice(handle)
                check(probability in 0..1000)
                val result = gate.observe(frame, now - began, probability)
                frame.fill(0)
                when (result) {
                    Answer.Waiting -> Unit
                    Answer.Speaking -> if (!speaking) {
                        speaking = true
                        onStage(Stage.Speaking)
                    }
                    Answer.Done -> return true
                    Answer.Manual -> return false
                }
            }
        } finally {
            frame.fill(0)
            shorts.clear()
            shorts.put(frame)
            output.asShortBuffer().put(frame)
            NativeEngine.destroy(handle)
        }
    }
}
