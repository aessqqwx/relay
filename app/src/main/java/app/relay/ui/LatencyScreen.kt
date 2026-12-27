package app.relay.ui

import android.media.AudioManager
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Modifier
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.relay.audio.loopback
import app.relay.bluetooth.Output
import app.relay.session.RelayService
import kotlinx.coroutines.*

@Composable
internal fun LatencyScreen(route: Output?, allowed: Boolean, technical: Boolean, permissions: () -> Unit, choose: () -> Unit) = Body {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    var measurement by remember { mutableStateOf<Job?>(null) }
    var result by remember(route) { mutableStateOf<Int?>(null) }
    var info by remember(route) { mutableStateOf("") }
    DisposableEffect(route,lifecycle) {
        val observer = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_PAUSE) measurement?.cancel()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); measurement?.cancel() }
    }
    Title("Задержка")
    Detail(if (technical) "Замер акустической петли включает буферы Android."
        else "Измерим, за сколько звук дойдёт до наушника и вернётся в микрофон телефона.")
    Glass(Modifier.fillMaxWidth()) {
        androidx.compose.foundation.layout.Column {
            Text(route?.name ?: "Наушники не выбраны", color = Accent)
            Text(result?.let { "≈ $it мс" } ?: "—", fontSize = 34.sp, lineHeight = 46.sp)
            if (info.isNotEmpty()) Detail(info)
        }
    }
    Detail("Сними наушник и поднеси его к нижнему микрофону телефона. Проверь небольшую громкость и тишину вокруг. Прозвучит короткий сигнал.")
    Detail("Некоторые наушники останавливают воспроизведение при снятии. Микрофон работает только во время проверки, звук не сохраняется.")
    if (route == null) Primary("Выбрать наушники", click = choose)
    else if (!allowed) Primary("Разрешить микрофон", click = permissions)
    else if (measurement != null) Primary("Прервать тест",stop=true) { measurement?.cancel() }
    else Primary("Запустить тест") {
        if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) || measurement != null) return@Primary
        measurement = scope.launch(start=CoroutineStart.LAZY) {
            val controller = RelayService.controller
            val acquired = controller.reservePractice()
            try {
                result = null
                if (!acquired) { info = "Сначала останови воспроизведение"; return@launch }
                info = "Измеряем…"
                result = loopback(context.getSystemService(AudioManager::class.java),route)
                info = if (result == null) "Сигнал не распознан. Поднеси наушник ближе и повтори." else "Замер завершён"
            } catch (e: CancellationException) {
                info = "Измерение прервано"
                throw e
            } catch (_: Exception) { info = "Проверь наушники и доступ к микрофону" }
            finally {
                if (acquired) controller.releasePractice()
                measurement = null
            }
        }
        measurement?.start()
    }
}
