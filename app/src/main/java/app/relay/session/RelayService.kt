package app.relay.session

import android.Manifest
import android.app.*
import android.content.BroadcastReceiver
import android.content.IntentFilter
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.*
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.*
import androidx.core.app.ServiceCompat
import app.relay.MainActivity
import app.relay.R
import app.relay.audio.*
import app.relay.controls.Haptics
import app.relay.bluetooth.*

private const val CHANNEL = "live"
private const val START = "app.relay.START"
private const val STOP = "app.relay.STOP"
private const val SESSION = "session"
private const val TOKEN = "generation"
private const val MUTE = "app.relay.MUTE"
private const val UNMUTE = "app.relay.UNMUTE"
private const val CLEAN = "app.relay.CLEAN"
private const val NORMAL = "app.relay.NORMAL"
private const val NOTICE = 17

fun Context.notificationsReady(): Boolean {
    if (Build.VERSION.SDK_INT >= 33 && !allowed(Manifest.permission.POST_NOTIFICATIONS)) return false
    val manager = getSystemService(NotificationManager::class.java)
    return manager.areNotificationsEnabled() &&
        manager.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
}

class RelayService : Service() {
    companion object {
        internal val controller = SessionController(SystemClock::elapsedRealtime)
        private var owner: RelayService? = null

        fun start(context: Context, target: Output, mode: Int) {
            if (!controller.start(target, mode)) return
            try {
                val intent = Intent(context, RelayService::class.java)
                    .setAction(START).putExtra(SESSION, controller.sessionId)
                if (context.startForegroundService(intent) == null) controller.finish(R.string.service_error)
            } catch (_: RuntimeException) {
                controller.finish(R.string.service_error)
            }
        }

        fun stop() {
            if (!controller.current.active) return
            // A Stop can precede delivery of the startForegroundService intent.
            owner?.shutdown() ?: controller.stopping()
        }

        fun configure(mode: Int) {
            if (!controller.configure(mode)) return
            owner?.apply {
                Selection(this).mode = mode
                worker?.requestedMode = mode
                updateNotification(status())
            }
        }

        fun mute(value: Boolean) { owner?.pauseLive(value) }

        fun refreshControls() {
            owner?.apply { runCatching { remote.live(controller.current) } }
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private val audio by lazy { getSystemService(AudioManager::class.java) }
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }
    private var worker: LiveTransport? = null
    private var focus: AudioFocus? = null
    private var devicesChanged: AudioDeviceCallback? = null
    private var stopReason = 0
    private var portReturned = false
    private var destroyed = false
    private var recovering = false
    private val remote by lazy { app.relay.ui.Remote(this) }
    private var media: MediaSession? = null
    private val noisy = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (owner === this@RelayService && intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY &&
                controller.current.phase == Phase.Running) disconnected()
        }
    }

    private fun pauseLive(value: Boolean) {
        if (!controller.mute(value)) return
        if (value) {
            worker?.stop()
            releaseFocus()
        }
        if (!updateNotification(status())) return
        // Resume can arrive before the previous worker has finished closing. In
        // that case its completion callback resumes us after releasing both ports.
        if (!value && worker == null) startIfReady()
    }

    private fun startIfReady() {
        if (!accessReady()) return
        try {
            if (controller.confirmsStart(mediaDevices())) open(checkNotNull(controller.current.route))
            else shutdown(R.string.lost)
        } catch (_: SecurityException) {
            shutdown(R.string.permission_error)
        } catch (_: RuntimeException) {
            shutdown(R.string.service_error)
        }
    }

    private fun status(): Int = when (controller.current.phase) {
        Phase.Starting -> R.string.starting
        Phase.Reconnecting -> R.string.reconnecting
        Phase.Running -> if (controller.current.muted) R.string.live_paused else R.string.running
        else -> R.string.stopping
    }

    private fun publishControls() {
        refreshControls()
        val state = controller.current
        val playing = !state.muted
        media?.apply {
            isActive = state.phase == Phase.Running
            if (isActive) {
                val actions = PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP or
                    (if (playing) PlaybackState.ACTION_PAUSE else PlaybackState.ACTION_PLAY)
                setPlaybackState(PlaybackState.Builder().setActions(actions)
                    .setState(if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                        PlaybackState.PLAYBACK_POSITION_UNKNOWN, if (playing) 1f else 0f)
                    .build())
            }
        }
    }

    private val timeout = Runnable {
        if (owner === this && controller.reconnectExpired()) shutdown(R.string.reconnect_error)
    }

    // Only read the active ports. Enumerating all paired devices here blocks the main
    // looper and adds a Bluetooth binder round trip for every connection event.
    private fun mediaDevices() = Devices(
        outputs = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).mapNotNull { it.mediaOutput() }
    )

    private fun watchDevices(session: Long) {
        val callback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) {
                if (owner !== this@RelayService || !controller.owns(session) ||
                    controller.current.phase != Phase.Reconnecting) return
                if (added.any { it.id == controller.current.route?.id }) portReturned = true
                tryReconnect()
            }

            override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) {
                if (owner !== this@RelayService || !controller.owns(session) ||
                    removed.none { it.id == controller.current.route?.id }) return
                portReturned = false
                if (controller.current.phase == Phase.Starting || controller.current.phase == Phase.Running) {
                    disconnected()
                } else if (controller.current.phase == Phase.Reconnecting) tryReconnect()
            }
        }
        audio.registerAudioDeviceCallback(callback, main)
        devicesChanged = callback
    }

    private fun accessReady(): Boolean {
        val problem = try {
            when {
                !allowed(Manifest.permission.RECORD_AUDIO) ||
                    !allowed(Manifest.permission.BLUETOOTH_CONNECT) -> R.string.permission_error
                !notificationsReady() -> R.string.notifications_error
                audio.isMicrophoneMute -> R.string.silenced
                else -> 0
            }
        } catch (_: RuntimeException) {
            R.string.service_error
        }
        if (problem != 0) shutdown(problem)
        return problem == 0
    }

    private val checkPermission = object : Runnable {
        override fun run() {
            if (owner !== this@RelayService || controller.current.phase == Phase.Stopping) return
            if (controller.reconnectExpired()) shutdown(R.string.reconnect_error)
            else if (accessReady()) main.postDelayed(this, 2000)
        }
    }

    override fun onBind(intent: Intent): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val session = intent?.getLongExtra(SESSION, 0) ?: 0L
        if (intent == null || !controller.owns(session)) {
            if (!controller.current.active) stopSelfResult(startId)
            return START_NOT_STICKY
        }
        if (intent.action == STOP) {
            stop()
            return START_NOT_STICKY
        }
        if (intent.action != START || owner != null) {
            if (owner === this && intent.getLongExtra(TOKEN, -1) == controller.generation) {
                when (intent.action) {
                    MUTE -> pauseLive(true)
                    UNMUTE -> pauseLive(false)
                    CLEAN -> configure(1)
                    NORMAL -> configure(0)
                }
            }
            return START_NOT_STICKY
        }

        owner = this
        stopReason = 0
        recovering = false
        try {
            notifications.createNotificationChannel(
                NotificationChannel(CHANNEL, getString(R.string.live), NotificationManager.IMPORTANCE_LOW)
            )
            ServiceCompat.startForeground(this, NOTICE, notice(R.string.starting),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            if (controller.current.phase == Phase.Stopping) {
                shutdown()
            } else {
                watchDevices(session)
                val noisyFilter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
                if (Build.VERSION.SDK_INT >= 33) registerReceiver(noisy, noisyFilter, RECEIVER_NOT_EXPORTED)
                else registerReceiver(noisy, noisyFilter)
                media = MediaSession(this, "Relay voice")
                media?.setCallback(object : MediaSession.Callback() {
                    override fun onPause() { if (controller.owns(session)) pauseLive(true) }
                    override fun onPlay() { if (controller.owns(session)) pauseLive(false) }
                    override fun onStop() { if (controller.owns(session)) shutdown() }
                }, main)
                publishControls()
                main.postDelayed(checkPermission, 2000)
                startIfReady()
            }
        } catch (_: SecurityException) {
            shutdown(R.string.permission_error)
        } catch (_: RuntimeException) {
            shutdown(R.string.service_error)
        }
        return START_NOT_STICKY
    }

    private fun notice(textId: Int): Notification {
        val immutable = PendingIntent.FLAG_IMMUTABLE
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java)
            .setAction("app.relay.OPEN_LIVE"), immutable)
        val session = controller.sessionId
        val state = controller.current
        val token = controller.generation
        fun command(action: String): PendingIntent {
            val intent = Intent(this, RelayService::class.java).setAction(action)
                .setIdentifier("$session.$token").putExtra(SESSION, session).putExtra(TOKEN, token)
            return PendingIntent.getService(this, 0, intent, immutable)
        }
        val modeName = when (state.mode) {
            1 -> R.string.live_noise
            3 -> R.string.live_whisper
            else -> R.string.live_normal
        }
        val stop = command(STOP)
        val note = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.signal).setContentTitle(getString(textId))
            .setContentText("${state.route?.name ?: "Relay"} · ${getString(modeName)}")
            .setOnlyAlertOnce(true).setOngoing(true).setContentIntent(open)
            .setDeleteIntent(stop)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        if (state.phase == Phase.Running) {
            val pause = if (state.muted) R.string.live_continue else R.string.live_pause
            val clean = if (state.mode == 1) R.string.clean_off else R.string.clean_on
            note.addAction(Notification.Action.Builder(null, getString(pause),
                command(if (state.muted) UNMUTE else MUTE)).build())
            note.addAction(Notification.Action.Builder(null, getString(clean),
                command(if (state.mode == 1) NORMAL else CLEAN)).build())
        }
        return note.addAction(Notification.Action.Builder(null, getString(R.string.stop), stop).build()).build()
    }

    private fun updateNotification(textId: Int): Boolean {
        try {
            if (notificationsReady()) {
                notifications.notify(NOTICE, notice(textId))
                publishControls()
                return true
            }
        } catch (_: RuntimeException) {
            // The notification permission may have changed between the check and notify().
        }
        shutdown(R.string.notifications_error)
        return false
    }

    private fun open(target: Output) {
        val token = controller.generation
        try {
            focus = AudioFocus(audio) {
                if (owner === this && controller.generation == token) shutdown(R.string.focus_error)
            }.also { it.acquire() }
        } catch (_: RuntimeException) {
            shutdown(R.string.focus_error)
            return
        }
        lateinit var transport: LiveTransport
        transport = LiveTransport(audio, target, controller.current.mode,
            preferences = getSharedPreferences("public",0), running = {
            main.post {
                if (owner === this && controller.generation == token) {
                    controller.running(token, SystemClock.elapsedRealtime())
                    if (updateNotification(R.string.running) && recovering) Haptics.restored(this)
                    recovering = false
                }
            }
        }, meter = { level ->
            main.post { controller.update(token, level) }
        }, finished = { problem ->
            main.post {
                // A requested Stop invalidates the generation immediately, yet this
                // particular worker must still acknowledge that it closed both ports.
                if (owner === this && worker === transport) {
                    worker = null
                    when (controller.current.phase) {
                        Phase.Stopping -> complete()
                        Phase.Reconnecting -> when (problem) {
                            R.string.permission_error, R.string.no_mic, R.string.silenced -> shutdown(problem)
                            else -> tryReconnect()
                        }
                        Phase.Running -> if (!controller.current.muted) {
                            if (problem == R.string.lost) disconnected() else shutdown(problem)
                        }
                        Phase.Starting -> if (controller.generation != token) startIfReady() else shutdown(problem)
                        else -> shutdown(problem)
                    }
                }
            }
        })
        Thread(transport, "Relay PCM").start()
        worker = transport
    }

    private fun disconnected() {
        // Silence immediately, before binder calls for haptics, focus or the notification.
        worker?.stop()
        Haptics.lost(this)
        if (controller.current.phase != Phase.Running || controller.current.muted || controller.reconnectAddress == null || !getSharedPreferences("public",0).getBoolean("recover",true)) {
            shutdown(R.string.lost)
            return
        }
        portReturned = false
        recovering = true
        controller.waitForHeadset()
        releaseFocus()
        if (!updateNotification(R.string.reconnecting)) return
        main.postDelayed(timeout, RECONNECT_MS)
        tryReconnect()
    }

    private fun tryReconnect() {
        if (controller.current.phase != Phase.Reconnecting || worker != null) return
        if (controller.reconnectExpired()) {
            shutdown(R.string.reconnect_error)
            return
        }
        if (!accessReady()) return
        try {
            val target = controller.reconnectTarget(mediaDevices(), portReturned) ?: return
            if (!controller.resume(target)) return
            main.removeCallbacks(timeout)
            if (updateNotification(R.string.starting)) open(target)
        } catch (_: SecurityException) {
            shutdown(R.string.permission_error)
        } catch (_: RuntimeException) {
            shutdown(R.string.service_error)
        }
    }

    private fun releaseFocus() {
        runCatching { focus?.close() }
        focus = null
    }

    private fun shutdown(reason: Int = 0) {
        if (owner !== this) return
        if (controller.current.phase != Phase.Stopping) stopReason = reason
        controller.stopping()
        main.removeCallbacks(timeout)
        main.removeCallbacks(checkPermission)
        worker?.stop()
        runCatching { remote.dismiss() }
        media?.isActive = false
        if (worker == null) complete()
    }

    private fun complete() {
        releaseFocus()
        devicesChanged?.let { runCatching { audio.unregisterAudioDeviceCallback(it) } }
        devicesChanged = null
        runCatching { unregisterReceiver(noisy) }
        media?.release()
        media = null
        if (!destroyed) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
        owner = null
        controller.finish(stopReason)
    }

    override fun onTaskRemoved(rootIntent: Intent?) = shutdown()

    override fun onDestroy() {
        destroyed = true
        runCatching { remote.dismiss() }
        // Keep the worker's completion callback queued. A new Start is admitted only
        // after that callback confirms the microphone and the JNI context are closed.
        shutdown()
        super.onDestroy()
    }
}
