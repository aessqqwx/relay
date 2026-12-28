package app.relay.ui

import android.print.PrintManager
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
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
    var show by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
        shape = androidx.compose.foundation.shape.CircleShape,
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
    var draft by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(currentText()) }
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
            Toast.makeText(context, context.getString(R.string.print_unavailable), Toast.LENGTH_SHORT).show()
        }
    }
    RelayDialog(
        onDismissRequest = close,
        title = { Text(stringResource(R.string.print)) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = draft, onValueChange = { draft = it.take(MAX_TEXT + 1) },
                    label = { Text(stringResource(R.string.print_text)) },
                    placeholder = { Text(stringResource(R.string.print_placeholder)) },
                    modifier = Modifier.fillMaxWidth(), shape = InsetShape,
                    minLines = 4, maxLines = 7, isError = draft.length > MAX_TEXT,
                )
                if (draft.length > MAX_TEXT) Detail(stringResource(R.string.shorten), Coral)
                Detail(stringResource(R.string.print_hint))
            }
        },
        confirmButton = {
            Button(onClick = ::preview, enabled = draft.length <= MAX_TEXT && draft.isNotBlank()) {
                Text(stringResource(R.string.choose_printer))
            }
        },
        dismissButton = { TextButton(onClick = close) { Text(stringResource(R.string.close)) } },
    )
}
