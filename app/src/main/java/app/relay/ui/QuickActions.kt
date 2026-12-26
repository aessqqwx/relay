package app.relay.ui

import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.relay.R

@Composable
internal fun QuickActions(chat: () -> Unit) {
    var show by remember { mutableStateOf(false) }
    val context = LocalContext.current
    fun open(action: String, fallback: String) {
        for (page in listOf(action, fallback)) {
            if (runCatching { context.startActivity(Intent(page)) }.isSuccess) return
        }
        Toast.makeText(context, R.string.open_error, Toast.LENGTH_SHORT).show()
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.weight(1f)) { Secondary("ChatGPT", click = chat) }
        FilledTonalButton(onClick = { show = true }, modifier = Modifier.weight(1f).heightIn(min = 46.dp),
            contentPadding = PaddingValues(horizontal = 8.dp)) {
            Icon(painterResource(R.drawable.printer), null, Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.printer))
        }
    }
    if (show) AlertDialog(
        onDismissRequest = { show = false },
        title = { Text("Pantum P2500W") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Detail(stringResource(R.string.printer_wifi))
                Secondary(stringResource(R.string.network_panel)) {
                    open(Settings.Panel.ACTION_INTERNET_CONNECTIVITY, Settings.ACTION_WIFI_SETTINGS)
                }
                Detail(stringResource(R.string.printer_service))
                Secondary(stringResource(R.string.print_settings)) {
                    open(Settings.ACTION_PRINT_SETTINGS, Settings.ACTION_SETTINGS)
                }
            }
        },
        confirmButton = { TextButton(onClick = { show = false }) { Text(stringResource(android.R.string.ok)) } }
    )
}
