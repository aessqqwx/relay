package app.relay.practice

import android.Manifest
import android.app.Application
import android.media.AudioManager
import android.net.Uri
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.relay.R
import app.relay.controls.Haptics
import app.relay.audio.AudioFault
import app.relay.audio.AudioFocus
import app.relay.bluetooth.Output
import app.relay.bluetooth.allowed
import app.relay.session.RelayService
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.selects.select

enum class Stage { Edit, Import, Split, Play, OpeningMic, Repeat, Speaking, Manual, Complete }
internal enum class DraftSource { List, Text, Recorder }

class Practice(private val app: Application) : AndroidViewModel(app) {
    private val settings = app.getSharedPreferences("public",0)
    // Keep the selected input while the draft UI is replaced by progress or permission pages.
    internal var draftSource by mutableStateOf(if (settings.getBoolean("draft",false) && !settings.getString("draftText",null).isNullOrEmpty()) DraftSource.Text else DraftSource.List)
    var text by mutableStateOf(if (settings.getBoolean("draft", false)) settings.getString("draftText","").orEmpty() else "")
    val recordingLimit get() = settings.getInt("minutes", 5).coerceIn(1, 5)
    fun saveDraft() {
        if (settings.getBoolean("draft",false)) settings.edit().putString("draftText", if(parts.isEmpty()) text else "").apply()
    }
    val recordingBytes get() = if (inMemoryRecording) (samples?.size ?: 0) * 2 else 0
    fun clearRecordings() { if (!busy && inMemoryRecording) reset() }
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
    private var samples by mutableStateOf<ShortArray?>(null)
    var peaks by mutableStateOf(FloatArray(0))
        private set
    private var output: Output? = null
    private var commands: Channel<Boolean>? = null
    val hasAudio get() = samples != null
    val duration get() = (samples?.size ?: 0) / SAMPLES_PER_MS
    internal val singleRecording get() = hasAudio && parts.singleOrNull()?.text?.isBlank() == true
    internal val playbackDuration get() = playbackWindow(parts, duration).duration
    val preparing get() = stage == Stage.Import || stage == Stage.Split

    var progress by mutableIntStateOf(0)
        private set
    private fun report(value: Int) { progress = value.coerceIn(1, 99) }
    private val prefs = app.getSharedPreferences("training", 0)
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
    private var renderedMs = 0
    internal val waitMs get() = parts.getOrNull(index)?.delayMs(timer, renderedMs) ?: 0
    internal val awaitingNext get() = background && waiting && waitMs == 0 && !whole
    internal val playLabel get() = when {
        awaitingNext -> if (index == parts.lastIndex) "Завершить" else "Дальше"
        paused -> "Продолжить"
        else -> "Пауза"
    }

    internal fun togglePlayback() {
        if (awaitingNext) advance(false) else pause(!paused)
    }
    var background by mutableStateOf(false)
        private set
    var playbackMs by mutableIntStateOf(0)
        private set
    private val seek = java.util.concurrent.atomic.AtomicInteger(-1)
    private var steps: Channel<Int>? = null
    fun stepLine(delta: Int) {
        if (!background || !busy || whole || (delta != -1 && delta != 1)) return
        paused = false
        steps?.trySend(delta)
    }

    fun jump(delta: Int) {
        if (whole && busy) seek.set(playbackWindow(parts, duration).seek(playbackMs,delta))
    }
    fun pause(value: Boolean) {
        if (!background || !busy) return
        paused = value
        if (paused && whole) { resumeMs = playbackMs; persist() }
        PlayerService.refresh(this)
    }
    fun setDelay(value: Int) {
        timer = value
        prefs.edit().putInt("timer", value).apply()
        if (value > 0) automatic = false
    }
    fun finishCapture() { recorded = true }
    fun record(replaceText: Boolean = false) {
        if (busy || hasAudio || (draft && !replaceText) ||
            parts.isNotEmpty() || !RelayService.controller.reservePractice()) return
        message = 0
        recording = true
        recorded = false
        busy = true
        seconds = 0
        operation = viewModelScope.launch {
            try {
                val audio = withContext(Dispatchers.IO) {
                    capture(app.getSystemService(AudioManager::class.java), { recorded }, recordingLimit) { seconds = it }
                }
                val overview = withContext(Dispatchers.Default) { recordingPeaks(audio,2400) }
                // Only replace the confirmed draft after a successful recording.
                originalText = null
                text = ""
                saveDraft()
                samples = audio
                peaks = overview
                fromRecorder = true
                name = app.getString(R.string.my_recording)
                parts = listOf(Fragment("", 0, duration))
                cursor = duration / 2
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
        saveDraft()
        if (recording) finishCapture() else if (!preparing && !background) stop()
    }

    internal var originalText by mutableStateOf<String?>(null)
        private set

    internal fun editText(value: String) {
        if (value.length > MAX_TEXT || '\u0000' in value) {
            message = if (value.length > MAX_TEXT) R.string.too_long else R.string.import_error
            return
        }
        originalText = null
        message = 0
        text = value
    }

    internal fun separateSentences() {
        if (busy || parts.isNotEmpty() || text.isBlank()) return
        val original = text
        busy = true
        progress = 1
        stage = Stage.Split
        operation = viewModelScope.launch {
            try {
                val split = withContext(Dispatchers.Default) { sentenceLines(original) }
                if (split.length > MAX_TEXT) message = R.string.too_long
                else if (split != original) {
                    originalText = original
                    text = split
                }
            } finally {
                stage = Stage.Edit
                busy = false
                progress = if (isActive) 100 else 0
            }
        }
    }

    private val store = MaterialStore(java.io.File(app.noBackupFilesDir, "materials-v1"))
    private var activeId: String? = null
    private var fromRecorder = false
    private var resumeMs = 0
    private var history = History()
    internal var catalog by mutableStateOf(emptyList<MaterialInfo>())
        private set
    internal var deleted by mutableStateOf<MaterialInfo?>(null)
        private set
    internal var saving by mutableStateOf(false)
        private set
    internal var unsaved by mutableStateOf(false)
        private set
    internal var cursor by mutableIntStateOf(0)
        private set
    var name by mutableStateOf("")
        private set
    internal val inMemoryRecording get() = fromRecorder && activeId == null && hasAudio
    internal val draft get() = parts.isEmpty() && text.isNotEmpty()
    internal val current get() = Revision(parts,index,cursor)
    internal val canUndo get() = history.canUndo
    internal val canRedo get() = history.canRedo
    internal val editing get() = parts.isNotEmpty() || draftSource != DraftSource.List
    private var purgeJob: Job? = null
    private var revision = 0L

    init {
        viewModelScope.launch {
            try {
                catalog = withContext(MaterialStore.io) { store.cleanTrash(); store.list() }
            } catch (_: Exception) { message = R.string.material_error }
        }
    }

    private fun updateInfo(info: MaterialInfo) {
        catalog = listOf(info) + catalog.filterNot { it.id == info.id }
    }
    private fun persist(create: Boolean = false) {
        if (parts.isEmpty()) return
        val id = activeId ?: if (create) java.util.UUID.randomUUID().toString() else return
        val audio = if (create) samples else null
        val info = MaterialInfo(id, name, duration, parts.size, index, cursor, fromRecorder, resumeMs)
        val snapshot = Material(info,parts)
        val token = ++revision
        if (create) saving = true
        viewModelScope.launch {
            try {
                withContext(MaterialStore.io) { store.write(snapshot, audio) }
                if (create) activeId = id
                updateInfo(info)
                if (revision == token) unsaved = false
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (revision == token) {
                    message = R.string.material_error
                    unsaved = true
                }
            } finally {
                if (create) saving = false
            }
        }
    }
    internal fun saveMaterial() {
        if (!saving && !busy) persist(activeId == null)
    }

    private fun catalogAction(action: suspend () -> Unit) {
        if (saving || busy) return
        saving = true
        message = 0
        viewModelScope.launch {
            try { action() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { message = R.string.material_error }
            finally { saving = false }
        }
    }

    internal fun rename(info: MaterialInfo, title: String) {
        val value = title.trim().take(120)
        if (value.isBlank()) return
        catalogAction {
            withContext(MaterialStore.io) { store.rename(info.id,value) }
            updateInfo(info.copy(title = value))
        }
    }

    internal fun delete(info: MaterialInfo) = catalogAction {
        purgeJob?.cancel()
        val previous = deleted
        withContext(MaterialStore.io) {
            previous?.let { store.purge(it.id) }
            store.hide(info.id)
        }
        catalog = catalog.filterNot { it.id == info.id }
        deleted = info
        purgeJob = viewModelScope.launch {
            delay(6500)
            deleted = null
            try { withContext(MaterialStore.io) { store.purge(info.id) } }
            catch (_: java.io.IOException) { message = R.string.material_error }
            catch (_: IllegalStateException) { message = R.string.material_error }
        }
    }

    internal fun undoDelete() {
        val info = deleted ?: return
        catalogAction {
            purgeJob?.cancel()
            withContext(MaterialStore.io) { store.restore(info.id) }
            deleted = null
            updateInfo(info)
        }
    }

    internal fun open(info: MaterialInfo, playNow: Output? = null) {
        if (busy || saving || editing) return
        message = 0
        busy = true
        stage = Stage.Import
        progress = 1
        operation = viewModelScope.launch {
            try {
                val (doc, audio, overview) = withContext(MaterialStore.io) {
                    val doc = store.read(info.id)
                    val audio = store.audio(doc.info)
                    Triple(doc,audio,audio?.let { recordingPeaks(it,2400) } ?: FloatArray(0))
                }
                samples = audio
                peaks = overview
                parts = doc.parts
                name = doc.info.title
                activeId = info.id
                fromRecorder = doc.info.recorded
                index = doc.info.index
                cursor = doc.info.position
                resumeMs = doc.info.resumeMs
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) { message = R.string.material_error }
            finally { stage = Stage.Edit; busy = false }
            if (playNow != null && message == 0) play(playNow, singleRecording && parts[0].pause == 0)
        }
    }

    internal fun change(next: Revision) {
        if (busy || saving || current == next) return
        history.save(current)
        applyRevision(next)
    }
    private fun applyRevision(next: Revision) {
        parts = next.lines
        index = next.index
        cursor = next.cursor
        resumeMs = 0
        stage = Stage.Edit
        persist()
    }
    internal fun undo() { if (!busy && !saving) history.undo(current)?.let(::applyRevision) }
    internal fun redo() { if (!busy && !saving) history.redo(current)?.let(::applyRevision) }
    internal fun seekEditor(ms: Int) {
        if (busy || saving) return
        cursor = ms.coerceIn(0,duration)
        if (singleRecording) resumeMs = (cursor - parts.first().start).coerceAtLeast(0)
        stage = Stage.Edit
        index = parts.indexOfFirst { cursor < it.end }.let { if (it < 0) parts.lastIndex else it }
        persist()
    }
    internal fun changePart(replacement: List<Fragment>) {
        if (replacement.isEmpty()) return
        change(current.copy(lines = parts.take(index) + replacement + parts.drop(index+1)))
    }

    fun receiveSharedText(value: String): Boolean {
        if (busy || saving || inMemoryRecording || unsaved || draft || value.isBlank() ||
            value.length > MAX_TEXT || '\u0000' in value) return false
        reset()
        draftSource = DraftSource.Text
        editText(value)
        separateSentences()
        return true
    }

    fun reset() {
        if (busy || saving) return
        revision++
        history = History()
        activeId = null
        fromRecorder = false
        unsaved = false
        cursor = 0
        resumeMs = 0
        originalText = null
        draftSource = DraftSource.List
        stage = Stage.Edit
        whole = false
        text = ""
        name = ""
        progress = 0
        parts = emptyList()
        samples = null
        peaks = FloatArray(0)
        message = 0
        index = 0
        saveDraft()
    }

    fun openWhole() {
        if (busy || duration <= 0 || text.isNotBlank() || parts.isNotEmpty()) return
        parts = listOf(Fragment("",0,duration))
        progress = 100
        message = 0
    }

    fun prepareText() {
        if (busy) return
        if (parts.isNotEmpty()) return
        val source = text
        val length = duration
        message = 0
        busy = true
        progress = 1
        stage = Stage.Split
        operation = viewModelScope.launch {
            try {
                val lines = withContext(Dispatchers.Default) { userLines(source,length) }
                if (lines.isEmpty()) message = R.string.empty_text else {
                    parts = lines
                    name = lines.first().text.take(80)
                    persist(create = true)
                    saveDraft()
                    message = 0
                    progress = 100
                }
            } catch (_: IllegalArgumentException) {
                message = R.string.too_many_lines
            } finally {
                progress = if (message == 0 && isActive) 100 else 0
                stage = Stage.Edit
                busy = false
            }
        }
    }

    fun select(index: Int) {
        if (!busy && index in parts.indices) {
            this.index = index
            cursor = parts[index].start
            persist()
            stage = Stage.Edit
        }
    }

    fun import(uri: Uri, audio: Boolean) {
        if (busy || saving || parts.isNotEmpty()) return
        busy = true
        progress = 1
        message = 0
        stage = Stage.Import
        operation = viewModelScope.launch {
            try {
                if (audio) {
                    val filename = withContext(Dispatchers.IO) {
                        runCatching {
                            val key = android.provider.OpenableColumns.DISPLAY_NAME
                            app.contentResolver.query(uri, arrayOf(key), null, null, null)?.use {
                                if (it.moveToFirst()) it.getString(0) else null
                            }
                        }.getOrNull() ?: "Аудио"
                    }
                    val decoded = withContext(Dispatchers.IO) { decodeAudio(app, uri, ::report) }
                    val overview = withContext(Dispatchers.Default) { recordingPeaks(decoded, 2400) }
                    samples = decoded
                    peaks = overview
                    name = displayTitle(filename).ifBlank { app.getString(R.string.audio_tile) }
                    require(duration > 0)
                    parts = listOf(Fragment("",0,duration))
                    cursor = duration / 2
                    persist(create = true)
                } else {
                    val imported = runInterruptible(Dispatchers.IO) {
                        checkNotNull(app.contentResolver.openInputStream(uri)).use(::readExerciseText)
                    }
                    if (imported.isBlank()) message = R.string.empty_text else editText(imported)
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                message = (e as? AudioFault)?.messageId ?: R.string.import_error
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
        operation?.cancel()
    }

    fun onDevice(route: Output?) {
        if (output != null && route != output) stop(R.string.lost)
    }

    fun advance(replay: Boolean) {
        if (commands?.trySend(replay)?.isSuccess == true) paused = false
    }

    fun play(route: Output, continuous: Boolean = false) {
        if (saving || busy || parts.isEmpty() || !RelayService.controller.reservePractice()) return
        seek.set(-1)
        playbackMs = 0
        whole = continuous && hasAudio
        background = whole || !automatic || parts.none { it.pause == 0 }
        paused = false
        steps = if (!whole && background) Channel(Channel.CONFLATED) else null
        waiting = false
        if (stage == Stage.Complete) { index = 0; cursor = parts.first().start }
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
                    val window = playbackWindow(parts, duration)
                    val endSample = if (window.end == duration) original.size else window.end * SAMPLES_PER_MS
                    withContext(Dispatchers.IO) {
                        var offset = resumeMs.takeIf { it in 0 until window.duration } ?: 0
                        do {
                            playPart(manager, route, original, (window.start + offset) * SAMPLES_PER_MS, endSample,
                                moved = { playbackMs = (it - window.start).coerceIn(0,window.duration) },
                                seeking = { seek.get() >= 0 }, paused = { paused })
                            offset = seek.getAndSet(-1)
                            if (offset >= 0) playbackMs = offset
                        } while (offset >= 0)
                    }
                } else playWithSteps(index, parts.lastIndex, steps, play = { position ->
                    index = position
                    cursor = parts[position].start
                    persist()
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
                    renderedMs = (end - start) / SAMPLES_PER_MS
                    Haptics.line(app)
                    withContext(Dispatchers.IO) { playPart(manager, route, pcm, start, end) { paused } }
                }, awaitReplay = { awaitAnswer(manager) })
                stage = Stage.Complete
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                message = (error as? AudioFault)?.messageId ?: R.string.audio_error
            } finally {
                steps?.close()
                steps = null
                if (message == R.string.lost) Haptics.lost(app)
                PlayerService.finish(this@Practice)
                background = false
                paused = false
                waiting = false
                runCatching { narrator?.close() }
                runCatching { focus?.close() }
                if (stage != Stage.Complete) {
                    stage = Stage.Edit
                    if (whole) {
                        resumeMs = playbackMs
                        cursor = (parts.first().start + playbackMs).coerceIn(0,duration)
                    }
                } else {
                    index = 0
                    resumeMs = 0
                    cursor = parts.first().start
                }
                persist()
                output = null
                busy = false
                RelayService.controller.releasePractice()
                if (whole && stage==Stage.Complete && inMemoryRecording && settings.getBoolean("eraseOnPlay",false)) reset()
            }
        }
    }

    private suspend fun awaitAnswer(manager: AudioManager): Boolean {
        val actions = Channel<Boolean>(1)
        commands = actions
        try {
            waiting = true
            PlayerService.refresh(this)
            val time = waitMs
            if (time > 0) {
                stage = Stage.Repeat
                var left = time
                while (left > 0) {
                    seconds = (left + 999) / 1000
                    val tick = minOf(left,100)
                    val command = withTimeoutOrNull(tick.toLong()) { actions.receive() }
                    if (command != null) return command
                    if (!paused) left -= tick
                }
                return false
            }
            if (automatic && !app.allowed(Manifest.permission.RECORD_AUDIO)) automatic = false
            val voice = automatic && parts[index].pause == 0
            if (voice) stage = Stage.OpeningMic
            return awaitReply(actions, voice, manual = { stage = Stage.Manual }) {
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

// An interrupted track must close before a new one verifies the Bluetooth route.
internal suspend fun playWithSteps(
    first: Int, last: Int, steps: ReceiveChannel<Int>?,
    play: suspend (Int) -> Unit, awaitReplay: suspend () -> Boolean,
) {
    if (steps == null) return playSequence(first, last, play, awaitReplay)
    coroutineScope {
        var line = first
        while (line <= last) {
            ensureActive()
            val active = async {
                play(line)
                if (awaitReplay()) 0 else 1
            }
            val movement = select<Int> {
                steps.onReceive { delta ->
                    active.cancelAndJoin()
                    delta
                }
                active.onAwait { it }
            }
            line = (line + movement).coerceAtLeast(0)
        }
    }
}
