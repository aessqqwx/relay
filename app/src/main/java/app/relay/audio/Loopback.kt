package app.relay.audio

import android.media.*
import android.os.SystemClock
import app.relay.R
import app.relay.bluetooth.Output
import kotlinx.coroutines.*
import kotlin.math.*

// Diagnostic sweep, 25 ms at -26 dBFS. Never monitor the microphone back into the earphone.
internal fun sweep() = ShortArray(RATE / 40) { i ->
    val t = i.toDouble() / RATE
    val envelope = sin(PI * i / (RATE / 40)).pow(2)
    (1600 * envelope * sin(2 * PI * t * (900 + 54000 * t))).roundToInt().toShort()
}

// Coarse normalized correlation in 4-sample steps. Reject silence and ambiguous echoes.
internal fun detectDelay(pcm: ShortArray, reference: ShortArray): Int? {
    val energy = reference.indices.step(4).sumOf { reference[it].toDouble().pow(2) }
    val scores = DoubleArray(((pcm.size - reference.size) / 4 + 1).coerceAtLeast(0))
    var best = 0
    for (n in scores.indices) {
        var sum = 0.0
        var power = 0.0
        for (i in reference.indices step 4) {
            val sample = pcm[n * 4 + i].toDouble()
            sum += sample * reference[i]
            power += sample * sample
        }
        if (power < reference.size * 4.0) continue
        scores[n] = abs(sum) / sqrt(energy * power)
        if (scores[n] > scores[best]) best = n
    }
    if (scores.isEmpty() || scores[best] < .38 ||
        scores.indices.any { abs(it - best) > RATE / 400 && scores[it] > scores[best] * .83 }) return null
    return (best * 4000.0 / RATE).roundToInt()
}

internal suspend fun loopback(manager: AudioManager, route: Output): Int? = withContext(Dispatchers.IO) {
    val job = currentCoroutineContext().job
    val tone = sweep()
    val pcm = ShortArray(RATE)
    try {
        AudioFocus(manager) { job.cancel() }.use { focus ->
            focus.acquire()
            Headphones(manager, route, RATE).use { phones ->
                PhoneMic(manager, phones::silence).use { mic ->
                    phones.open()
                    mic.open()
                    waitForRoute({job.isActive},phones,mic)
                    phones.unmute()
                    // Drain startup buffers with silence until both ports are streaming.
                    val deadline = SystemClock.elapsedRealtime() + 2200
                    var received = 0
                    var sent = 0
                    var primed = 0
                    while (received < pcm.size) {
                        job.ensureActive()
                        if (!phones.verified() || !mic.verified()) throw AudioFault(R.string.lost)
                        check(SystemClock.elapsedRealtime() < deadline)
                        if (primed < RATE / 5) phones.prime()
                        else if (sent < tone.size) {
                            val count = phones.track.write(tone,sent,tone.size-sent,AudioTrack.WRITE_NON_BLOCKING)
                            check(count >= 0)
                            sent += count
                        } else phones.prime()
                        val count = mic.record.read(pcm, received, min(FRAME,pcm.size-received), AudioRecord.READ_NON_BLOCKING)
                        check(count >= 0)
                        if (sent > 0) received += count else primed += count
                        if (count == 0) delay(2)
                    }
                }
            }
        }
        job.ensureActive()
        detectDelay(pcm,tone)
    } finally { pcm.fill(0) }
}
