package app.relay

import android.content.Intent
import app.relay.practice.*
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.*
import app.relay.session.RelayService
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.Shadows.shadowOf
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration

/**
 * Exercise the same buttons a new user sees, without mutating Activity state.
 * Synthetic input only. These tests never use the host microphone or headset.
 */
@OptIn(ExperimentalComposeUiApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "ru-rRU-w360dp-h800dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FirstRunTest {
    private lateinit var window: View

    @org.junit.After fun resetFrames() {
        ShadowChoreographer.setPaused(false)
    }

    private fun settle() {
        repeat(24) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(35)) }
        // Native Robolectric needs a draw pass to commit the transformed bounds after a transition.
        val frame = Bitmap.createBitmap(window.width,window.height,Bitmap.Config.ARGB_8888)
        try { window.draw(Canvas(frame)) } finally { frame.recycle() }
    }

    private fun View.descendants(): Sequence<View> = sequence {
        yield(this@descendants)
        if (this@descendants is ViewGroup) {
            for (i in 0 until childCount) yieldAll(getChildAt(i).descendants())
        }
    }

    private fun SemanticsNode.labels() = config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
        config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()

    private fun find(label: String): SemanticsNode {
        val semantics = window.descendants().filterIsInstance<RootForTest>().first().semanticsOwner
        fun all(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::all)
        // The main looper uses a test clock. File and text preparation run on real dispatchers.
        val until = System.nanoTime() + 3_000_000_000L
        do {
            val nodes = all(semantics.rootSemanticsNode)
            nodes.firstOrNull { label in it.labels() && !it.boundsInWindow.isEmpty }?.let { return it }
            settle()
        } while (System.nanoTime() < until)
        screenshot("missing")
        error("Missing visible '$label'. Labels: ${all(semantics.rootSemanticsNode).map { it.labels() to it.boundsInWindow }}")
    }

    private fun enterText(text: String) {
        val root = window.descendants().filterIsInstance<RootForTest>().first().semanticsOwner.rootSemanticsNode
        fun input(node: SemanticsNode): SemanticsNode? =
            if (SemanticsActions.SetText in node.config) node else node.children.firstNotNullOfOrNull(::input)
        val field = checkNotNull(input(root))
        assertTrue(field.config[SemanticsActions.SetText].action?.invoke(androidx.compose.ui.text.AnnotatedString(text)) == true)
        settle()
    }

    private fun tap(label: String, capture: Boolean = false) {
        val center = find(label).boundsInWindow.center
        val now = SystemClock.uptimeMillis()
        if (capture) {
            ShadowChoreographer.setPaused(true)
            ShadowChoreographer.setFrameDelay(Duration.ofMillis(10))
        }
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(now, SystemClock.uptimeMillis(), action, center.x, center.y, 0)
            event.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
            try {
                assertTrue("No touch target for $label", window.dispatchTouchEvent(event))
            } finally { event.recycle() }
            val clock = shadowOf(Looper.getMainLooper())
            if (capture && action == MotionEvent.ACTION_UP) {
                clock.idleFor(Duration.ofMillis(20))
                val start = SystemClock.uptimeMillis()
                for (ms in listOf(0, 60, 130, 260)) {
                    clock.idleFor(Duration.ofMillis((start + ms - SystemClock.uptimeMillis()).coerceAtLeast(0)))
                    screenshot("transition-$ms")
                }
                ShadowChoreographer.setPaused(false)
            } else clock.idleFor(Duration.ofMillis(30))
        }
        settle()
    }

    private fun screenshot(name: String) {
        val output = System.getProperty("relay.screenDir")?.let(::File) ?: return
        output.mkdirs()
        val frame = Bitmap.createBitmap(window.width,window.height,Bitmap.Config.ARGB_8888)
        try {
            window.draw(Canvas(frame))
            File(output,"$name.png").outputStream().use { frame.compress(Bitmap.CompressFormat.PNG,100,it) }
        } finally { frame.recycle() }
    }

    @Test fun skippedPermissionsLeaveOfflineToolsAvailable() {
        Robolectric.buildActivity(MainActivity::class.java).setup().use { controller ->
            val activity = controller.get()
            window = activity.window.decorView
            settle()
            find("Говори в телефон")
            screenshot("01-welcome")
            tap("Продолжить")
            find("Разрешить Bluetooth")
            screenshot("02-permissions")
            tap("Настроить позже")
            find("Настроить доступ")
            find("ChatGPT")
            find("Принтер")
            screenshot("03-start")
            assertTrue(activity.getSharedPreferences("appearance",0).getBoolean("onboarded",false))
            tap("Плеер", capture = true)
            find("Мои материалы")
            find("Аудио")
            screenshot("04-materials")
            tap("Текст")
            find("Открыть TXT")
            screenshot("04-text")
            tap("Мои материалы")
            tap("Запись")
            find("Начать запись")
            screenshot("06-record")
            tap("Мои материалы")
            tap("Утилиты")
            find("Измерить задержку")
            screenshot("08-utilities")
            tap("Измерить задержку")
            tap("Выбрать наушники")
            find("Разрешить Bluetooth")
            tap("Вернуться")
            find("Выбрать наушники")
            tap("Назад")
            tap("Настройки")
            find("Микрофон и наушники")
            screenshot("09-settings")
            enterText("проверить звук")
            find("Технические данные")
            screenshot("search")
            tap("Проверить звук")
            find("Измерить задержку")
            controller.get().onBackPressedDispatcher.onBackPressed()
            settle()
            find("Технические данные")
            tap("Назад")
            find("Очистить поиск")
            tap("Очистить поиск")
            tap("Озвучка и паузы")
            screenshot("open-section")
            tap("Таймер")
            find("Пауза · 4 с")
            screenshot("10-timer")
            controller.recreate()
            window = controller.get().window.decorView
            settle()
            find("Пауза · 4 с")
            tap("Назад")
            tap("Назад")
            tap("Как пользоваться Relay")
            tap("Передать голос")
            find("Настроить доступ")
            assertFalse(RelayService.controller.current.active)
            assertFalse(RelayService.controller.practice)
            val appearance = controller.get().getSharedPreferences("appearance", 0)
            appearance.edit().putBoolean("lite",true).apply()
            controller.recreate()
            window = controller.get().window.decorView
            settle()
            find("Настроить доступ")
            screenshot("05-lite")
            appearance.edit().putBoolean("lite",false).apply()
            val share = Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, "Слышно хорошо. Повтори вторую строку.")
            controller.newIntent(share)
            settle()
            find("Отменить разбивку")
            screenshot("11-shared")
            tap("Утилиты")
            tap("Плеер")
            find("Отменить разбивку")
            tap("Открыть TXT")
            controller.recreate()
            window = controller.get().window.decorView
            settle()
            val editor = window
            window = android.view.inspector.WindowInspector.getGlobalWindowViews().last { it != editor }
            find("Заменить введённый текст?")
            tap("Отмена")
            window = editor
            find("Отменить разбивку")
            tap("Подготовить озвучку")
            find("Строка 1 из 2")
            find("Автосохранение")
            screenshot("12-ready")
            tap("Выбрать наушники")
            find("Разрешить Bluetooth")
            tap("Вернуться")
            find("Строка 1 из 2")
            assertFalse(RelayService.controller.current.active)
            assertFalse(RelayService.controller.practice)
        }
    }

    // Separate SDK sandboxes keep AndroidUiDispatcher bound to the right Choreographer.
    @Config(sdk = [35])
    @Test fun editLocalAudioWithoutText() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        app.getSharedPreferences("appearance",0).edit().putBoolean("onboarded",true).apply()
        for (res in listOf(R.mipmap.relay, R.mipmap.mono, R.mipmap.amber)) {
            val icon = app.getDrawable(res) as android.graphics.drawable.AdaptiveIconDrawable
            assertNotNull(icon.foreground)
            assertNotNull(icon.background)
            assertNotNull(icon.monochrome)
        }
        assertNotNull(app.getDrawable(R.drawable.signal))
        val store = MaterialStore(File(app.noBackupFilesDir,"materials-v1"))
        val id = java.util.UUID.randomUUID().toString()
        val info = MaterialInfo(id,"Пробная запись",12000,2,0,3000,false)
        val audio = ShortArray(12000*SAMPLES_PER_MS) { i ->
            (kotlin.math.sin(i * .15) * (9000 + 5000 * kotlin.math.cos(i * .002) + 3900 * kotlin.math.sin(i*.00008))).toInt().toShort()
        }
        store.write(Material(info,listOf(Fragment("",0,6000),Fragment("",6000,12000))),audio)
        Robolectric.buildActivity(MainActivity::class.java).setup().use { controller ->
            window = controller.get().window.decorView
            settle()
            tap("Плеер")
            find("Пробная запись")
            screenshot("materials")
            tap("Пробная запись")
            find("Разрезать")
            screenshot("edit-wave")
            tap("Разрезать")
            find("Кусок 2 из 3")
            tap("Отменить")
            find("Кусок 1 из 2")
            tap("Повторить правку")
            find("Кусок 2 из 3")
            tap("Склеить")
            find("Кусок 2 из 2")
            tap("Мои материалы")
            find("Пробная запись")
            ShadowChoreographer.setPaused(true)
            ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
            tap("Действия с материалом Пробная запись")
            val popup = android.view.inspector.WindowInspector.getGlobalWindowViews().last { it != window }
            window = popup
            find("Переименовать")
            find("Паузы")
            find("Удалить")
            screenshot("05-sheet")
        }
    }
}
