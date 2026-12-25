package app.relay.ui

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
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.text.TextRange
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
    var edit by remember { mutableIntStateOf(-1) }
    if (edit in practice.parts.indices) {
        EditDialog(practice, edit) { edit = -1 }
    }
    when {
        practice.preparing -> Body {
            Title(label(if (practice.stage == Stage.Import) R.string.importing else R.string.decoding))
            LinearProgressIndicator(Modifier.fillMaxWidth())
            if (practice.stage == Stage.Recognize) Detail(label(R.string.processing_notice))
            Secondary(label(R.string.cancel)) { practice.stop() }
        }
        practice.stage == Stage.Complete -> Body {
            Title(label(R.string.finished))
            if (selected == null) Primary(label(R.string.choose), click = choose)
            else Primary(label(R.string.start_again)) { practice.play(selected) }
            Secondary(label(R.string.reset)) { practice.reset() }
        }
        practice.busy && practice.parts.isNotEmpty() -> Body {
            val part = practice.parts[practice.index]
            Detail(label(R.string.part, practice.index + 1, practice.parts.size), Accent)
            LinearProgressIndicator(progress = { (practice.index + 1f) / practice.parts.size },
                modifier = Modifier.fillMaxWidth())
            Title(label(when (practice.stage) {
                Stage.Play -> R.string.playing
                Stage.OpeningMic -> R.string.opening_mic
                Stage.Speaking -> R.string.speaking
                else -> R.string.repeat_now
            }))
            if (part.text.isNotBlank()) Text(part.text, fontSize = 25.sp, lineHeight = 34.sp)
            if (part.end != 0) Detail(label(R.string.range, part.start / 1000f, part.end / 1000f))
            if (practice.stage != Stage.Play) {
                if (practice.stage == Stage.Manual) Detail(label(R.string.manual_notice))
                Primary(label(if (practice.index == practice.parts.lastIndex) R.string.finish else R.string.next)) {
                    practice.advance(false)
                }
                Secondary(label(R.string.again)) { practice.advance(true) }
            }
            Secondary(label(R.string.stop)) { practice.stop() }
        }
        practice.parts.isEmpty() -> Body {
            Title(label(R.string.practice))
            Detail(label(R.string.practice_hint))
            if (practice.message != 0) Detail(label(practice.message), Coral)
            OutlinedTextField(practice.text, { practice.text = it.take(MAX_TEXT) },
                minLines = 5, maxLines = 9, modifier = Modifier.fillMaxWidth(),
                placeholder = { Text(label(R.string.enter)) })
            Primary(label(R.string.prepare), practice.text.isNotBlank()) { practice.prepareText() }
            Secondary(label(R.string.file)) { file(false) }
            Secondary(label(R.string.recording)) { file(true) }
            Detail(label(R.string.text_file_hint))
        }
        else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(24.dp, 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Title(label(R.string.header))
                    if (practice.message != 0) Detail(label(practice.message), Coral)
                    Entry(selected?.name ?: label(R.string.choose), label(R.string.practice_devices), click = choose)
                    Setting(label(R.string.auto), label(R.string.auto_hint), practice.automatic, auto)
                    Primary(label(R.string.play), selected != null) { selected?.let(practice::play) }
                    if (practice.hasAudio) {
                        if (practice.parts.all { it.text.isBlank() }) {
                            Detail(label(R.string.silence_notice))
                            Secondary(label(R.string.recognize), click = practice::recognize)
                        } else {
                            Secondary(label(R.string.use_pauses), click = practice::usePauses)
                        }
                    }
                    TextButton(onClick = practice::reset) { Text(label(R.string.reset)) }
                }
            }
            itemsIndexed(practice.parts) { i, part ->
                if (part.newStanza) Spacer(Modifier.height(20.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).clickable { practice.select(i) }.padding(vertical = 10.dp)) {
                        Detail(label(R.string.chunk, i + 1), if (i == practice.index) Accent else Faint)
                        if (part.text.isNotEmpty()) Text(part.text, fontSize = 17.sp)
                        if (part.end > 0) Detail(label(R.string.range, part.start / 1000f, part.end / 1000f))
                    }
                    TextButton(onClick = { edit = i }) { Text(label(R.string.adjust)) }
                }
                HorizontalDivider(color = Line)
            }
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
    val point = if (timed) cut else field.selection.start
    val canDivide = if (timed) point in lower + 1 until upper else
        field.text.take(point).isNotBlank() && field.text.drop(point).isNotBlank()
    AlertDialog(
        onDismissRequest = close,
        title = { Text(label(R.string.edit)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(field, { field = it }, label = { Text(label(R.string.edit_audio)) })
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
                TextButton(enabled = canDivide, onClick = {
                    practice.replace(i, 1, splitPart(current, point))
                    close()
                }) { Text(label(R.string.divide)) }
                if (next != null) TextButton(onClick = {
                    val merged = current.copy(text = (field.text + " " + next.text).trim(), end = next.end)
                    practice.replace(i, 2, listOf(merged))
                    close()
                }) { Text(label(R.string.merge)) }
            }
        },
        confirmButton = {
            TextButton(enabled = timed || field.text.isNotBlank(), onClick = {
                practice.replace(i, 1, listOf(current))
                close()
            }) { Text(label(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = close) { Text(label(R.string.cancel)) } },
    )
}
