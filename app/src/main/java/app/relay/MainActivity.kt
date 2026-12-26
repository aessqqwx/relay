package app.relay

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.*
import android.database.ContentObserver
import android.media.*
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.widget.Toast
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.relay.bluetooth.*
import app.relay.practice.Narrator
import app.relay.practice.Practice
import app.relay.session.*
import app.relay.ui.*
import kotlinx.coroutines.*

internal class LocalDocument : ActivityResultContracts.OpenDocument() {
    override fun createIntent(context: Context, input: Array<String>): Intent =
        super.createIntent(context, input).putExtra(Intent.EXTRA_LOCAL_ONLY, true)
}

class MainActivity : ComponentActivity() {
    private val audio by lazy { getSystemService(AudioManager::class.java) }
    private val selection by lazy { Selection(this) }
    private val practice: Practice by viewModels()
    private val main = Handler(Looper.getMainLooper())
    private val lookPrefs by lazy { getSharedPreferences("appearance", MODE_PRIVATE) }
    private var look by mutableStateOf(Appearance())
    private var bluetoothAllowed by mutableStateOf(false)
    private var micAllowed by mutableStateOf(false)
    private var noticesAllowed by mutableStateOf(false)
    private var devices by mutableStateOf(Devices())
    private var output by mutableStateOf<Output?>(null)
    private var selectedAddress by mutableStateOf<String?>(null)
    private var volume by mutableIntStateOf(0)
    private val minVolume by lazy { audio.getStreamMinVolume(AudioManager.STREAM_MUSIC) }
    private val maxVolume by lazy { audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC) }
    private var mode by mutableIntStateOf(0)
    private var screen by mutableStateOf(Page.Home)
    private var returnTo by mutableStateOf(Page.Home)
    private var missing by mutableStateOf<PermissionStep?>(null)
    private var denied by mutableStateOf(false)
    private var test by mutableStateOf(false)
    private var practicePermission = false
    private var deviceQuery: Job? = null
    private val scope = MainScope()

    private val callback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) {
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) refreshDevices()
        }
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) {
            if (removed.any { it.id == output?.id }) {
                output = null
                practice.onDevice(null)
                if (selection.manual != null) selection.select(null)
            }
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) refreshDevices()
        }
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = refreshDevices()
    }

    private val volumeObserver = object : ContentObserver(main) {
        override fun onChange(selfChange: Boolean) { readVolume() }
    }

    private val request = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        denied = !granted
        if (practicePermission) {
            practicePermission = false
            practice.automatic = granted
            if (!granted) report(R.string.mic_needed)
        }
        checkAccess()
        refreshDevices()
    }

    private val pickAudio = registerForActivityResult(LocalDocument()) {
        it?.let { uri -> practice.import(uri, true) }
    }
    private val pickText = registerForActivityResult(LocalDocument()) {
        it?.let { uri -> practice.import(uri, false) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (!lookPrefs.getBoolean("public16", false)) {
            deleteSharedPreferences("school")
            lookPrefs.edit().putBoolean("public16",true).apply()
        }
        volumeControlStream = AudioManager.STREAM_MUSIC
        look = Appearance(
            accent = AccentTone.entries.firstOrNull { it.name == lookPrefs.getString("accent", null) } ?: AccentTone.Ember,
            lite = lookPrefs.getBoolean("lite",false),
            technical = lookPrefs.getBoolean("technical",false),
            fast = lookPrefs.getBoolean("fast",true),
            scale = lookPrefs.getFloat("scale",1f),
            snow = lookPrefs.getBoolean("snow", true),
            motion = lookPrefs.getBoolean("motion", true),
            blur = lookPrefs.getBoolean("blur", true),
        )
        mode = selection.mode
        selectedAddress = selection.address
        checkAccess()
        screen = when {
            RelayService.controller.current.active -> Page.Home
            savedInstanceState != null -> Page.entries.find { it.name == savedInstanceState.getString("page") } ?: Page.Home
            !lookPrefs.getBoolean("onboarded",false) -> Page.Welcome
            else -> Page.Home
        }
        returnTo = Page.valueOf(savedInstanceState?.getString("return") ?: "Home")
        if (!BuildConfig.PRACTICE) {
            if (screen == Page.Practice || screen == Page.Library) screen = Page.Home
            if (returnTo == Page.Practice || returnTo == Page.Library) returnTo = Page.Home
        }
        test = RelayService.controller.current.active && savedInstanceState?.getBoolean("test") == true
        practicePermission = savedInstanceState?.getBoolean("practicePermission") == true
        if (BuildConfig.PRACTICE) scope.launch(Dispatchers.IO) {
            Narrator.cleanCache(applicationContext)
        }
        // Even while in another app, a manually selected port can disappear and
        // its system ID can be reused. Invalidate it without querying in background.
        audio.registerAudioDeviceCallback(callback, main)
        if (savedInstanceState == null) incoming(intent)
        setContent {
            val state by RelayService.controller.state.collectAsStateWithLifecycle()
            LaunchedEffect(state.active) { if (!state.active) mode = selection.mode }
            RelayApp(
                appearance = look, onAppearance = ::saveAppearance,
                bluetoothAllowed = bluetoothAllowed, micAllowed = micAllowed, noticesAllowed = noticesAllowed,
                systemSettings = ::applicationSettings,
                source = { open(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/aessqqwx/relay"))) },
                page = screen, navigate = ::navigate, step = missing, denied = denied,
                practiceAccess = returnTo == Page.Practice || returnTo == Page.Library,
                request = ::ask, settings = ::appSettings,
                devices = devices, selectedAddress = selectedAddress,
                selected = output, pick = ::choose,
                bluetooth = { open(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) },
                session = state, test = test, toggle = ::toggle, mode = if (state.active) state.mode else mode,
                setMode = {
                    mode = it
                    selection.mode = it
                    RelayService.configure(it)
                },
                volume = volume, minVolume = minVolume, maxVolume = maxVolume,
                setVolume = ::changeVolume, chat = ::openChat,
                practice = practice, auto = ::setAutomatic,
                file = { isAudio ->
                    try {
                        if (isAudio) pickAudio.launch(arrayOf("audio/*"))
                        else pickText.launch(arrayOf("text/plain"))
                    } catch (_: ActivityNotFoundException) {
                        report(R.string.open_error)
                    }
                },
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        incoming(intent)
    }

    private fun incoming(intent: Intent) {
        if (intent.action == "app.relay.OPEN_LIVE") {
            if (screen != Page.Welcome && !practice.busy) navigate(Page.Home)
            return
        }
        if (intent.action != Intent.ACTION_SEND || intent.type != "text/plain") return
        val value = runCatching { intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString() }.getOrNull()
        if (!BuildConfig.PRACTICE || RelayService.controller.current.active || value.isNullOrBlank() ||
            !practice.receiveSharedText(value)) {
            report(R.string.share_busy)
            return
        }
        // Never start audio or mark onboarding complete on an external intent.
        screen = Page.Practice
    }

    private var heldKey = 0
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode != KeyEvent.KEYCODE_VOLUME_UP && keyCode != KeyEvent.KEYCODE_VOLUME_DOWN)
            return super.onKeyDown(keyCode,event)
        if (event.repeatCount == 0 && practice.background && !practice.whole &&
            screen == Page.Practice && getSharedPreferences("controls", MODE_PRIVATE).getBoolean("keys", false)) {
            heldKey = keyCode
            event.startTracking()
        }
        if (kotlin.math.abs(heldKey) == keyCode) return true
        return super.onKeyDown(keyCode,event)
    }

    override fun onKeyLongPress(keyCode: Int, event: KeyEvent): Boolean {
        if (heldKey != 0 && heldKey == keyCode) {
            practice.stepLine(if (keyCode == KeyEvent.KEYCODE_VOLUME_UP) 1 else -1)
            heldKey = -keyCode
            return true
        }
        return super.onKeyLongPress(keyCode,event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (heldKey == 0 || kotlin.math.abs(heldKey) != keyCode) return super.onKeyUp(keyCode,event)
        if (heldKey > 0 && !event.isCanceled) runCatching {
            val direction = if (keyCode == KeyEvent.KEYCODE_VOLUME_UP) 1 else -1
            audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI)
        }
        heldKey = 0
        return true
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("page", screen.name)
        outState.putString("return", returnTo.name)
        outState.putBoolean("practicePermission", practicePermission)
        outState.putBoolean("test", test)
        super.onSaveInstanceState(outState)
    }

    override fun onStart() {
        super.onStart()
        contentResolver.registerContentObserver(Settings.System.CONTENT_URI, true, volumeObserver)
        val filter = IntentFilter().apply {
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(android.bluetooth.BluetoothDevice.ACTION_BOND_STATE_CHANGED)
        }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(receiver, filter, RECEIVER_EXPORTED)
        else registerReceiver(receiver, filter)
    }

    override fun onResume() {
        super.onResume()
        mode = selection.mode
        RelayService.refreshControls()
        if (practice.background) app.relay.practice.PlayerService.refresh(practice)
        checkAccess()
        refreshDevices()
        readVolume()
    }

    override fun onStop() {
        practice.leaveScreen()
        if(isFinishing && getSharedPreferences("public",0).getBoolean("erase",true)) practice.clearRecordings()
        deviceQuery?.cancel()
        contentResolver.unregisterContentObserver(volumeObserver)
        unregisterReceiver(receiver)
        heldKey = 0
        super.onStop()
    }

    override fun onDestroy() {
        audio.unregisterAudioDeviceCallback(callback)
        scope.cancel()
        super.onDestroy()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        refreshRate()
    }

    private fun refreshRate() {
        window.decorView.display?.let { screen ->
            val mode = screen.mode
            val hz = screen.supportedModes.filter {
                it.physicalWidth == mode.physicalWidth && it.physicalHeight == mode.physicalHeight &&
                    it.refreshRate <= 120.5f
            }.maxOfOrNull { it.refreshRate }
            val preferred = if (hz != null && hz >= 90f && look.fast && !look.lite) hz else 0f
            if (window.attributes.preferredRefreshRate != preferred)
                window.attributes = window.attributes.apply { preferredRefreshRate = preferred }
        }
    }

    private fun saveAppearance(value: Appearance) {
        look = value
        refreshRate()
        lookPrefs.edit().putBoolean("technical",value.technical).putBoolean("lite",value.lite).putString("accent", value.accent.name).putBoolean("snow", value.snow)
            .putBoolean("fast",value.fast).putFloat("scale",value.scale)
            .putBoolean("motion", value.motion).putBoolean("blur", value.blur).apply()
    }

    private fun navigate(to: Page) {
        if (screen == Page.Welcome && to != Page.Welcome) {
            lookPrefs.edit().putBoolean("onboarded",true).apply()
            returnTo = Page.Home
        }
        if ((to == Page.Practice || to == Page.Library) && RelayService.controller.current.active) return
        if (screen == Page.Practice && to != screen) practice.leaveScreen()
        if (to == Page.Devices || to == Page.Access) {
            if (screen in tabs || screen == Page.Permissions) returnTo = screen
            denied = false
            if (to == Page.Devices && !allowed(Manifest.permission.BLUETOOTH_CONNECT)) {
                screen = Page.Access
                return
            }
        }
        screen = if (to == Page.Back) returnTo else to
        if (screen == Page.Access) checkAccess()
    }

    private fun checkAccess() {
        bluetoothAllowed = allowed(Manifest.permission.BLUETOOTH_CONNECT)
        micAllowed = allowed(Manifest.permission.RECORD_AUDIO)
        noticesAllowed = notificationsReady()
        if (!micAllowed) practice.automatic = false
        missing = when {
            !allowed(Manifest.permission.BLUETOOTH_CONNECT) -> PermissionStep.Bluetooth
            !allowed(Manifest.permission.RECORD_AUDIO) -> PermissionStep.Microphone
            Build.VERSION.SDK_INT >= 33 && !allowed(Manifest.permission.POST_NOTIFICATIONS) -> PermissionStep.Notification
            !notificationsReady() -> PermissionStep.Settings
            else -> null
        }
        if (screen == Page.Access) {
            if ((returnTo == Page.Practice || returnTo == Page.Library) && allowed(Manifest.permission.BLUETOOTH_CONNECT)) screen = Page.Devices
            else if (missing == null) screen = if (output != null) returnTo else Page.Devices
        } else if (screen == Page.Devices && missing == PermissionStep.Bluetooth) {
            screen = Page.Access
        }
    }

    private fun ask() {
        val permission = missing?.permission
        if (permission == null || denied && !shouldShowRequestPermissionRationale(permission)) appSettings()
        else request.launch(permission)
    }

    private fun setAutomatic(enable: Boolean) {
        if (enable && !allowed(Manifest.permission.RECORD_AUDIO)) {
            practicePermission = true
            request.launch(Manifest.permission.RECORD_AUDIO)
        } else practice.automatic = enable
    }

    private fun refreshDevices() {
        if (isDestroyed) return
        deviceQuery?.cancel()
        deviceQuery = scope.launch {
            devices = withContext(Dispatchers.IO) { applicationContext.devices() }
            output = selection.resolve(devices)
            practice.onDevice(output)
            readVolume()
        }
    }

    private fun choose(address: String?, route: Output?) {
        selection.select(address, route)
        selectedAddress = address
        output = selection.resolve(devices)
        if (output != null) screen = returnTo
        else open(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
    }

    private fun toggle(check: Boolean) {
        if (RelayService.controller.current.active) {
            RelayService.stop()
            test = false
            return
        }
        if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
        checkAccess()
        if (missing != null) return navigate(Page.Access)
        val target = output ?: return navigate(Page.Devices)
        test = check
        RelayService.start(this, target, selection.mode)
    }

    private fun readVolume() {
        volume = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
    }

    private fun changeVolume(value: Int) {
        if (output == null || RelayService.controller.current.phase == Phase.Reconnecting) return
        runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, value, 0) }
            .onFailure { report(R.string.volume_error) }
        readVolume()
    }

    private fun openChat() {
        val direct = packageManager.getLaunchIntentForPackage("com.openai.chatgpt")
        if (direct != null && runCatching { startActivity(direct) }.isSuccess) return
        open(Intent(Intent.ACTION_VIEW, Uri.parse("https://chatgpt.com/")))
    }

    private fun appSettings() {
        if (missing == PermissionStep.Settings) {
            open(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
        } else applicationSettings()
    }

    private fun applicationSettings() {
        open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
    }

    private fun open(intent: Intent) {
        runCatching { startActivity(intent) }.onFailure { report(R.string.open_error) }
    }

    private fun report(id: Int) = Toast.makeText(this, id, Toast.LENGTH_LONG).show()
}
