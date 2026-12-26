package app.relay.practice

import android.Manifest
import android.app.Application
import android.media.AudioManager
import android.net.Uri
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.relay.R
import app.relay.audio.AudioFault
import app.relay.audio.AudioFocus
import app.relay.bluetooth.Output
import app.relay.bluetooth.allowed
import app.relay.session.RelayService
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel

enum class Stage { Edit, Import, Recognize, Play, OpeningMic, Repeat, Speaking, Manual, Complete }

class Practice(private val app: Application) : AndroidViewModel(app) {
    var text by mutableStateOf("")
    var parts by mutableStateOf(emptyList<Fragment>())
        private set
    var stage by mutableStateOf(Stage.Edit)
        private set
    var message by mutableIntStateOf(0)
        private set
    var index by mutableIntStateOf(0)
        private set
    var automatic by mutableStateOf(false)
    var busy by mutableStateOf(false)
        private set
    private var operation: Job? = null
    private var recognizer: Whisper? = null
    private var samples: ShortArray? = null
    var peaks by mutableStateOf(FloatArray(0))
        private set
    var transcribed by mutableStateOf(false)
        private set
    private var output: Output? = null
    private var commands: Channel<Boolean>? = null
    val hasAudio get() = samples != null
    val duration get() = (samples?.size ?: 0) / SAMPLES_PER_MS
    val preparing get() = stage == Stage.Import || stage == Stage.Recognize

    fun reset() {
        if (busy) return
        stage = Stage.Edit
        parts = emptyList()
        samples = null
        peaks = FloatArray(0)
        transcribed = false
        message = 0
        index = 0
    }

    fun prepareText() {
        if (busy) return
        reset()
        parts = splitText(text)
        if (parts.isEmpty()) message = R.string.empty_text
    }

    fun replace(start: Int, count: Int, replacements: List<Fragment>) {
        if (busy) return
        parts = parts.take(start) + replacements + parts.drop(start + count)
        index = start
        stage = Stage.Edit
    }

    fun select(index: Int) {
        if (!busy && index in parts.indices) {
            this.index = index
            stage = Stage.Edit
        }
    }

    fun import(uri: Uri, audio: Boolean) {
        if (busy) return
        reset()
        busy = true
        stage = Stage.Import
        operation = viewModelScope.launch {
            try {
                if (audio) {
                    val decoded = withContext(Dispatchers.IO) { decodeAudio(app, uri) }
                    val (fallback, overview) = withContext(Dispatchers.Default) {
                        byPauses(decoded) to recordingPeaks(decoded)
                    }
                    samples = decoded
                    peaks = overview
                    parts = fallback
                } else {
                    val loaded = runInterruptible(Dispatchers.IO) {
                        checkNotNull(app.contentResolver.openInputStream(uri)).use(::readExerciseText)
                    }
                    val split = withContext(Dispatchers.Default) { splitText(loaded) }
                    text = loaded
                    parts = split
                    if (split.isEmpty()) message = R.string.empty_text
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                message = (error as? AudioFault)?.messageId ?: R.string.import_error
            } finally {
                stage = Stage.Edit
                busy = false
            }
        }
    }

    fun recognize() {
        val audio = samples ?: return
        if (busy) return
        busy = true
        stage = Stage.Recognize
        message = 0
        operation = viewModelScope.launch {
            try {
                val model = withContext(Dispatchers.IO) { Whisper(app.assets) }
                recognizer = model
                val result = withContext(Dispatchers.Default) { model.transcribe(audio) }
                if (result.isNotEmpty()) {
                    parts = result
                    transcribed = true
                    index = 0
                } else message = R.string.asr_error
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: LinkageError) {
                message = R.string.asr_error
            } catch (_: Exception) {
                message = R.string.asr_error
            } finally {
                recognizer = null
                stage = Stage.Edit
                busy = false
            }
        }
    }

    fun usePauses() {
        val audio = samples ?: return
        if (busy) return
        stage = Stage.Import
        busy = true
        message = 0
        operation = viewModelScope.launch {
            try {
                parts = withContext(Dispatchers.Default) { byPauses(audio) }
                transcribed = false
                index = 0
            } finally {
                stage = Stage.Edit
                busy = false
            }
        }
    }

    fun stop(reason: Int = 0) {
        if (!busy) return
        if (message == 0) message = reason
        recognizer?.stop()
        operation?.cancel()
    }

    fun onDevice(route: Output?) {
        if (output != null && route != output) stop(R.string.lost)
    }

    fun advance(replay: Boolean) {
        commands?.trySend(replay)
    }

    fun play(route: Output) {
        if (busy || parts.isEmpty() || !RelayService.controller.reservePractice()) return
        if (stage == Stage.Complete) index = 0
        stage = Stage.Play
        output = route
        busy = true
        message = 0
        operation = viewModelScope.launch {
            var focus: AudioFocus? = null
            var narrator: Narrator? = null
            try {
                val manager = app.getSystemService(AudioManager::class.java)
                val token = currentCoroutineContext()[Job]
                focus = AudioFocus(manager) {
                    if (token?.isActive == true) stop(R.string.focus_error)
                }
                focus.acquire()
                val original = samples
                if (original == null) narrator = Narrator(app)
                playSequence(index, parts.lastIndex, play = { position ->
                    index = position
                    val part = parts[position]
                    stage = Stage.Play
                    val pcm = original ?: withContext(Dispatchers.IO) {
                        checkNotNull(narrator).render(part.text)
                    }
                    val start = if (original == null) 0 else part.start * SAMPLES_PER_MS
                    val end = if (original == null) pcm.size else part.end * SAMPLES_PER_MS
                    withContext(Dispatchers.IO) { playPart(manager, route, pcm, start, end) }
                }, awaitReplay = { awaitAnswer(manager) })
                stage = Stage.Complete
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                message = (error as? AudioFault)?.messageId ?: R.string.audio_error
            } finally {
                runCatching { narrator?.close() }
                runCatching { focus?.close() }
                if (stage != Stage.Complete) stage = Stage.Edit
                output = null
                busy = false
                RelayService.controller.releasePractice()
            }
        }
    }

    private suspend fun awaitAnswer(manager: AudioManager): Boolean {
        val actions = Channel<Boolean>(1)
        commands = actions
        try {
            if (automatic && !app.allowed(Manifest.permission.RECORD_AUDIO)) automatic = false
            if (automatic) stage = Stage.OpeningMic
            return awaitReply(actions, automatic, manual = { stage = Stage.Manual }) {
                listenForAnswer(manager, coroutineContext) { status ->
                    launch(Dispatchers.Main) {
                        if (commands === actions && stage != Stage.Manual) stage = status
                    }
                }
            }
        } finally {
            actions.close()
            commands = null
        }
    }

    override fun onCleared() {
        stop()
        samples = null
    }
}
