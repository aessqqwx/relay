package app.relay.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource as label
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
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
        TextButton(clear) { Text(label(R.string.my_materials)) }
        Title(label(if (p.draftSource == DraftSource.Recorder) R.string.record_tile else R.string.text_tile))
        if (p.message != 0) Detail(label(p.message),Coral)
        when {
            p.draftSource == DraftSource.Recorder -> {
                Glass(Modifier.fillMaxWidth()) {
                    Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        Text("Запиши свой голос", fontWeight=FontWeight.Bold, fontSize=19.sp)
                        Detail("До ${p.recordingLimit} мин. Запись можно прослушать целиком или разделить вручную.")
                        Detail(label(R.string.keep_recording))
                    }
                }
                Primary("Начать запись", click=record)
            }
            else -> {
                Detail("Вставь текст или открой TXT. Телефон прочитает его вслух с паузой после каждой строки.")
                SourceText(p) { if (p.text.isBlank()) file(false) else replaceText = true }
                Primary("Подготовить озвучку", p.text.isNotBlank()) { p.prepareText() }
                Detail(label(R.string.keep_text))
            }
        }
    }
}

@Composable
private fun SourceText(p: Practice, load: () -> Unit) {
    Glass(Modifier.fillMaxWidth()) {
        Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Твой текст", Modifier.weight(1f),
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
                shape = InsetShape,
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
