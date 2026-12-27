package app.relay.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.relay.R
import app.relay.practice.DraftSource
import app.relay.practice.Practice

@Composable
internal fun PracticeInput(p: Practice, file: (Boolean) -> Unit, record: () -> Unit, clear: () -> Unit) {
    var replaceText by rememberSaveable { mutableStateOf(false) }
    if (replaceText) AlertDialog(
        onDismissRequest = { replaceText = false },
        title = { Text("Заменить введённый текст?") },
        text = { Text("После загрузки TXT в черновике останется только текст из файла.") },
        confirmButton = { TextButton({ replaceText = false; file(false) }) { Text("Выбрать TXT") } },
        dismissButton = { TextButton({ replaceText = false }) { Text("Отмена") } },
    )
    Body {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = 48.dp)) {
            Box(Modifier.weight(1f)) { Title("По строкам") }
            if (p.draft) IconButton(clear) { Icon(Icons.Default.Delete, "Очистить черновик", tint = Faint) }
        }
        if (!p.hasAudio) {
            Options(listOf("Текст", "Аудио", "Диктофон"), p.draftSource.ordinal) { p.draftSource = DraftSource.entries[it] }
        }
        if (p.message != 0) Detail(label(p.message), Coral)
        p.notice?.let { Detail(it) }
        when {
            p.hasAudio -> {
                Glass(Modifier.fillMaxWidth()) {
                    Column(verticalArrangement=Arrangement.spacedBy(4.dp)) {
                        Text(p.name, maxLines=2, overflow=TextOverflow.Ellipsis, fontWeight=FontWeight.Bold)
                        Detail("Аудио · %d:%02d".format(p.duration / 60000, p.duration / 1000 % 60), Accent)
                        Row {
                            TextButton({ file(true) }) { Text("Заменить") }
                            TextButton(p::detachAudio) { Text("Убрать аудио") }
                        }
                    }
                }
                Detail("Для пауз добавь текст записи. Relay оценит границы по длине строк. Их можно поправить вручную.")
                SourceText(p) { if (p.text.isBlank()) file(false) else replaceText = true }
                if (p.text.isNotBlank()) Primary("Разметить по строкам") { p.prepareText() }
                else Primary("Открыть без нарезки") { p.openWhole() }
            }
            p.draftSource == DraftSource.Recorder -> {
                Glass(Modifier.fillMaxWidth()) {
                    Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        Text("Запиши свой голос", fontWeight=FontWeight.Bold, fontSize=19.sp)
                        Detail("До ${p.recordingLimit} мин. Запись можно прослушать целиком или разделить вручную.")
                        Detail("Запись хранится в памяти до закрытия материала или приложения.")
                    }
                }
                Primary("Начать запись", !p.libraryWorking, click=record)
            }
            p.draftSource == DraftSource.File -> {
                Glass(Modifier.fillMaxWidth()) {
                    Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        Text("Аудиофайл с телефона", fontWeight=FontWeight.Bold, fontSize=19.sp)
                        Detail("MP3, M4A, AAC или WAV · до 10 минут", Accent)
                        Detail(if (p.text.isNotBlank()) "Текст останется в черновике. По его строкам можно разметить аудио."
                            else "Слушай целиком или добавь текст, чтобы расставить паузы.")
                    }
                }
                Primary("Выбрать аудио") { file(true) }
            }
            else -> {
                Detail("Вставь текст или открой TXT. Телефон прочитает его вслух с паузой после каждой строки.")
                SourceText(p) { if (p.text.isBlank()) file(false) else replaceText = true }
                Primary("Подготовить озвучку", p.text.isNotBlank()) { p.prepareText() }
                Detail("Аудиофайл не нужен. Для прослушивания выбери Bluetooth-наушники.")
            }
        }
        if (!p.draft && p.count > 0) Secondary("К открытым файлам (${p.count})") { p.switchTo(p.count-1) }
    }
}

@Composable
private fun SourceText(p: Practice, load: () -> Unit) {
    Glass(Modifier.fillMaxWidth()) {
        Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (p.hasAudio) "Текст записи" else "Твой текст", Modifier.weight(1f),
                    fontWeight=FontWeight.SemiBold)
                TextButton(load) {
                    DocumentGlyph()
                    Spacer(Modifier.width(6.dp))
                    Text("Открыть TXT")
                }
            }
            OutlinedTextField(p.text, p::editText,
                minLines = 3, maxLines = 7,
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Текст для чтения по строкам" },
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(unfocusedBorderColor = Faint.copy(alpha=.52f),
                    unfocusedContainerColor = Ink.copy(alpha=.40f), focusedContainerColor = Ink.copy(alpha=.65f)),
                placeholder = { Text("Первая строка\nВторая строка") })
            val original = p.originalText
            if (original != null) {
                TextButton({ p.editText(original) }) { Text("Отменить разбивку") }
            } else if (p.text.isNotBlank()) {
                TextButton(p::separateSentences) { Text("Разбить по предложениям") }
            } else {
                Text("Перенос строки добавляет паузу.", color = Faint, fontSize=13.sp,lineHeight=18.sp)
            }
        }
    }
}
