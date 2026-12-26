package app.relay.controls

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import app.relay.MainActivity
import app.relay.R
import app.relay.session.Phase
import app.relay.session.RelayService
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** A cold tile click only opens the app. A new microphone session always starts there. */
class LiveTile : TileService() {
    private val scope = MainScope()
    private var listening: Job? = null

    override fun onStartListening() {
        super.onStartListening()
        listening?.cancel()
        listening = scope.launch {
            RelayService.controller.state
                .map { it.phase to it.muted }
                .distinctUntilChanged()
                .collect { (phase, muted) ->
                    val tile = qsTile ?: return@collect
                    val status = when (phase) {
                        Phase.Running -> if (muted) R.string.live_paused else R.string.running
                        Phase.Starting -> R.string.starting
                        Phase.Stopping -> R.string.stopping
                        Phase.Reconnecting -> R.string.reconnecting
                        else -> R.string.tile_open
                    }
                    tile.state = if (phase == Phase.Running && !muted) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
                    tile.subtitle = getString(status)
                    tile.stateDescription = getString(status)
                    tile.updateTile()
                }
        }
    }

    override fun onStopListening() {
        listening?.cancel()
        listening = null
        super.onStopListening()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    // API 31–33 have only the Intent overload. API 34+ always receives a PendingIntent.
    @android.annotation.SuppressLint("StartActivityAndCollapseDeprecated")
    @Suppress("DEPRECATION")
    override fun onClick() {
        super.onClick()
        val controller = RelayService.controller
        val current = controller.current
        if (current.phase == Phase.Running) {
            val token = controller.generation
            if (current.muted && isLocked) {
                unlockAndRun {
                    if (controller.generation == token) RelayService.mute(false)
                }
            } else RelayService.mute(!current.muted)
            return
        }
        val intent = Intent(this, MainActivity::class.java).setAction("app.relay.OPEN_LIVE")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 1, intent, PendingIntent.FLAG_IMMUTABLE))
        } else startActivityAndCollapse(intent)
    }
}
