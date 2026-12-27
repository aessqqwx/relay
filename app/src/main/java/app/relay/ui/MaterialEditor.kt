package app.relay.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.relay.R
import app.relay.bluetooth.Output
import app.relay.practice.*
import kotlin.math.*

@Composable
internal fun MaterialEditor(p: Practice, selected: Output?, choose: () -> Unit, voice: () -> Unit, close: () -> Unit) {
    var dialog by rememberSaveable { mutableStateOf<Tool?>(null) }
    val lines = p.parts
    val current = p.current
    val part = lines[current.index]
    val state = rememberLazyListState()
    fun listen() {
        if (selected == null) choose() else p.play(selected,p.singleRecording && part.pause == 0)
    }
    LazyColumn(Modifier.fillMaxSize(), state = state, contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(close,enabled = !p.saving) { Text(label(R.string.my_materials)) }
                Spacer(Modifier.weight(1f))
                if (p.inMemoryRecording || p.unsaved) {
                    FilledTonalButton(p::saveMaterial,enabled = !p.saving) { Text(label(R.string.save)) }
                } else Detail(label(if (p.saving) R.string.saving else R.string.autosaved))
            }
            Text(p.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Black,
                fontSize = 23.sp, lineHeight = 29.sp, modifier = Modifier.semantics { heading() })
            if (p.message != 0) Detail(label(p.message),Coral)
            if (p.inMemoryRecording) Detail(label(R.string.keep_recording))
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Detail(label(if (p.hasAudio) R.string.audio_part else R.string.part,p.index+1,lines.size),Accent)
                Spacer(Modifier.weight(1f))
                val undo = label(R.string.undo)
                val redo = label(R.string.redo)
                IconButton(p::undo,enabled = p.canUndo && !p.saving) { Text("↶",Modifier.semantics { contentDescription = undo },fontSize = 26.sp) }
                IconButton(p::redo,enabled = p.canRedo && !p.saving) { Text("↷",Modifier.semantics { contentDescription = redo },fontSize = 26.sp) }
            }
            if (p.hasAudio) {
                Timeline(p)
                Detail(label(R.string.timeline_tip))
            }
        }
        item {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                val cell = Modifier.width(94.dp)
                ToolTile(Tool.Play,cell,!p.saving,::listen)
                ToolTile(Tool.Cut,cell,!p.saving && (!p.hasAudio ||
                    current.cursor > part.start && current.cursor < part.end)) {
                    if (p.hasAudio) p.change(current.split()) else dialog = Tool.Text
                }
                val next = lines.getOrNull(current.index+1)
                ToolTile(Tool.Join,cell,!p.saving && next != null && part.end == next.start &&
                    part.text.length + next.text.length < MAX_TEXT) { p.change(current.join()) }
                ToolTile(Tool.Pause,cell,!p.saving) { dialog = Tool.Pause }
                ToolTile(Tool.Text,cell,!p.saving) { dialog = Tool.Text }
                ToolTile(Tool.Delete,cell,!p.saving && lines.size > 1) { p.change(current.remove()) }
            }
        }
        item {
            if (selected == null) Secondary(label(R.string.choose),click = choose)
            else OutputChip(selected,choose)
            TextButton(voice) { Text(label(R.string.voice_pauses)) }
        }
        itemsIndexed(lines) { i,fragment ->
            if (fragment.newStanza) Spacer(Modifier.height(10.dp))
            val active = i == current.index
            val caption = if (fragment.end > 0) label(R.string.range,fragment.start/1000f,fragment.end/1000f)
                else label(R.string.chunk,i+1)
            Column(Modifier.fillMaxWidth().clip(CardShape).background(if (active) Accent.copy(.14f) else Plate)
                .clickable(enabled = !p.saving) {
                    if (active) dialog = Tool.Text else p.select(i)
                }.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(caption,Modifier.weight(1f),fontSize = 14.sp,color = if (active) Accent else Faint)
                    Text(pauseLabel(fragment.pause),fontSize = 12.sp,color = Faint)
                }
                if (fragment.text.isNotBlank()) Text(fragment.text,maxLines = 4,overflow = TextOverflow.Ellipsis)
            }
        }
    }
    when(dialog) {
        Tool.Pause -> PauseDialog(part.pause,{ dialog = null }) {
            p.changePart(listOf(part.copy(pause=it)))
            dialog = null
        }
        Tool.Text -> {
            var value by rememberSaveable { mutableStateOf(part.text) }
            val replacement = remember(value,part) {
                if (value.isBlank() && p.hasAudio) listOf(part.copy(text = ""))
                else markedLines(part,value).map { it.copy(pause = part.pause) }
            }
            AlertDialog(onDismissRequest = { dialog = null }, title = { Text(label(R.string.edit)) },
                text = { Column {
                    OutlinedTextField(value,{ if (it.length <= MAX_TEXT) value = it },minLines = 3,maxLines = 7)
                    Detail(label(R.string.split_tip))
                } },
                confirmButton = { TextButton({ p.changePart(replacement); dialog = null }, enabled = replacement.isNotEmpty()) { Text(label(R.string.save)) } },
                dismissButton = { TextButton({dialog = null}) { Text(label(R.string.cancel)) } })
        }
        else -> Unit
    }
}

@Composable
private fun pauseLabel(value: Int) = when(value) {
    MATCH_LENGTH -> label(R.string.match_duration)
    WAIT_FOR_NEXT -> label(R.string.wait_next)
    0 -> label(R.string.use_settings)
    else -> label(R.string.wait_seconds,value)
}

@Composable
private fun PauseDialog(initial: Int, close: () -> Unit, save: (Int) -> Unit) {
    var value by rememberSaveable { mutableIntStateOf(initial) }
    var number by rememberSaveable { mutableStateOf(initial.takeIf { it > 0 }?.toString() ?: "4") }
    val seconds = number.toIntOrNull()?.takeIf { it in 1..3600 }
    AlertDialog(onDismissRequest = close, title = { Text(label(R.string.pause)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                for (choice in listOf(0,MATCH_LENGTH,1,WAIT_FOR_NEXT)) {
                    val active = if (choice == 1) value > 0 else value == choice
                    Row(Modifier.fillMaxWidth().clickable { value = choice }.heightIn(min = 48.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(active,null)
                        Spacer(Modifier.width(10.dp))
                        Text(if (choice == 1) label(R.string.custom_pause) else pauseLabel(choice))
                    }
                }
                if (value > 0) OutlinedTextField(number,{ number = it.filter(Char::isDigit).take(4) },
                    singleLine = true, label = { Text(label(R.string.seconds_hint)) },isError = seconds == null,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number))
            }
        },
        confirmButton = { TextButton({ save(if(value > 0) checkNotNull(seconds) else value) },
            enabled = value <= 0 || seconds != null) { Text(label(R.string.save)) } },
        dismissButton = { TextButton(close) { Text(label(R.string.cancel)) } })
}

@Composable
private fun Timeline(p: Practice) {
    var zoom by rememberSaveable { mutableFloatStateOf(1f) }
    var center by remember(p.cursor) { mutableFloatStateOf(p.cursor.toFloat()) }
    var moving by remember { mutableStateOf<Revision?>(null) }
    val accent = Accent
    val description = label(R.string.timeline)
    val duration = p.duration.toFloat()
    // A gesture previews one revision. Commit once on release so undo moves the entire boundary.
    val playhead = rememberUpdatedState(center)
    val focus = rememberUpdatedState(p.current)
    Column(Modifier.fillMaxWidth().clip(CardShape).background(Plate).padding(vertical=10.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Detail("%d:%02d.%02d".format(center.toInt()/60000,center.toInt()/1000%60,center.toInt()/10%100),accent)
            Detail("×%.1f".format(zoom))
            Detail(clockText(p.duration))
        }
        Canvas(Modifier.fillMaxWidth().height(135.dp).semantics {
            contentDescription = description
            progressBarRangeInfo = ProgressBarRangeInfo(center,0f..duration)
            setProgress { p.seekEditor(it.roundToInt()); true }
        }.pointerInput(p.peaks,p.saving,p.cursor) {
            if (p.saving) return@pointerInput
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val before = focus.value
                var offset = playhead.value
                var span = duration / zoom
                fun millis(x: Float) = (offset + (x / size.width - .5f) * span).roundToInt().coerceIn(0,p.duration)
                val hit = millis(down.position.x)
                val edge = before.lines.indices.minByOrNull {
                    val part = before.lines[it]
                    min(abs(part.start-hit),abs(part.end-hit))
                }?.takeIf {
                    val part = before.lines[it]
                    min(abs(part.start-hit),abs(part.end-hit)) * size.width / span < 16.dp.toPx()
                }
                val startEdge = edge != null && abs(before.lines[edge].start-hit) < abs(before.lines[edge].end-hit)
                var pinching = false
                var dragged = false
                do {
                    val e = awaitPointerEvent()
                    if (e.changes.any { it.isConsumed }) { moving = null; center = before.cursor.toFloat(); break }
                    if (e.changes.count { it.pressed } > 1) pinching = true
                    if (pinching || (e.changes.first().position - down.position).getDistance() > viewConfiguration.touchSlop) dragged = true
                    if (dragged) {
                        if (pinching || edge == null) {
                            moving = null
                            zoom = (zoom * e.calculateZoom()).coerceIn(1f,64f)
                            span = duration / zoom
                            offset = (offset - e.calculatePan().x * span / size.width).coerceIn(0f,duration)
                            center = offset
                        } else moving = before.boundary(edge,startEdge,millis(e.changes.first().position.x))
                        e.changes.forEach { it.consume() }
                    }
                    if (e.changes.none { it.pressed }) {
                        val change = moving
                        if (change != null) p.change(change)
                        else p.seekEditor(if (dragged) offset.roundToInt() else hit)
                        moving = null
                    }
                } while (e.changes.any { it.pressed })
            }
        }) {
            val span = duration / zoom
            val left = center - span * .5f
            fun x(ms: Float) = (ms-left)/span * size.width
            val lines = moving?.lines ?: p.parts
            val step = 3.dp.toPx()
            var index = 0
            var px = 0f
            while (px < size.width) {
                val ms = left + span * px / size.width
                if (ms in 0f..duration) {
                    while (index < lines.lastIndex && lines[index].end <= ms) index++
                    val peak = p.peaks[(ms / duration * p.peaks.size).toInt().coerceIn(p.peaks.indices)]
                    val bar = size.height * (.025f + peak * .33f)
                    val selected = lines[index]
                    val ink = if (ms < selected.start || ms > selected.end) Line else if (index == p.index) accent else Faint
                    drawLine(ink,Offset(px,size.height/2-bar),Offset(px,size.height/2+bar),step*.61f,StrokeCap.Round)
                }
                px += step
            }
            fun boundary(ms: Int) {
                val pos = x(ms.toFloat())
                if (pos !in 0f..size.width) return
                drawLine(accent,Offset(pos,0f),Offset(pos,size.height),2.dp.toPx())
                drawCircle(accent,5.dp.toPx(),Offset(pos,6.dp.toPx()))
            }
            lines.forEachIndexed { i, part ->
                if (i == 0 || lines[i-1].end < part.start) boundary(part.start)
                boundary(part.end)
            }
            drawLine(Paper,Offset(size.width/2,0f),Offset(size.width/2,size.height),2.dp.toPx())
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp),verticalAlignment = Alignment.CenterVertically) {
            TextButton({ zoom = (zoom/2).coerceAtLeast(1f) }) { Text("−") }
            Slider(center,{ center = it },valueRange = 0f..duration, modifier = Modifier.weight(1f),
                onValueChangeFinished = { p.seekEditor(center.roundToInt()) })
            TextButton({ zoom = (zoom*2).coerceAtMost(64f) }) { Text("+") }
        }
    }
}
