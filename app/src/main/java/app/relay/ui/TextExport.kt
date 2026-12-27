package app.relay.ui

import android.content.ActivityNotFoundException
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.relay.R
import app.relay.practice.scanLegacyTexts
import kotlinx.coroutines.*

// Keep the result handler above page transitions, including while Android's picker is open.
@Composable
internal fun rememberTextExport(offerOnHome: Boolean): (() -> Unit)? {
    val context = LocalContext.current.applicationContext
    val prefs = remember { context.getSharedPreferences("public", 0) }
    val scope = rememberCoroutineScope()
    var offered by remember { mutableStateOf(prefs.getBoolean("textOfferShown", false)) }
    var pending by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var writing by remember { mutableStateOf(false) }
    fun report(message: Int) = Toast.makeText(context, message, Toast.LENGTH_LONG).show()
    fun dismiss() {
        offered = true
        prefs.edit().putBoolean("textOfferShown", true).apply()
    }
    LaunchedEffect(Unit) {
        if (prefs.getBoolean("textsExported", false)) return@LaunchedEffect
        if (offered) {
            // No new documents can be created. A postponed offer needs no startup rescan.
            pending = true
            return@LaunchedEffect
        }
        try {
            val scan = withContext(Dispatchers.IO) { scanLegacyTexts(context) }
            pending = scan.found > 0
            if (scan.failed > 0 && !prefs.getBoolean("textReadWarningShown", false)) {
                report(R.string.text_read_failed)
                prefs.edit().putBoolean("textReadWarningShown", true).apply()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            report(R.string.text_read_failed)
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        writing = true
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    checkNotNull(context.contentResolver.openOutputStream(uri, "wt")).bufferedWriter().use {
                        scanLegacyTexts(context, it)
                    }
                }
                when {
                    result.found == 0 -> report(R.string.text_read_failed)
                    result.failed > 0 -> report(R.string.text_partial)
                    else -> {
                        prefs.edit().putBoolean("textsExported", true).apply()
                        pending = false
                        report(R.string.text_saved)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                report(R.string.text_save_failed)
            } finally {
                writing = false
            }
        }
    }
    if (!pending || writing) return null
    val save = {
        dismiss()
        try {
            picker.launch("Relay-texts.txt")
        } catch (_: ActivityNotFoundException) {
            report(R.string.text_save_failed)
        } catch (_: SecurityException) {
            report(R.string.text_save_failed)
        }
    }
    if (offerOnHome && !offered) {
        AlertDialog(
            onDismissRequest = ::dismiss,
            title = { Text(stringResource(R.string.text_offer)) },
            text = { Text(stringResource(R.string.text_offer_hint)) },
            confirmButton = { TextButton(save) { Text(stringResource(R.string.text_export)) } },
            dismissButton = { TextButton(::dismiss) { Text(stringResource(R.string.later)) } },
        )
    }
    return save
}
