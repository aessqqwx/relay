package app.relay.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.clipRect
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
    var track by remember { mutableIntStateOf(-1) }
    if (track in practice.parts.indices && practice.hasAudio) {
        TrackEditor(practice,track,selected) { track = -1 }
        return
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
            Title("Подготовка")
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
            if (practice.count > 0) TextButton({ practice.switchTo(practice.count - 1) }) {
                Text("Вернуться к файлам (${practice.count})")
            }
            Title("MP3 и текст")
            Detail("Выбери запись и вставь текст. Каждая непустая строка станет отдельным фрагментом.")
            if (practice.message != 0) Detail(label(practice.message), Coral)
            Glass(Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Detail(if (practice.hasAudio) "01   /   Файл готов" else "01   /   Аудио",Accent)
                    if (practice.hasAudio) Text(practice.name, maxLines=2)
                    Secondary(if (practice.hasAudio) "Заменить файл" else "Выбрать MP3") { file(true) }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Detail("02   /   Текст",Accent)
                Spacer(Modifier.weight(1f))
                TextButton({ file(false) }) { Text("Загрузить TXT") }
            }
            OutlinedTextField(practice.text, { practice.text = it.take(MAX_TEXT) },
                minLines = 4, maxLines = 8, modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Название\nПервая строка\nВторая строка") })
            Primary(if (practice.hasAudio) "Нарезать по строкам" else "Озвучить текст без MP3",
                practice.text.isNotBlank()) { practice.prepareText() }
            if (practice.hasAudio) Secondary("Открыть без нарезки") { practice.openWhole() }
            else Secondary("Записать голос") { mic.launch(android.Manifest.permission.RECORD_AUDIO) }
            Detail("MP3, M4A, AAC или WAV до 10 минут. Запись диктофона хранится только до закрытия.")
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
                        Box(Modifier.weight(1f)) { Title("Выполнено") }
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
                    if (practice.hasAudio) {
                        RecordingPreview(practice, practice.parts[practice.index])
                        Secondary("Изменить границы · строка ${practice.index+1}") { track = practice.index }
                        if (practice.parts.size > 1) Detail("Границы рассчитаны по длине строк. Проверь их перед прослушиванием.")
                    }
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

@Composable
internal fun TrackEditor(p: Practice, i: Int, route: Output?, close: () -> Unit) {
    val part = p.parts[i]
    val min = p.parts.getOrNull(i - 1)?.start?.plus(1) ?: 0
    val max = p.parts.getOrNull(i + 1)?.end?.minus(1) ?: p.duration
    var a by remember { mutableIntStateOf(part.start) }
    var b by remember { mutableIntStateOf(part.end) }
    var cursor by remember { mutableIntStateOf((a + b) / 2) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var viewCenter by remember { mutableFloatStateOf(cursor.toFloat()) }
    val span = ((max - min) / zoom).coerceAtLeast(1f)
    val left = (viewCenter - span/2).coerceIn(min.toFloat(), (max - span).coerceAtLeast(min.toFloat()))
    val ink = Accent
    val peaks = p.peaks
    val locked = p.previewing
    fun finish() { if (p.previewing) p.stop(); close() }
    androidx.activity.compose.BackHandler { finish() }
    Body {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BackButton { finish() }
            Text("Фрагмент ${i+1} из ${p.parts.size}",fontWeight = FontWeight.Bold)
        }
        if (part.text.isNotBlank()) Text(part.text, fontSize = 21.sp)
        Detail("Перетащи края выделения. Коснись волны, чтобы поставить точку разреза.")
        Row {
            Text("%.2f с".format(a/1000f),color=ink)
            Spacer(Modifier.weight(1f))
            Text("%.2f с".format(b/1000f),color=ink)
        }
        Canvas(Modifier.fillMaxWidth().height(154.dp)
            .pointerInput(left,span,locked) {
                detectTapGestures { point ->
                    if (!locked) cursor = (left + point.x / size.width * span).roundToInt().coerceIn(a,b)
                }
            }.pointerInput(zoom,locked) {
                var grip = 0
                var startX = 0f
                var origin = 0f
                var drag = 0f
                detectDragGestures(onDragStart = { point ->
                    val offset = (viewCenter - span/2).coerceIn(min.toFloat(), (max - span).coerceAtLeast(min.toFloat()))
                    origin = offset + span/2
                    startX = offset + point.x/size.width*span
                    drag = 0f
                    val radius = 24.dp.toPx()/size.width*span
                    val da = kotlin.math.abs(startX-a)
                    val db = kotlin.math.abs(startX-b)
                    grip = when {
                        da <= radius && da < db -> 1
                        db <= radius -> 2
                        else -> 0
                    }
                }) { change, distance ->
                    if (!locked) {
                        change.consume()
                        drag += distance.x / size.width * span
                        val time = (startX + drag).roundToInt()
                        when (grip) {
                            1 -> a = time.coerceIn(min,b-1)
                            2 -> b = time.coerceIn(a+1,max)
                            else -> viewCenter = (origin-drag).coerceIn(min.toFloat(),max.toFloat())
                        }
                        cursor = cursor.coerceIn(a,b)
                    }
                }
            }) {
            fun x(ms:Int) = (ms-left)/span*size.width
            clipRect {
                drawRect(Plate)
                drawRect(ink.copy(.16f),Offset(x(a),0f),Size(x(b)-x(a),size.height))
                val step = size.width/110f
                repeat(110) { k ->
                    val ms = left + span*(k+.5f)/110
                    val idx = (ms / p.duration * peaks.size).toInt().coerceIn(0,peaks.lastIndex)
                    val h = 2f+peaks[idx]*size.height*.45f
                    drawLine(if (ms >= a && ms <= b) ink else Faint,Offset(k*step,center.y-h),
                        Offset(k*step,center.y+h),step*.6f,StrokeCap.Round)
                }
                drawLine(Paper, Offset(x(cursor),0f),Offset(x(cursor),size.height),2.dp.toPx())
                for (edge in listOf(a,b)) {
                    drawLine(ink,Offset(x(edge),0f),Offset(x(edge),size.height),10.dp.toPx())
                    drawLine(Ink,Offset(x(edge),size.height*.4f),Offset(x(edge),size.height*.6f),2.dp.toPx())
                }
            }
        }
        Detail("Масштаб ×%.1f   ·   Разрез %.2f с".format(zoom,cursor/1000f))
        Slider(zoom,{ zoom = it; viewCenter = cursor.toFloat() },enabled = !locked,valueRange = 1f..12f)
        if (p.message != 0) Detail(label(p.message),Coral)
        if (route != null) Primary(if (locked) "Остановить" else "Прослушать выделение") {
            if (locked) p.stop() else p.preview(route,a,b)
        } else Detail("Для прослушивания выбери наушники на экране строк.")
        Secondary("Разрезать здесь",!locked && cursor in a+1 until b) {
            p.trim(i,a,b)
            p.replace(i,1,splitPart(p.parts[i],cursor))
            close()
        }
        Primary("Сохранить границы",!locked) { p.trim(i,a,b); close() }
        Secondary("Сбросить изменения",!locked) { a=part.start; b=part.end; cursor=(a+b)/2; zoom=1f }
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
