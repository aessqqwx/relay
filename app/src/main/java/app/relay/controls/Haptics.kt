package app.relay.controls

import android.content.Context
import android.os.VibrationEffect
import android.os.VibratorManager

object Haptics {
    private fun prefs(context: Context) = context.getSharedPreferences("relay", Context.MODE_PRIVATE)

    fun enabled(context: Context) = prefs(context).getBoolean("haptics", false)

    fun enable(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean("haptics", value).apply()
        if (value) line(context)
    }

    fun line(context: Context) = pulse(context, longArrayOf(0, 20))
    fun restored(context: Context) = pulse(context, longArrayOf(0, 25, 70, 25))
    fun lost(context: Context) = pulse(context, longArrayOf(0, 45, 70, 45, 70, 45))

    private fun pulse(context: Context, timings: LongArray) {
        if (!enabled(context)) return
        runCatching {
            val vibrator = context.getSystemService(VibratorManager::class.java).defaultVibrator
            if (vibrator.hasVibrator()) vibrator.vibrate(VibrationEffect.createWaveform(timings, -1))
        }
    }
}
