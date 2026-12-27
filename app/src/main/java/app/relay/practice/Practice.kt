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
internal enum class DraftSource { Text, File, Recorder }

class Practice(private val app: Application) : AndroidViewModel(app) {
    private val settings = app.getSharedPreferences("public",0)
    // Keep the selected input while the draft UI is replaced by progress or permission pages.
    internal var draftSource by mutableStateOf(DraftSource.Text)
    var text by mutableStateOf(if (settings.getBoolean("draft", false)) settings.getString("draftText","").orEmpty() else "")
    val recordingLimit get() = settings.getInt("minutes", 5).coerceIn(1, 5)
    fun saveDraft() {
        if (settings.getBoolean("draft",false)) settings.edit().putString("draftText", if(parts.isEmpty()) text else "").apply()
    }
    val recordingBytes get() = saved.filter { it.uri==null }.sumOf { it.pcm?.size ?: 0 } * 2 +
        if(inMemoryRecording) (samples?.size ?: 0)*2 else 0
    fun clearRecordings() {
        if(busy || libraryWorking) return
        val before = saved.take(slot).count { it.pcm!=null && it.uri==null }
        saved.removeAll { it.pcm!=null && it.uri==null }
        slot=(slot-before).coerceAtLeast(0)
        if(inMemoryRecording) remove()
    }
    fun clearDocuments() {
        if(busy || libraryWorking) return
        saved.clear()
        reset()
        catalog=null
    }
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
    internal val awaitingNext get() = background && waiting && timer == 0 && !whole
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
        PlayerService.refresh(this)
    }
    fun setDelay(value: Int) {
        timer = value
        prefs.edit().putInt("timer", value).apply()
        if (value > 0) automatic = false
    }
    fun finishCapture() { recorded = true }
    fun record(replaceText: Boolean = false) {
        if (busy || libraryWorking || hasAudio || (draft && !replaceText) ||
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
                notice = null
                saveDraft()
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
        saveDraft()
        if (recording) finishCapture() else if (!preparing && !background) stop()
    }

    // A grant is retained only after the user explicitly saves an imported file.
    private val library = Library(app)
    private var documentGeneration = 0L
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

    private var source by mutableStateOf<Uri?>(null)
    internal var libraryId by mutableStateOf<String?>(null)
        private set
    internal val inMemoryRecording get() = hasAudio && source == null
    internal val draft get() = parts.isEmpty() && (hasAudio || text.isNotEmpty())
    internal val openTitles get() = saved.map { it.name }.toMutableList().apply {
        if (parts.isNotEmpty()) add(slot, name)
    }
    internal var catalog by mutableStateOf<List<LibraryItem>?>(null)
        private set
    internal var libraryWorking by mutableStateOf(false)
        private set
    internal var notice by mutableStateOf<String?>(null)
        private set

    fun receiveSharedText(value: String): Boolean {
        if (busy || libraryWorking || draft || count >= 3 || value.isBlank() ||
            value.length > MAX_TEXT || '\u0000' in value) return false
        add()
        editText(value)
        separateSentences()
        return true
    }

    private fun updateLibrary(block: suspend () -> Unit) {
        if (libraryWorking) return
        libraryWorking = true
        notice = null
        viewModelScope.launch {
            try {
                block()
                catalog = withContext(Dispatchers.IO) { library.list() }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: SecurityException) {
                notice = "Не удалось сохранить доступ к аудио. Выбери файл из памяти телефона."
            } catch (_: Exception) {
                notice = "Не удалось обновить библиотеку. Проверь доступ к файлу и свободное место."
            } finally {
                libraryWorking = false
            }
        }
    }

    internal fun reloadLibrary() { catalog=null; loadCatalog() }
    internal fun loadCatalog() {
        if (catalog == null) updateLibrary {}
    }

    internal fun saveToLibrary(title: String) {
        if (busy || parts.isEmpty() || inMemoryRecording || title.isBlank()) return
        val lines = parts
        val generation = documentGeneration
        val item = LibraryItem(libraryId ?: java.util.UUID.randomUUID().toString(),
            title.trim().take(100), source?.toString(), duration, lines.size, index)
        updateLibrary {
            withContext(Dispatchers.IO) { library.save(item, lines) }
            if (documentGeneration == generation) {
                libraryId = item.id
                name = item.name
                notice = if (parts === lines) "Сохранено в библиотеке" else "Есть несохранённые изменения"
            }
        }
    }

    internal fun deleteFromLibrary(item: LibraryItem) {
        if (busy) return
        updateLibrary {
            withContext(Dispatchers.IO) { library.remove(item) }
            if (libraryId == item.id) libraryId = null
            saved.forEachIndexed { i, document ->
                if (document.id == item.id) saved[i] = document.copy(id = null)
            }
        }
    }

    internal fun openFromLibrary(item: LibraryItem): Boolean {
        if (busy || libraryWorking || draft) return false
        if (libraryId == item.id) return true
        val existing = saved.indexOfFirst { it.id == item.id }
        if (existing >= 0) {
            switchTo(if (parts.isNotEmpty() && existing >= slot) existing + 1 else existing)
            return true
        }
        if (count >= 3) return false
        add()
        busy = true
        progress = 1
        stage = Stage.Import
        operation = viewModelScope.launch {
            try {
                val lines = withContext(Dispatchers.IO) { library.read(item) }
                val uri = item.source?.let(Uri::parse)
                if (uri != null) {
                    val decoded = withContext(Dispatchers.IO) { decodeAudio(app, uri, ::report) }
                    require(decoded.size / SAMPLES_PER_MS == item.duration)
                    val overview = withContext(Dispatchers.Default) { recordingPeaks(decoded, 2400) }
                    peaks = overview
                    samples = decoded
                    source = uri
                }
                libraryId = item.id
                name = item.name
                parts = lines
                index = item.position
                progress = 100
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                notice = "Файл изменился или недоступен. Проверь его на телефоне."
            } finally {
                stage = Stage.Edit
                busy = false
            }
        }
        return true
    }

    internal var phrase by mutableStateOf<String?>(null)
        private set

    internal fun say(route: Output, value: String) {
        if (busy || !RelayService.controller.reservePractice()) return
        busy = true
        output = route
        phrase = value
        message = 0
        operation = viewModelScope.launch {
            val token = currentCoroutineContext()[Job]
            try {
                val manager = app.getSystemService(AudioManager::class.java)
                AudioFocus(manager) { if (token?.isActive == true) stop(R.string.focus_error) }.use {
                    it.acquire()
                    Narrator(app).use { voice ->
                        val pcm = withContext(Dispatchers.IO) { voice.render(value) }
                        withContext(Dispatchers.IO) { playPart(manager, route, pcm, 0, pcm.size) }
                    }
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                message = (error as? AudioFault)?.messageId ?: R.string.audio_error
            } finally {
                phrase = null
                output = null
                busy = false
                RelayService.controller.releasePractice()
            }
        }
    }

    // At most three decoded documents in memory. PCM is never serialized.
    private data class Document(
        val name: String, val lines: List<Fragment>, val pcm: ShortArray?,
        val overview: FloatArray, val position: Int, val uri: Uri?, val id: String?,
    )
    private val saved = mutableStateListOf<Document>()
    var slot by mutableIntStateOf(0)
        private set
    var name by mutableStateOf("")
        private set
    val count get() = saved.size + if (parts.isEmpty()) 0 else 1

    private fun park() {
        if (parts.isEmpty()) return
        saved.add(slot, Document(name, parts, samples, peaks, index, source, libraryId))
    }

    fun switchTo(target: Int) {
        if (busy || libraryWorking || draft || target !in 0 until count || (target == slot && parts.isNotEmpty())) return
        park()
        val document = saved.removeAt(target)
        documentGeneration++
        originalText = null
        text = ""
        slot = target
        whole = false
        name = document.name
        source = document.uri
        libraryId = document.id
        notice = null
        parts = document.lines
        samples = document.pcm
        peaks = document.overview
        index = document.position
        stage = Stage.Edit
        progress = 100
        message = 0
    }

    fun add() {
        if (busy || libraryWorking || draft || count >= 3) return
        park()
        reset()
    }

    fun remove() {
        if (busy || libraryWorking) return
        val target = minOf(slot, saved.lastIndex)
        reset()
        if (target >= 0) switchTo(target)
    }

    fun reset() {
        if (busy || libraryWorking) return
        draftSource = DraftSource.Text
        documentGeneration++
        originalText = null
        notice = null
        source = null
        libraryId = null
        stage = Stage.Edit
        slot = saved.size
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

    fun detachAudio() {
        if (busy || libraryWorking || parts.isNotEmpty()) return
        draftSource = DraftSource.Text
        name = ""
        samples = null
        peaks = FloatArray(0)
        source = null
        message = 0
        progress = 0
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
                    if (samples == null) name = lines.first().text.take(48)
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

    fun replace(start: Int, count: Int, replacements: List<Fragment>) {
        if (busy) return
        notice = null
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
        if (busy || parts.isNotEmpty()) return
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
                    name = filename
                    source = uri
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

    fun trim(i: Int, start: Int, end: Int) {
        if (busy) return
        notice = null
        parts = trimLine(parts,i,start,end,duration)
        index = i
    }

    var previewing by mutableStateOf(false)
        private set
    fun preview(route: Output, start: Int, end: Int) {
        val audio = samples ?: return
        if (busy || !RelayService.controller.reservePractice()) return
        output = route
        busy = true
        previewing = true
        message = 0
        operation = viewModelScope.launch {
            val token = currentCoroutineContext()[Job]
            try {
                val manager = app.getSystemService(AudioManager::class.java)
                AudioFocus(manager) { if (token?.isActive == true) stop(R.string.focus_error) }.use {
                    it.acquire()
                    withContext(Dispatchers.IO) { playPart(manager,route,audio,start * SAMPLES_PER_MS,end * SAMPLES_PER_MS) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = (e as? AudioFault)?.messageId ?: R.string.audio_error
            } finally {
                previewing = false
                output = null
                busy = false
                RelayService.controller.releasePractice()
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
        if (busy || parts.isEmpty() || !RelayService.controller.reservePractice()) return
        seek.set(-1)
        playbackMs = 0
        whole = continuous && hasAudio
        background = whole || !automatic
        paused = false
        steps = if (!whole && background) Channel(Channel.CONFLATED) else null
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
                    val window = playbackWindow(parts, duration)
                    val endSample = if (window.end == duration) original.size else window.end * SAMPLES_PER_MS
                    withContext(Dispatchers.IO) {
                        var offset = 0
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
                if (stage != Stage.Complete) stage = Stage.Edit
                output = null
                busy = false
                RelayService.controller.releasePractice()
                if (whole && stage==Stage.Complete && inMemoryRecording && settings.getBoolean("eraseOnPlay",false)) remove()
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
