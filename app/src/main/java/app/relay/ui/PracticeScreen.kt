package app.relay.ui

import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Size
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.relay.R
import app.relay.bluetooth.Output
import app.relay.practice.*
import kotlinx.coroutines.launch

@Composable
fun PracticeScreen(practice: Practice, selected: Output?, choose: () -> Unit,
                   voice: () -> Unit, file: (Boolean) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var micDenied by rememberSaveable { mutableStateOf(false) }
    val mic = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            practice.record()
        } else micDenied = true
    }
    if (micDenied) RelayDialog(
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
    var discard by rememberSaveable { mutableStateOf(false) }
    fun closeEditor() {
        when {
            practice.saving -> Unit
            practice.busy -> practice.stop()
            practice.inMemoryRecording || practice.unsaved || practice.draft -> discard = true
            else -> practice.reset()
        }
    }
    androidx.activity.compose.BackHandler(enabled = practice.editing || practice.busy) { closeEditor() }
    if (discard) RelayDialog(
        onDismissRequest = { discard = false },
        title = { Text(label(R.string.discard_draft)) },
        text = { Text(label(R.string.discard_hint)) },
        confirmButton = { TextButton({ discard = false; practice.reset() }) { Text(label(R.string.delete)) } },
        dismissButton = { TextButton({ discard = false }) { Text(label(R.string.cancel)) } })
    when {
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
            Title(label(R.string.playback_complete))
            if (selected == null) Primary(label(R.string.choose), click = choose)
            else Primary(label(R.string.start_again)) { practice.play(selected, practice.whole) }
            Secondary(label(R.string.to_editor)) { practice.select(0) }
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
            if (practice.background && (practice.waitMs > 0 || !practice.waiting)) {
                if (practice.waitMs > 0 && practice.waiting) Title("${practice.seconds} с")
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
        practice.parts.isNotEmpty() -> MaterialEditor(practice,selected,choose,voice,::closeEditor)
        practice.draftSource == DraftSource.List -> MaterialsScreen(practice,selected,choose,file)
        else -> PracticeInput(practice, file, record = {
            mic.launch(android.Manifest.permission.RECORD_AUDIO)
        }, clear = ::closeEditor)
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
