package app.relay.practice

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.IBinder
import app.relay.MainActivity
import app.relay.R

// All ownership changes and MediaSession callbacks run on the main looper.
class PlayerService : Service() {
    companion object {
        private var current: PlayerService? = null
        private var owner: Practice? = null
        private var session = System.nanoTime()
        fun begin(app: Application, player: Practice) {
            session++
            owner = player
            checkNotNull(app.startForegroundService(Intent(app, PlayerService::class.java)
                .putExtra("session",session)))
        }
        fun refreshControls() {
            owner?.let { runCatching { current?.remote?.player(it) } }
        }
        fun refresh(player: Practice) {
            val service = current ?: return
            if (owner !== player || service.attached != session) return
            try {
                service.publish(player)
            } catch (_: RuntimeException) {
                player.stop(R.string.service_error)
            }
        }
        fun finish(player: Practice) {
            if (owner !== player) return
            owner = null
            current?.apply {
                attached = 0L
                remote.dismiss()
                media.isActive = false
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }
    private val remote by lazy { app.relay.ui.Remote(this) }
    private var attached = 0L
    private lateinit var media: MediaSession
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onCreate() {
        super.onCreate()
        current = this
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("player", "Плеер", NotificationManager.IMPORTANCE_LOW))
        media = MediaSession(this, "Relay")
    }

    private fun attach(token: Long) {
        attached = token
        media.setCallback(object : MediaSession.Callback() {
            private fun target() = owner?.takeIf { current === this@PlayerService && token == session && attached == token }
            override fun onPlay() { target()?.let { if (it.awaitingNext) it.advance(false) else it.pause(false) } }
            override fun onPause() { target()?.let { if (!it.awaitingNext) it.pause(true) } }
            override fun onStop() { target()?.stop() }
            override fun onSkipToNext() { target()?.stepLine(1) }
            override fun onSkipToPrevious() { target()?.stepLine(-1) }
            override fun onRewind() { target()?.jump(-10000) }
            override fun onFastForward() { target()?.jump(10000) }
        })
    }

    override fun onStartCommand(intent: Intent?, flags: Int, id: Int): Int {
        val player = owner
        if (intent?.action != null) {
            if (player == null) stopSelf(id)
            else if (attached == session && intent.getLongExtra("session", 0) == session) {
                when (intent.action) {
                    "toggle" -> player.togglePlayback()
                    "stop" -> player.stop()
                }
            }
            return START_NOT_STICKY
        }
        if (player == null) stopSelf(id) else try {
            if (intent?.getLongExtra("session",session) != session) return START_NOT_STICKY
            attach(session)
            media.isActive = true
            publish(player)
        } catch (_: RuntimeException) {
            player.stop(R.string.service_error)
            stopSelf(id)
        }
        return START_NOT_STICKY
    }

    private fun publish(player: Practice) {
        runCatching { remote.player(player) }
        val paused = player.paused || player.awaitingNext
        val title = if (player.whole) "Запись целиком" else "Строка ${player.index + 1} из ${player.parts.size}"
        val status = if (player.waiting) "Пауза для ответа" else "Relay"
        media.setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, title)
            .putString(MediaMetadata.METADATA_KEY_ARTIST, status).build())
        val actions = PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP or
            (if (paused) PlaybackState.ACTION_PLAY else PlaybackState.ACTION_PAUSE) or
            (if (player.whole) PlaybackState.ACTION_REWIND or PlaybackState.ACTION_FAST_FORWARD else 0L) or
            (if (!player.whole) PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS else 0L)
        media.setPlaybackState(PlaybackState.Builder().setActions(actions)
            .setState(if (paused) PlaybackState.STATE_PAUSED else PlaybackState.STATE_PLAYING,
                PlaybackState.PLAYBACK_POSITION_UNKNOWN, if (paused) 0f else 1f).build())
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java)
            .setAction("app.relay.OPEN_PLAYER"), PendingIntent.FLAG_IMMUTABLE)
        media.setSessionActivity(open)
        fun button(action: String, icon: Int, label: String): Notification.Action {
            val command = Intent(this, PlayerService::class.java).setAction(action)
                .setIdentifier(session.toString()).putExtra("session",session)
            val operation = PendingIntent.getService(this, session.toInt(), command, PendingIntent.FLAG_IMMUTABLE)
            return Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(this, icon), label, operation).build()
        }
        val note = Notification.Builder(this,"player").setSmallIcon(R.drawable.signal)
            .setContentTitle(title).setContentText(status).setContentIntent(open)
            .addAction(if (paused) button("toggle",android.R.drawable.ic_media_play,player.playLabel)
                else button("toggle",android.R.drawable.ic_media_pause,"Пауза"))
            .addAction(button("stop",android.R.drawable.ic_menu_close_clear_cancel,"Стоп"))
            .setStyle(Notification.MediaStyle().setMediaSession(media.sessionToken).setShowActionsInCompactView(0,1))
            .setOngoing(true).setOnlyAlertOnce(true).build()
        startForeground(23, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
    }

    override fun onTaskRemoved(rootIntent: Intent?) { if (attached == session) owner?.stop() }
    override fun onDestroy() {
        if (current === this) {
            current = null
            if (media.isActive && attached == session) owner?.stop()
        }
        remote.dismiss()
        media.release()
        super.onDestroy()
    }
}
