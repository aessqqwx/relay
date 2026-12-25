package app.relay.session

import android.Manifest
import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.*
import android.os.*
import androidx.core.app.ServiceCompat
import app.relay.MainActivity
import app.relay.R
import app.relay.audio.*
import app.relay.bluetooth.*

private const val CHANNEL = "live"
private const val START = "app.relay.START"
private const val STOP = "app.relay.STOP"
private const val SESSION = "session"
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
        private var mode = false

        fun start(context: Context, target: Output, classroom: Boolean) {
            if (!controller.start(target)) return
            mode = classroom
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

        fun configure(classroom: Boolean) {
            mode = classroom
            owner?.worker?.classroom = classroom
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
        if (!controller.owns(session)) {
            if (!controller.current.active) stopSelfResult(startId)
            return START_NOT_STICKY
        }
        if (intent?.action == STOP) {
            stop()
            return START_NOT_STICKY
        }
        if (intent?.action != START || owner != null) return START_NOT_STICKY

        owner = this
        stopReason = 0
        try {
            notifications.createNotificationChannel(
                NotificationChannel(CHANNEL, getString(R.string.live), NotificationManager.IMPORTANCE_LOW)
            )
            ServiceCompat.startForeground(this, NOTICE, notice(R.string.starting),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            if (controller.current.phase == Phase.Stopping) {
                shutdown()
            } else if (accessReady()) {
                watchDevices(session)
                if (controller.confirmsStart(mediaDevices())) {
                    main.postDelayed(checkPermission, 2000)
                    open(checkNotNull(controller.current.route))
                } else shutdown(R.string.lost)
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
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), immutable)
        val session = controller.sessionId
        val stopIntent = Intent(this, RelayService::class.java).setAction(STOP)
            .setIdentifier(session.toString()).putExtra(SESSION, session)
        val stop = PendingIntent.getService(this, 0, stopIntent, immutable)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.signal).setContentTitle(getString(textId))
            .setContentText(controller.current.route?.name ?: "Relay")
            .setOnlyAlertOnce(true).setOngoing(true).setContentIntent(open)
            .setDeleteIntent(stop)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(Notification.Action.Builder(null, getString(R.string.stop), stop).build())
            .build()
    }

    private fun updateNotification(textId: Int): Boolean {
        try {
            if (notificationsReady()) {
                notifications.notify(NOTICE, notice(textId))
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
        transport = LiveTransport(audio, target, mode, running = {
            main.post {
                if (owner === this && controller.generation == token) {
                    controller.running(token, SystemClock.elapsedRealtime())
                    updateNotification(R.string.running)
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
                        Phase.Running -> if (problem == R.string.lost) disconnected() else shutdown(problem)
                        else -> shutdown(problem)
                    }
                }
            }
        })
        Thread(transport, "Relay PCM").start()
        worker = transport
    }

    private fun disconnected() {
        if (controller.current.phase != Phase.Running || controller.reconnectAddress == null) {
            shutdown(R.string.lost)
            return
        }
        portReturned = false
        controller.waitForHeadset()
        worker?.stop()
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
        worker?.stop() ?: complete()
    }

    private fun complete() {
        releaseFocus()
        devicesChanged?.let { runCatching { audio.unregisterAudioDeviceCallback(it) } }
        devicesChanged = null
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
        // Keep the worker's completion callback queued. A new Start is admitted only
        // after that callback confirms the microphone and the JNI context are closed.
        shutdown()
        super.onDestroy()
    }
}
