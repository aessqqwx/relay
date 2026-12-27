package app.relay.ui

import app.relay.R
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
    Title(context.getString(R.string.latency))
    Detail(if (technical) context.getString(R.string.latency_tech)
        else context.getString(R.string.latency_test))
    Glass(Modifier.fillMaxWidth()) {
        androidx.compose.foundation.layout.Column {
            Text(route?.name ?: context.getString(R.string.no_selection), color = Accent)
            Text(result?.let { "≈ $it мс" } ?: "—", fontSize = 34.sp, lineHeight = 46.sp)
            if (info.isNotEmpty()) Detail(info)
        }
    }
    Detail(context.getString(R.string.latency_setup))
    Detail(context.getString(R.string.latency_safety))
    if (route == null) Primary(context.getString(R.string.choose), click = choose)
    else if (!allowed) Primary(context.getString(R.string.allow_mic), click = permissions)
    else if (measurement != null) Primary(context.getString(R.string.stop_test),stop=true) { measurement?.cancel() }
    else Primary(context.getString(R.string.start_test)) {
        if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) || measurement != null) return@Primary
        measurement = scope.launch(start=CoroutineStart.LAZY) {
            val controller = RelayService.controller
            val acquired = controller.reservePractice()
            try {
                result = null
                if (!acquired) { info = context.getString(R.string.stop_playback); return@launch }
                info = context.getString(R.string.measuring)
                result = loopback(context.getSystemService(AudioManager::class.java),route)
                info = if (result == null) context.getString(R.string.no_signal) else context.getString(R.string.measured)
            } catch (e: CancellationException) {
                info = context.getString(R.string.interrupted)
                throw e
            } catch (_: Exception) { info = context.getString(R.string.check_access) }
            finally {
                if (acquired) controller.releasePractice()
                measurement = null
            }
        }
        measurement?.start()
    }
}
