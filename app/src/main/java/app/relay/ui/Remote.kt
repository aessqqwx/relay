package app.relay.ui

import android.annotation.SuppressLint
import android.app.Service
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.provider.Settings
import android.view.*
import android.widget.LinearLayout
import android.widget.TextView
import app.relay.practice.Practice
import app.relay.session.*
import kotlin.math.roundToInt

// The foreground service owns this one small window. No capture, accessibility or global key hooks.
internal class Remote(private val host: Service) {
    private val prefs = host.getSharedPreferences("controls", 0)
    private val manager = host.getSystemService(WindowManager::class.java)
    private var view: LinearLayout? = null
    private var hidden = false
    private val dp = host.resources.displayMetrics.density
    private val params = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
        PixelFormat.TRANSLUCENT
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        x = (dp*12).roundToInt()
        y = (dp*96).roundToInt()
        title = "Relay"
    }

    fun live(state: SessionState) {
        if (!state.active || state.phase == Phase.Stopping) return dismiss()
        render(state.phase == Phase.Running && !state.muted) {
            if (state.phase == Phase.Running) {
                button(if (state.muted) "▶" else "Ⅱ", if (state.muted) "Включить микрофон" else "Пауза") {
                    RelayService.mute(!RelayService.controller.current.muted)
                }
            } else button("…", "Ожидание подключения", null)
            button("■", "Остановить связь") { RelayService.stop() }
        }
    }

    fun player(p: Practice) {
        if (!p.background || !p.busy) return dismiss()
        render(!p.paused && !p.waiting) {
            button("◀", if (p.whole) "Назад 10 секунд" else "Предыдущая строка") {
                if (p.whole) p.jump(-10000) else p.stepLine(-1)
            }
            button(if (p.paused) "▶" else "Ⅱ", if (p.paused) "Продолжить" else "Пауза") { p.pause(!p.paused) }
            button("▶|", if (p.whole) "Вперёд 10 секунд" else "Следующая строка") {
                if (p.whole) p.jump(10000) else p.stepLine(1)
            }
            button("■", "Остановить") { p.stop() }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun render(active: Boolean, content: LinearLayout.() -> Unit) {
        if (!prefs.getBoolean("remote",false) || !Settings.canDrawOverlays(host)) {
            hidden = false
            return dismiss()
        }
        if (hidden) return
        val row = view ?: LinearLayout(host).apply {
            background = GradientDrawable().apply {
                setColor(0xF0212024.toInt())
                cornerRadius = 28 * dp
                setStroke(dp.roundToInt(),0x555F5954)
            }
        }
        row.removeAllViews()
        val handle = row.button("⠿", "Перетащить пульт", null)
        handle.setTextColor(if (active) 0xffffb38d.toInt() else 0xffaaa6a5.toInt())
        val indicator = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (active) 0xffffb38d.toInt() else 0xffaaa6a5.toInt())
            setSize((7*dp).roundToInt(), (7*dp).roundToInt())
        }
        handle.setPadding((9*dp).roundToInt(), 0, 0, 0)
        handle.setCompoundDrawablesWithIntrinsicBounds(indicator,null,null,null)
        var startX = 0f
        var startY = 0f
        handle.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { startX = e.rawX - params.x; startY = e.rawY - params.y }
                MotionEvent.ACTION_MOVE -> {
                    val bounds = manager.currentWindowMetrics.bounds
                    params.x = (e.rawX-startX).roundToInt().coerceIn(0,(bounds.width()-row.width).coerceAtLeast(0))
                    params.y = (e.rawY-startY).roundToInt().coerceIn(0,(bounds.height()-row.height).coerceAtLeast(0))
                    runCatching { manager.updateViewLayout(row,params) }
                }
            }
            true
        }
        row.content()
        row.button("×","Скрыть пульт до конца сеанса") { hidden = true; dismiss() }
        if (view == null) runCatching { manager.addView(row,params); view = row }
    }

    private fun LinearLayout.button(symbol: String, description: String, action: (() -> Unit)?): TextView {
        val button = TextView(host).apply {
            text = symbol
            textSize = 17f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            contentDescription = description
            filterTouchesWhenObscured = true
            if (action != null) setOnClickListener { action() }
        }
        addView(button, (44*dp).roundToInt(),(48*dp).roundToInt())
        return button
    }

    fun dismiss() {
        view?.let { runCatching { manager.removeViewImmediate(it) } }
        view = null
    }
}
