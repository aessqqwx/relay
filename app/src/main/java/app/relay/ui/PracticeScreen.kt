package app.relay.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.drawscope.Stroke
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
import androidx.compose.runtime.saveable.rememberSaveable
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
import kotlinx.coroutines.launch

@Composable
fun PracticeScreen(practice: Practice, selected: Output?, choose: () -> Unit,
                   voice: () -> Unit, file: (Boolean) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var discardOnGrant by rememberSaveable { mutableStateOf(false) }
    var micDenied by rememberSaveable { mutableStateOf(false) }
    val mic = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            practice.record(replaceText = discardOnGrant)
        } else micDenied = true
        discardOnGrant = false
    }
    if (micDenied) AlertDialog(
        onDismissRequest = { micDenied = false },
        title = { Text("Нет доступа к микрофону") },
        text = { Text("Разреши Relay использовать микрофон в настройках Android и снова нажми «Начать запись».") },
        confirmButton = { TextButton({
            micDenied = false
            runCatching { context.startActivity(android.content.Intent(
                android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                android.net.Uri.parse("package:" + context.packageName))) }
                .onFailure { android.widget.Toast.makeText(context, R.string.open_error, android.widget.Toast.LENGTH_SHORT).show() }
        }) { Text("Настройки") } },
        dismissButton = { TextButton({ micDenied = false }) { Text("Закрыть") } }
    )
    var track by remember { mutableIntStateOf(-1) }
    if (track in practice.parts.indices && practice.hasAudio) {
        TrackEditor(practice,track,selected) { track = -1 }
        return
    }
    var edit by remember { mutableIntStateOf(-1) }
    var lines by remember { mutableStateOf(false) }
    if (lines) LineEditor(practice) { lines = false }
    var remove by remember { mutableStateOf(false) }
    var replaceDraft by remember { mutableStateOf(false) }
    if (replaceDraft) AlertDialog(
        onDismissRequest = { replaceDraft = false },
        title = { Text("Перейти к диктофону?") },
        text = { Text("Готовая запись заменит текст черновика. При отмене текст останется.") },
        confirmButton = { TextButton({
            replaceDraft = false
            discardOnGrant = true
            mic.launch(android.Manifest.permission.RECORD_AUDIO)
        }) { Text("Продолжить") } },
        dismissButton = { TextButton({ replaceDraft = false }) { Text("Отмена") } }
    )
    if (remove) AlertDialog(
        onDismissRequest = { remove = false },
        title = { Text(if (practice.draft) "Очистить черновик?" else "Закрыть файл?") },
        text = { Text("Несохранённые изменения исчезнут. Исходный файл останется на телефоне.") },
        confirmButton = { TextButton({ remove = false; if (practice.draft) practice.reset() else practice.remove() }) { Text(if (practice.draft) "Очистить" else "Закрыть файл") } },
        dismissButton = { TextButton({ remove = false }) { Text(label(R.string.cancel)) } }
    )
    if (edit in practice.parts.indices) {
        EditDialog(practice, edit) { edit = -1 }
    }
    when {
        practice.phrase != null -> Body {
            Title("Быстрая фраза")
            Secondary("Остановить") { practice.stop() }
        }
        practice.recording -> Body {
            Title("Идёт запись")
            Glass(Modifier.fillMaxWidth()) {
                Title("%02d:%02d".format(practice.seconds / 60, practice.seconds % 60))
            }
            Detail("Встроенный микрофон · до ${practice.recordingLimit} мин. При сворачивании запись завершится.")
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
            Title(if (practice.whole) "Запись прослушана" else "Все строки прочитаны")
            if (selected == null) Primary(label(R.string.choose), click = choose)
            else Primary(label(R.string.start_again)) { practice.play(selected, practice.whole) }
            Secondary(if (practice.whole) "К записи" else "К строкам") { practice.select(0) }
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
            if (practice.paused) Title("На паузе") else Title(label(when (practice.stage) {
                Stage.Play -> R.string.playing
                Stage.OpeningMic -> R.string.opening_mic
                Stage.Speaking -> R.string.speaking
                else -> R.string.repeat_now
            }))
            if (part.text.isNotBlank()) key(practice.index) {
                Text(part.text, Modifier.heightIn(max=195.dp).verticalScroll(rememberScrollState()),
                    fontSize = 24.sp, lineHeight = 31.sp)
            }
            if (part.end != 0) Detail(label(R.string.range, part.start / 1000f, part.end / 1000f))
            if (practice.background && (practice.timer > 0 || !practice.waiting)) {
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
        practice.parts.isEmpty() -> PracticeInput(practice, file, record = {
            if (practice.draft) replaceDraft = true
            else mic.launch(android.Manifest.permission.RECORD_AUDIO)
        }, clear = { remove = true })
        else -> key(practice.slot) {
            val listState = androidx.compose.foundation.lazy.rememberLazyListState()
            val scope = rememberCoroutineScope()
            val motion = LocalMotion.current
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
            }, state = listState, contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 30.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    val wholeOnly = practice.singleRecording
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { Title(if (wholeOnly) "Запись" else "По строкам") }
                        IconButton({ practice.add() }, enabled = practice.count < 3 && !practice.libraryWorking) {
                            Icon(Icons.Default.Add, label(R.string.reset), tint = if (practice.count < 3) Accent else Faint)
                        }
                        IconButton({ remove = true }, enabled = !practice.libraryWorking) {
                            Icon(Icons.Default.Delete, "Закрыть материал")
                        }
                    }
                    Glass(Modifier.fillMaxWidth()) { FileStrip(practice) }
                    if (practice.message != 0) Detail(label(practice.message), Coral)
                    if (selected == null) {
                        Detail("Материал готов. Выбери Bluetooth-наушники для прослушивания.")
                        Primary(label(R.string.choose), click = choose)
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(selected.name, Modifier.weight(1f), maxLines=1, overflow=TextOverflow.Ellipsis)
                            TextButton(choose) { Text("Сменить") }
                        }
                        if (wholeOnly) Primary("Слушать запись") { practice.play(selected, true) }
                        else Primary(label(R.string.play, practice.index + 1)) { practice.play(selected) }
                    }
                    if (!wholeOnly) {
                        val pause = when {
                            practice.timer > 0 -> "Следующая строка через ${practice.timer} с"
                            practice.automatic -> "Продолжение после ответа вслух"
                            else -> "После строки нажми «Дальше»"
                        }
                        Entry("Озвучка и паузы", pause, click = voice)
                    }
                    if (practice.hasAudio) {
                        RecordingPreview(practice, practice.parts[practice.index])
                        Secondary(if (wholeOnly) "Обрезать или разделить" else "Изменить границы · строка ${practice.index+1}") {
                            track = practice.index
                        }
                        if (!wholeOnly && selected != null) Secondary("Слушать целиком") { practice.play(selected, true) }
                        if (practice.parts.size > 1) Detail("Уточни границы по звуковой волне, если пауза попала на слово.")
                    } else Secondary("Расставить паузы") { lines = true }
                    LibrarySave(practice)
                    if (practice.count == 3) Detail("Закрой один из трёх открытых материалов, чтобы добавить новый.")
                    if (!wholeOnly) Detail("Выбери строку для начала", Accent)
                }
            }
            itemsIndexed(practice.parts) { i, part ->
                if (part.newStanza) Spacer(Modifier.height(20.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).clickable {
                        practice.select(i)
                        scope.launch { if (motion) listState.animateScrollToItem(0) else listState.scrollToItem(0) }
                    }.padding(vertical = 10.dp)) {
                        Text(if (practice.singleRecording) "Выделенный фрагмент" else label(R.string.chunk, i + 1),
                            color = if (i == practice.index) Accent else Faint,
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
        if (practice.count > 1) IconButton({ practice.switchTo(pos - 1) }, enabled = pos > 0) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Предыдущий файл")
        }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(practice.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold)
            val progress = if (practice.singleRecording)
                "%d:%02d".format(practice.playbackDuration / 60000, practice.playbackDuration / 1000 % 60)
                else label(R.string.part, practice.index + 1, practice.parts.size)
            Text(if (practice.count > 1) "${pos+1}/${practice.count}  ·  $progress" else progress,
                color = Accent, fontSize = 13.sp)
        }
        if (practice.count > 1) IconButton({ practice.switchTo(pos + 1) }, enabled = pos + 1 < practice.count) {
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

@Composable
internal fun DocumentGlyph() {
    val ink = Accent
    Canvas(Modifier.size(18.dp)) {
        val width = 1.5.dp.toPx()
        drawRoundRect(ink, Offset(size.width * .15f, width), Size(size.width * .7f, size.height - width * 2),
            androidx.compose.ui.geometry.CornerRadius(2.dp.toPx()), style = Stroke(width))
        listOf(.4f, .6f).forEach { y ->
            drawLine(ink, Offset(size.width * .32f, size.height * y), Offset(size.width * .68f, size.height * y),
                width, StrokeCap.Round)
        }
    }
}
