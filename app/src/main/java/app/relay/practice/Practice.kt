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

    var progress by mutableIntStateOf(0)
        private set
    private fun report(value: Int) { progress = value.coerceIn(1, 99) }
    private val prefs = app.getSharedPreferences("training", 0)
    var russian by mutableStateOf(prefs.getBoolean("ru", true))
    var timer by mutableIntStateOf(prefs.getInt("timer", 0))
    var seconds by mutableIntStateOf(0)
    var recording by mutableStateOf(false)
    @Volatile private var recorded = false
    var whole by mutableStateOf(false)
        private set
    var paused by mutableStateOf(false)
        private set
    var waiting by mutableStateOf(false)
        private set
    var background by mutableStateOf(false)
        private set
    var playbackMs by mutableIntStateOf(0)
        private set
    private val seek = java.util.concurrent.atomic.AtomicInteger(-1)
    fun jump(delta: Int) {
        if (whole && busy) seek.set((playbackMs + delta).coerceIn(0, (duration - 100).coerceAtLeast(0)))
    }
    fun pause(value: Boolean) {
        if (!background || !busy) return
        paused = value
        PlayerService.refresh(this)
    }
    fun setDelay(value: Int) {
        timer = value
        prefs.edit().putInt("timer", value).apply()
        if (value > 0) automatic = false
    }
    fun language(ru: Boolean) {
        russian = ru
        prefs.edit().putBoolean("ru", ru).apply()
    }
    fun finishCapture() { recorded = true }
    fun record() {
        if (busy || parts.isNotEmpty() || !RelayService.controller.reservePractice()) return
        reset()
        recording = true
        recorded = false
        busy = true
        seconds = 0
        operation = viewModelScope.launch {
            try {
                val audio = withContext(Dispatchers.IO) {
                    capture(app.getSystemService(AudioManager::class.java), { recorded }) { seconds = it }
                }
                val overview = withContext(Dispatchers.Default) { recordingPeaks(audio) }
                samples = audio
                peaks = overview
                name = "Моя запись"
                parts = listOf(Fragment("", 0, duration))
                progress = 100
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = (e as? AudioFault)?.messageId ?: R.string.no_mic
            } finally {
                recording = false
                busy = false
                RelayService.controller.releasePractice()
            }
        }
    }
    fun leaveScreen() {
        if (recording) finishCapture() else if (!preparing && !background) stop()
    }

    // Keep at most three decoded documents in RAM, never persist URI grants or PCM.
    private data class Document(
        val name: String, val lines: List<Fragment>, val pcm: ShortArray?,
        val overview: FloatArray, val recognized: Boolean, val position: Int,
    )
    private val saved = mutableStateListOf<Document>()
    var slot by mutableIntStateOf(0)
        private set
    var name by mutableStateOf("")
        private set
    val count get() = saved.size + if (parts.isEmpty()) 0 else 1

    private fun park() {
        if (parts.isEmpty()) return
        saved.add(slot, Document(name, parts, samples, peaks, transcribed, index))
    }

    fun switchTo(target: Int) {
        if (busy || target !in 0 until count || (target == slot && parts.isNotEmpty())) return
        park()
        val document = saved.removeAt(target)
        slot = target
        name = document.name
        parts = document.lines
        samples = document.pcm
        peaks = document.overview
        transcribed = document.recognized
        index = document.position
        stage = Stage.Edit
        progress = 100
        message = 0
    }

    fun add() {
        if (busy || count >= 3) return
        park()
        reset()
    }

    fun remove() {
        if (busy) return
        val target = minOf(slot, saved.lastIndex)
        reset()
        if (target >= 0) switchTo(target)
    }

    fun reset() {
        if (busy) return
        stage = Stage.Edit
        slot = saved.size
        text = ""
        name = ""
        progress = 0
        parts = emptyList()
        samples = null
        peaks = FloatArray(0)
        transcribed = false
        message = 0
        index = 0
    }

    fun prepareText() {
        if (busy) return
        if (parts.isNotEmpty()) return
        val source = text
        busy = true
        progress = 1
        stage = Stage.Import
        operation = viewModelScope.launch {
            try {
                val lines = withContext(Dispatchers.Default) { splitText(source) }
                if (lines.isEmpty()) message = R.string.empty_text else {
                    parts = lines
                    name = lines.first().text.take(48)
                    message = 0
                    progress = 100
                }
            } finally {
                progress = if (message == 0 && isActive) 100 else 0
                stage = Stage.Edit
                busy = false
            }
        }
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
        if (parts.isNotEmpty()) return
        reset()
        progress = 1
        busy = true
        stage = Stage.Import
        operation = viewModelScope.launch {
            try {
                name = withContext(Dispatchers.IO) {
                    runCatching {
                        val column = android.provider.OpenableColumns.DISPLAY_NAME
                        app.contentResolver.query(uri, arrayOf(column), null, null, null)?.use {
                            if (it.moveToFirst()) it.getString(0) else null
                        }
                    }.getOrNull() ?: if (audio) "Аудио" else "Текст"
                }
                if (audio) {
                    val decoded = withContext(Dispatchers.IO) { decodeAudio(app, uri, ::report) }
                    val (fallback, overview) = withContext(Dispatchers.Default) {
                        byPauses(decoded) { report(85 + it * 14 / 100) } to recordingPeaks(decoded)
                    }
                    samples = decoded
                    peaks = overview
                    parts = fallback
                } else {
                    val loaded = runInterruptible(Dispatchers.IO) {
                        checkNotNull(app.contentResolver.openInputStream(uri)).use(::readExerciseText)
                    }
                    report(65)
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
                progress = if (message == 0 && isActive) 100 else 0
                stage = Stage.Edit
                busy = false
            }
        }
    }

    fun recognize(reference: String = "") {
        val audio = samples ?: return
        if (busy) return
        busy = true
        progress = 1
        stage = Stage.Recognize
        message = 0
        operation = viewModelScope.launch {
            try {
                val model = if (reference.isBlank()) withContext(Dispatchers.IO) { Whisper(app.assets, ::report) } else null
                recognizer = model
                val result = withContext(Dispatchers.Default) {
                    val parts = model?.transcribe(audio, russian).orEmpty()
                    alignRecording(audio, parts, reference)
                }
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
                progress = if (message == 0 && isActive) 100 else 0
                stage = Stage.Edit
                busy = false
            }
        }
    }

    fun usePauses() {
        val audio = samples ?: return
        if (busy) return
        progress = 1
        stage = Stage.Import
        busy = true
        message = 0
        operation = viewModelScope.launch {
            try {
                parts = withContext(Dispatchers.Default) { byPauses(audio, ::report) }
                transcribed = false
                index = 0
            } finally {
                progress = if (message == 0 && isActive) 100 else 0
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

    fun play(route: Output, continuous: Boolean = false) {
        if (busy || parts.isEmpty() || !RelayService.controller.reservePractice()) return
        seek.set(-1)
        playbackMs = 0
        whole = continuous && hasAudio
        background = whole || !automatic
        paused = false
        waiting = false
        if (stage == Stage.Complete) index = 0
        stage = Stage.Play
        output = route
        busy = true
        message = 0
        operation = viewModelScope.launch {
            var focus: AudioFocus? = null
            var narrator: Narrator? = null
            try {
                if (background) PlayerService.begin(app, this@Practice)
                val manager = app.getSystemService(AudioManager::class.java)
                val token = currentCoroutineContext()[Job]
                focus = AudioFocus(manager) {
                    if (token?.isActive == true) stop(R.string.focus_error)
                }
                focus.acquire()
                val original = samples
                if (original == null) narrator = Narrator(app)
                if (whole && original != null) {
                    withContext(Dispatchers.IO) {
                        var start = 0
                        do {
                            playPart(manager, route, original, start, original.size,
                                moved = { playbackMs = it }, seeking = { seek.get() >= 0 }, paused = { paused })
                            start = seek.getAndSet(-1) * SAMPLES_PER_MS
                            if (start >= 0) playbackMs = start / SAMPLES_PER_MS
                        } while (start >= 0)
                    }
                } else playSequence(index, parts.lastIndex, play = { position ->
                    index = position
                    waiting = false
                    stage = Stage.Play
                    PlayerService.refresh(this@Practice)
                    while (paused) delay(50)
                    val part = parts[position]
                    val pcm = original ?: withContext(Dispatchers.IO) {
                        checkNotNull(narrator).render(part.text)
                    }
                    val start = if (original == null) 0 else part.start * SAMPLES_PER_MS
                    val end = if (original == null) pcm.size else part.end * SAMPLES_PER_MS
                    withContext(Dispatchers.IO) { playPart(manager, route, pcm, start, end) { paused } }
                }, awaitReplay = { awaitAnswer(manager) })
                stage = Stage.Complete
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                message = (error as? AudioFault)?.messageId ?: R.string.audio_error
            } finally {
                PlayerService.finish(this@Practice)
                background = false
                paused = false
                waiting = false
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
            waiting = true
            PlayerService.refresh(this)
            if (timer > 0) {
                stage = Stage.Repeat
                seconds = timer
                var ticks = timer * 10
                while (ticks > 0) {
                    val command = withTimeoutOrNull(100) { actions.receive() }
                    if (command != null) return command
                    if (!paused) ticks--
                    seconds = (ticks + 9) / 10
                }
                return false
            }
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
