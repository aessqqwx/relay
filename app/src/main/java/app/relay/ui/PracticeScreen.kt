package app.relay.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Add
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.relay.R
import app.relay.bluetooth.Output
import app.relay.practice.*
import kotlin.math.roundToInt

@Composable
fun PracticeScreen(practice: Practice, selected: Output?, choose: () -> Unit,
                   auto: (Boolean) -> Unit, file: (Boolean) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val mic = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) practice.record()
        else android.widget.Toast.makeText(context, "Для записи нужен микрофон", android.widget.Toast.LENGTH_SHORT).show()
    }
    var reference by remember { mutableStateOf(false) }
    if (reference) {
        var poem by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { reference = false }, title = { Text("Оригинал стиха") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Detail("Вставь строки в порядке чтения, включая название, если оно звучит. Время оценим по паузам и длине строк. Проверь разметку перед запуском.")
                    OutlinedTextField(poem, { poem = it.take(MAX_TEXT) },minLines = 4,maxLines = 9)
                }
            },
            confirmButton = { TextButton({ reference = false; practice.recognize(poem) }, enabled = poem.isNotBlank()) { Text("Разметить") } },
            dismissButton = { TextButton({ reference = false }) { Text("Отмена") } })
    }
    var edit by remember { mutableIntStateOf(-1) }
    var lines by remember { mutableStateOf(false) }
    if (lines) LineEditor(practice) { lines = false }
    var remove by remember { mutableStateOf(false) }
    if (remove) AlertDialog(
        onDismissRequest = { remove = false },
        title = { Text("Закрыть файл?") },
        text = { Text("Разметка исчезнет из Relay. Исходный файл останется на телефоне.") },
        confirmButton = { TextButton({ remove = false; practice.remove() }) { Text("Закрыть файл") } },
        dismissButton = { TextButton({ remove = false }) { Text(label(R.string.cancel)) } }
    )
    if (edit in practice.parts.indices) {
        EditDialog(practice, edit) { edit = -1 }
    }
    when {
        practice.recording -> Body {
            Title("Идёт запись")
            Glass(Modifier.fillMaxWidth()) {
                Title("%02d:%02d".format(practice.seconds / 60, practice.seconds % 60))
            }
            Detail("Встроенный микрофон · до 5 минут. При сворачивании запись завершится.")
            Primary("Завершить запись", stop = true) { practice.finishCapture() }
            Secondary("Отменить") { practice.stop() }
        }
        practice.preparing -> Body {
            Title("По строкам")
            WorkProgress(practice)
            Detail(label(R.string.processing_notice))
            Secondary(label(R.string.cancel)) { practice.stop() }
        }
        practice.stage == Stage.Complete -> Body {
            Title(label(R.string.finished))
            if (selected == null) Primary(label(R.string.choose), click = choose)
            else Primary(label(R.string.start_again)) { practice.play(selected, practice.whole) }
            Secondary("К строкам") { practice.select(0) }
        }
        practice.busy && practice.parts.isNotEmpty() -> Body {
            val part = practice.parts[practice.index]
            if (practice.whole) {
                Title("Запись целиком")
                Detail(practice.name)
                WavePlayer(practice)
                Secondary("Остановить") { practice.stop() }
                return@Body
            }
            Detail(label(R.string.part, practice.index + 1, practice.parts.size), Accent)
            if (practice.hasAudio) Glass(Modifier.fillMaxWidth()) { RecordingPreview(practice, part) }
            else LinearProgressIndicator(progress = { (practice.index + 1f) / practice.parts.size },
                modifier = Modifier.fillMaxWidth())
            Title(label(when (practice.stage) {
                Stage.Play -> R.string.playing
                Stage.OpeningMic -> R.string.opening_mic
                Stage.Speaking -> R.string.speaking
                else -> R.string.repeat_now
            }))
            if (part.text.isNotBlank()) Text(part.text, fontSize = 26.sp, lineHeight = 34.sp)
            if (part.end != 0) Detail(label(R.string.range, part.start / 1000f, part.end / 1000f))
            if (!practice.automatic) {
                if (practice.timer > 0 && practice.waiting) Title("${practice.seconds} с")
                Secondary(if (practice.paused) "Продолжить" else "Пауза") { practice.pause(!practice.paused) }
            }
            if (practice.stage != Stage.Play) {
                if (practice.stage == Stage.Manual) Detail(label(R.string.manual_notice))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        Secondary(label(R.string.again)) { practice.advance(true) }
                    }
                    Box(Modifier.weight(1.15f)) {
                        Primary(label(if (practice.index == practice.parts.lastIndex) R.string.finish else R.string.next)) {
                            practice.advance(false)
                        }
                    }
                }
            }
            Secondary(label(R.string.stop)) { practice.stop() }
        }
        practice.parts.isEmpty() -> Body {
            var input by remember { mutableStateOf(practice.text.isNotEmpty()) }
            if (practice.count > 0) TextButton({ practice.switchTo(practice.count - 1) }) {
                Text("Вернуться к файлам (${practice.count})")
            }
            Title(label(R.string.practice))
            Detail(label(R.string.practice_hint))
            if (practice.message != 0) Detail(label(practice.message), Coral)
            if (!input) Glass(Modifier.fillMaxWidth()) { PauseIllustration() }
            Primary(label(R.string.recording)) { file(true) }
            Secondary("Записать голос") { mic.launch(android.Manifest.permission.RECORD_AUDIO) }
            Detail("Диктофон хранит запись в памяти до закрытия файла или приложения.")
            Detail(label(R.string.text_file_hint))
            HorizontalDivider(color = Line)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.weight(1f)) {
                    Secondary(label(if (input) R.string.hide_text else R.string.paste_text)) { input = !input }
                }
                Box(Modifier.weight(1f)) { Secondary(label(R.string.file)) { file(false) } }
            }
            if (input) {
                OutlinedTextField(practice.text, { practice.text = it.take(MAX_TEXT) },
                    minLines = 4, maxLines = 8, modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text(label(R.string.enter)) })
                Primary(label(R.string.prepare), practice.text.isNotBlank()) { practice.prepareText() }
            }
        }
        else -> key(practice.slot) {
            LazyColumn(Modifier.fillMaxSize().pointerInput(practice.slot, practice.count) {
                var distance = 0f
                val threshold = 52.dp.toPx()
                detectHorizontalDragGestures(
                    onDragStart = { distance = 0f },
                    onDragEnd = {
                        if (distance > threshold) practice.switchTo(practice.slot - 1)
                        if (distance < -threshold) practice.switchTo(practice.slot + 1)
                    }
                ) { change, dx -> change.consume(); distance += dx }
            }, contentPadding = PaddingValues(16.dp, 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { Title(label(R.string.header)) }
                        IconButton({ practice.add() }, enabled = practice.count < 3) {
                            Icon(Icons.Default.Add, label(R.string.reset), tint = if (practice.count < 3) Accent else Faint)
                        }
                        IconButton({ remove = true }) { Icon(Icons.Default.Delete, "Закрыть файл") }
                    }
                    Glass(Modifier.fillMaxWidth()) { FileStrip(practice) }
                    if (!practice.hasAudio) Secondary("Расставить паузы") { lines = true }
                    if (practice.count == 3) {
                        Detail("Открыты три файла. Закрой один, чтобы добавить новый.")
                    }
                    if (practice.message != 0) Detail(label(practice.message), Coral)
                    if (practice.hasAudio) RecordingPreview(practice, practice.parts[practice.index])
                    Entry(selected?.name ?: label(R.string.choose), label(R.string.practice_devices), click = choose)
                    if (practice.hasAudio && selected != null) {
                        Primary("Слушать целиком") { practice.play(selected, true) }
                    }
                    Detail("После строки")
                    Options(listOf("Вручную","Таймер","Голос"), if (practice.timer > 0) 1 else if (practice.automatic) 2 else 0) {
                        practice.setDelay(if (it == 1) 4 else 0)
                        auto(it == 2)
                    }
                    if (practice.timer > 0) {
                        Detail("Пауза ${practice.timer} с · без микрофона",Accent)
                        Slider(practice.timer.toFloat(), { practice.setDelay(it.roundToInt()) }, valueRange = 1f..20f, steps = 18)
                    } else if (practice.automatic) Detail("Держи телефон рядом. При сворачивании микрофон отключится.")

                    if (selected != null) Primary(label(R.string.play, practice.index + 1)) { practice.play(selected) }
                    if (practice.hasAudio) {
                        Secondary("Вставить оригинал стиха") { reference = true }
                        if (!practice.transcribed) {
                            Setting("Русская речь", "Выключи для автоопределения языка", practice.russian, practice::language)
                            Detail(label(if (practice.parts.size == 1) R.string.single_line else R.string.silence_notice))
                            Secondary(label(R.string.recognize), click = practice::recognize)
                        } else {
                            Secondary(label(R.string.use_pauses), click = practice::usePauses)
                        }
                    }
                    Detail(label(R.string.part, practice.index + 1, practice.parts.size), Accent)
                }
            }
            itemsIndexed(practice.parts) { i, part ->
                if (part.newStanza) Spacer(Modifier.height(20.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).clickable { practice.select(i) }.padding(vertical = 10.dp)) {
                        Text(label(R.string.chunk, i + 1), color = if (i == practice.index) Accent else Faint,
                            fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        if (part.text.isNotEmpty()) Text(part.text, fontSize = 17.sp, lineHeight = 23.sp)
                        if (part.end > 0) Detail(label(R.string.range, part.start / 1000f, part.end / 1000f))
                    }
                    TextButton(onClick = { edit = i }) { Text(label(R.string.adjust)) }
                }
                HorizontalDivider(color = Line)
            }
            }
        }
    }
}

// Illustrates the pause between two lines before any recording is loaded.
@Composable
private fun PauseIllustration() {
    val accent = Accent
    val levels = remember { intArrayOf(2, 4, 3, 7, 11, 16, 7, 6, 12, 8, 3, 7, 13, 18, 12, 4, 9, 6, 2, 1) }
    Canvas(Modifier.fillMaxWidth().height(155.dp)) {
        val step = size.width / 52
        repeat(2) { side ->
            levels.forEachIndexed { index, value ->
                val x = step * (if (side == 0) index + 1 else index + 32)
                val h = value * size.height / 52f
                drawLine(if (side == 0) accent else Faint, Offset(x, center.y - h), Offset(x, center.y + h),
                    step * 0.55f, StrokeCap.Round)
            }
            val x = center.x + (side * 2 - 1) * step
            drawLine(Paper, Offset(x, center.y - 14.dp.toPx()), Offset(x, center.y + 14.dp.toPx()),
                step, StrokeCap.Round)
        }
    }
}

@Composable
private fun RecordingPreview(practice: Practice, part: Fragment) {
    val accent = Accent
    val peaks = practice.peaks
    val duration = practice.duration.coerceAtLeast(1)
    if (peaks.isEmpty()) return
    Canvas(Modifier.fillMaxWidth().height(76.dp)) {
        val step = size.width / peaks.size
        val start = part.start.toFloat() / duration * peaks.size
        val end = part.end.toFloat() / duration * peaks.size
        peaks.forEachIndexed { i, peak ->
            val x = step * (i + 0.5f)
            val h = 1.dp.toPx() + peak * size.height * 0.46f
            drawLine(if (i + 1 > start && i < end) accent else Line,
                Offset(x, center.y - h), Offset(x, center.y + h), step * 0.63f, StrokeCap.Round)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditDialog(practice: Practice, i: Int, close: () -> Unit) {
    val part = practice.parts[i]
    val next = practice.parts.getOrNull(i + 1)
    val timed = part.end > 0
    var field by remember { mutableStateOf(TextFieldValue(part.text, TextRange(part.text.length / 2))) }
    var lower by remember { mutableIntStateOf(part.start) }
    var upper by remember { mutableIntStateOf(part.end) }
    var cut by remember { mutableIntStateOf((lower + upper) / 2) }
    val current = part.copy(text = field.text, start = lower, end = upper)
    val marked = remember(field.text, lower, upper) { markedLines(current, field.text) }
    val point = if (timed) cut else field.selection.start
    val canDivide = if (timed) point in lower + 1 until upper else
        field.text.take(point).isNotBlank() && field.text.drop(point).isNotBlank()
    AlertDialog(
        onDismissRequest = close,
        title = { Text(label(R.string.edit)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(field, { field = it }, minLines = 3, maxLines = 7,
                    label = { Text(label(R.string.edit_audio)) })
                if (field.text.isNotBlank()) {
                    val pos = field.selection.start
                    TextButton(enabled = field.text.take(pos).isNotBlank() && field.text.drop(pos).isNotBlank() &&
                        !field.text[pos - 1].isHighSurrogate(), onClick = {
                        field = TextFieldValue(field.text.take(pos) + "\n" + field.text.drop(pos), TextRange(pos + 1))
                    }) { Text("Пауза в месте курсора") }
                    Detail(if (timed) "Каждая строка — отдельный фрагмент. Время оценим по длине текста. Для точного разреза используй ползунок."
                        else "Поставь курсор между словами. Каждая новая строка добавит паузу.")
                }
                if (timed) {
                    val min = practice.parts.getOrNull(i - 1)?.end ?: 0
                    val max = next?.start ?: practice.duration
                    Detail(label(R.string.range, lower / 1000f, upper / 1000f))
                    RangeSlider(lower.toFloat()..upper.toFloat(), {
                        val from = it.start.roundToInt()
                        val to = it.endInclusive.roundToInt()
                        if (to > from) {
                            lower = from
                            upper = to
                            cut = cut.coerceIn(lower, upper)
                        }
                    }, valueRange = min.toFloat()..max.toFloat())
                    Detail(label(R.string.cut_audio, cut / 1000f))
                    Slider(cut.toFloat(), { cut = it.roundToInt() }, valueRange = lower.toFloat()..upper.toFloat())
                } else Detail(label(R.string.cut_hint))
                TextButton(enabled = canDivide && marked.size <= 1, onClick = {
                    practice.replace(i, 1, splitPart(current, point))
                    close()
                }) { Text(label(R.string.divide)) }
                if (next != null && marked.size <= 1) TextButton(onClick = {
                    val merged = current.copy(text = (field.text + " " + next.text).trim(), end = next.end)
                    practice.replace(i, 2, listOf(merged))
                    close()
                }) { Text(label(R.string.merge)) }
            }
        },
        confirmButton = {
            TextButton(enabled = timed || field.text.isNotBlank(), onClick = {
                practice.replace(i, 1, marked.ifEmpty { listOf(current) })
                close()
            }) { Text(if (marked.size > 1) "Сохранить · ${marked.size}" else label(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = close) { Text(label(R.string.cancel)) } },
    )
}

@Composable
internal fun WorkProgress(practice: Practice) {
    val value = practice.progress
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label(if (practice.stage == Stage.Import) R.string.importing else R.string.decoding),
                Modifier.weight(1f), fontWeight = FontWeight.Bold)
            Text(label(R.string.percent, value), color = Accent)
        }
        LinearProgressIndicator(progress = { value / 100f }, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun FileStrip(practice: Practice) {
    val pos = practice.slot
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton({ practice.switchTo(pos - 1) }, enabled = pos > 0) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Предыдущий файл")
        }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(practice.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold)
            Text("Файл ${pos + 1} из ${practice.count}   ·   ${practice.parts.size} фр.   ·   100%",
                color = Accent, fontSize = 12.sp)
        }
        IconButton({ practice.switchTo(pos + 1) }, enabled = pos + 1 < practice.count) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Следующий файл")
        }
    }
}

@Composable
private fun LineEditor(practice: Practice, close: () -> Unit) {
    var field by remember {
        mutableStateOf(TextFieldValue(practice.parts.joinToString("\n") { if (it.newStanza) "\n" + it.text else it.text }))
    }
    val pos = field.selection.start
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Паузы между строками") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Detail("Каждая строка звучит отдельно. Удали перенос, чтобы соединить две строки.")
                OutlinedTextField(field, { if (it.text.length <= MAX_TEXT * 2) field = it },
                    minLines = 4, maxLines = 10, modifier = Modifier.fillMaxWidth())
                Secondary("Пауза в месте курсора", pos > 0 && pos < field.text.length &&
                    !field.text[pos - 1].isHighSurrogate()) {
                    field = TextFieldValue(field.text.take(pos) + "\n" + field.text.drop(pos), TextRange(pos + 1))
                }
            }
        },
        confirmButton = {
            TextButton(enabled = field.text.isNotBlank(), onClick = {
                var stanza = false
                val lines = mutableListOf<Fragment>()
                field.text.lineSequence().forEach { line ->
                    if (line.isBlank()) stanza = lines.isNotEmpty() else {
                        lines += Fragment(line.trim(), newStanza = stanza)
                        stanza = false
                    }
                }
                practice.replace(0, practice.parts.size, lines)
                close()
            }) { Text(label(R.string.save)) }
        },
        dismissButton = { TextButton(close) { Text(label(R.string.cancel)) } }
    )
}
