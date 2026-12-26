package app.relay.ui

import android.content.Intent
import android.print.PrintManager
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.relay.R
import app.relay.practice.MAX_TEXT
import app.relay.printing.TextDocument

@Composable
internal fun QuickActions(chat: () -> Unit, currentText: () -> String) {
    var show by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ActionButton(R.drawable.chat_bubble, "ChatGPT", chat)
        ActionButton(R.drawable.printer, stringResource(R.string.printer)) { show = true }
    }
    if (show) PrintDialog(currentText) { show = false }
}

@Composable
private fun RowScope.ActionButton(icon: Int, label: String, onClick: () -> Unit) {
    FilledTonalButton(
        onClick = onClick,
        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
        contentPadding = PaddingValues(horizontal = 8.dp),
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.filledTonalButtonColors(containerColor = Plate, contentColor = Paper),
    ) {
        Icon(painterResource(icon), null, Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(label)
    }
}

@Composable
private fun PrintDialog(currentText: () -> String, close: () -> Unit) {
    val context = LocalContext.current
    // Keep edits local to this dialog. Never overwrite the practice text or persist a print draft.
    var draft by remember { mutableStateOf(currentText()) }
    fun preview() {
        val job = runCatching {
            context.getSystemService(PrintManager::class.java)?.print(
                "Relay", TextDocument(context.applicationContext, draft),
                if (context.getSharedPreferences("public",0).getBoolean("mono",false))
                    android.print.PrintAttributes.Builder().setColorMode(android.print.PrintAttributes.COLOR_MODE_MONOCHROME).build()
                else null
            )
        }.getOrNull()
        if (job == null) {
            Toast.makeText(context, "Печать недоступна на этом устройстве", Toast.LENGTH_SHORT).show()
        }
    }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Печать") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = draft, onValueChange = { draft = it },
                    label = { Text("Текст для печати") },
                    placeholder = { Text("Вставь текст или открой материал во вкладке «По строкам»") },
                    modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
                    minLines = 4, maxLines = 7, isError = draft.length > MAX_TEXT,
                )
                if (draft.length > MAX_TEXT) Detail("Сократи текст до 50 000 знаков", Coral)
                Detail("В окне Android выбери принтер и страницы, затем подтверди печать.")
            }
        },
        confirmButton = {
            Button(onClick = ::preview, enabled = draft.length <= MAX_TEXT && draft.isNotBlank()) {
                Text("Выбрать принтер")
            }
        },
        dismissButton = { TextButton(onClick = close) { Text("Закрыть") } },
    )
}
