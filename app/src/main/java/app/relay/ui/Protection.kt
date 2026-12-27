package app.relay.ui

import androidx.compose.ui.res.stringResource as label
import android.app.ActivityManager
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.relay.R
import app.relay.controls.Haptics
import app.relay.practice.PlayerService
import app.relay.session.RelayService

@Composable
internal fun ProtectionScreen() = Body {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val prefs = remember { context.getSharedPreferences("controls", 0) }
    var keys by remember { mutableStateOf(prefs.getBoolean("keys",false)) }
    var haptics by remember { mutableStateOf(Haptics.enabled(context)) }
    var overlay by remember { mutableStateOf(prefs.getBoolean("remote",false)) }
    var permitted by remember { mutableStateOf(false) }
    var exempt by remember { mutableStateOf(false) }
    var limited by remember { mutableStateOf(false) }
    fun open(action: String, app: Boolean = false) {
        val intent = Intent(action)
        if (app) intent.data = Uri.parse("package:" + context.packageName)
        runCatching { context.startActivity(intent) }.onFailure {
            Toast.makeText(context,R.string.open_error,Toast.LENGTH_SHORT).show()
        }
    }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                permitted = Settings.canDrawOverlays(context)
                exempt = context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)
                limited = context.getSystemService(ActivityManager::class.java).isBackgroundRestricted
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    Title(label(R.string.controls))
    Setting(label(R.string.vibrations),label(R.string.vibration_tip), haptics) {
        haptics = it
        Haptics.enable(context,it)
    }
    Setting(label(R.string.volume_keys),label(R.string.volume_keys_tip),keys) {
        keys = it
        prefs.edit().putBoolean("keys",it).apply()
    }
    Setting(label(R.string.remote),label(R.string.remote_tip), overlay && permitted) {
        if (it && !permitted) open(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,true)
        else {
            overlay = it
            prefs.edit().putBoolean("remote",it).apply()
            RelayService.refreshControls()
            PlayerService.refreshControls()
        }
    }
    if (!permitted) Detail(label(R.string.remote_permission))
    Detail(label(R.string.tile_hint))
    HorizontalDivider(color=Line)
    Title(label(R.string.background))
    Detail(if (exempt) label(R.string.battery_free) else label(R.string.battery_limit))
    Detail(if (limited) label(R.string.bg_limited) else label(R.string.bg_free), if(limited) Coral else Accent)
    Secondary(label(R.string.battery)) { open(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS) }
    Secondary(label(R.string.app_info)) { open(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,true) }
    Detail(label(R.string.xos_tip))
}
