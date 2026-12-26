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
    var setup by remember { mutableStateOf(false) }
    fun open(action: String, fallback: String) {
        for (page in listOf(action, fallback)) {
            if (runCatching { context.startActivity(Intent(page)) }.isSuccess) return
        }
        Toast.makeText(context, R.string.open_error, Toast.LENGTH_SHORT).show()
    }
    fun preview() {
        val job = runCatching {
            context.getSystemService(PrintManager::class.java)?.print(
                "Relay", TextDocument(context.applicationContext, draft), null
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
                Secondary(if (setup) "Скрыть настройку Pantum" else "Подключить Pantum P2500W") {
                    setup = !setup
                }
                if (setup) {
                    Detail(stringResource(R.string.printer_wifi))
                    Secondary(stringResource(R.string.network_panel)) {
                        open(Settings.Panel.ACTION_INTERNET_CONNECTIVITY, Settings.ACTION_WIFI_SETTINGS)
                    }
                    Detail(stringResource(R.string.printer_service))
                    Secondary(stringResource(R.string.print_settings)) {
                        open(Settings.ACTION_PRINT_SETTINGS, Settings.ACTION_SETTINGS)
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = ::preview, enabled = draft.length <= MAX_TEXT && draft.isNotBlank()) {
                Text("Предпросмотр")
            }
        },
        dismissButton = { TextButton(onClick = close) { Text("Закрыть") } },
    )
}
