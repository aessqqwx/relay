package app.relay.ui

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
    Title("Управление")
    Setting("Вибрация","1 импульс — строка, 2 — связь вернулась, 3 — потеряна", haptics) {
        haptics = it
        Haptics.enable(context,it)
    }
    Setting("Кнопки громкости","Удерживай + или − на экране плеера для смены строк в ручном режиме или по таймеру.",keys) {
        keys = it
        prefs.edit().putBoolean("keys",it).apply()
    }
    Setting("Мини-пульт","Поверх других приложений во время связи или фонового воспроизведения. Перетаскивай за точки.", overlay && permitted) {
        if (it && !permitted) open(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,true)
        else {
            overlay = it
            prefs.edit().putBoolean("remote",it).apply()
            RelayService.refreshControls()
            PlayerService.refreshControls()
        }
    }
    if (!permitted) Detail("Для пульта разреши показ поверх окон в Android и включи пульт здесь.")
    Detail("Добавь плитку Relay через редактирование шторки. Она открывает «Связь» или ставит активный микрофон на паузу и возобновляет передачу.")
    HorizontalDivider(color=Line)
    Title("Работа в фоне")
    Detail(if (exempt) "✓ Android не оптимизирует батарею для Relay" else "Android может ограничивать расход батареи")
    Detail(if (limited) "Работа в фоне ограничена" else "✓ Системного запрета на работу в фоне нет", if(limited) Coral else Accent)
    Secondary("Оптимизация батареи") { open(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS) }
    Secondary("Сведения о Relay") { open(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,true) }
    Detail("Если Android завершает сеанс, проверь автозапуск Relay в настройках приложений и закрепи Relay в недавних. Эти два параметра проверяются вручную.")
}
