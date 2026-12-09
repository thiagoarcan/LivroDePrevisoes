package br.com.livrodeprevisoes.alerts

import android.content.Context
import android.media.AudioAttributes
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator

/** Finite alarm pulses. A simultaneous lower-priority event cannot shorten a stronger warning. */
internal object ForecastVibration {
    private data class Pattern(val priority: String, val gapMs: Long)
    private val patterns = listOf(
        Pattern("Baixa", 950), Pattern("Normal", 550), Pattern("Alta", 350),
        Pattern("Crítica", 200), Pattern("Urgente", 100)
    )
    private const val PULSE_MS = 250L
    private val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
    private var activeUntil = 0L
    private var activeRank = -1

    fun available(context: Context) = context.getSystemService(Vibrator::class.java)?.hasVibrator() == true

    @Synchronized fun dispatch(context: Context, priority: String): Boolean {
        val motor = context.getSystemService(Vibrator::class.java) ?: return false
        if (!motor.hasVibrator()) return false
        val rank = patterns.indexOfFirst { it.priority == priority }.takeIf { it >= 0 } ?: 1
        val now = SystemClock.elapsedRealtime()
        if (now < activeUntil && rank < activeRank) return false
        val timings = LongArray(2 * (rank + 2)) { index ->
            when {
                index == 0 -> 0L
                index % 2 == 1 -> PULSE_MS
                else -> patterns[rank].gapMs
            }
        }
        val amplitudes = IntArray(timings.size) { if (it % 2 == 1) 255 else 0 }
        return try {
            motor.vibrate(VibrationEffect.createWaveform(timings, amplitudes, -1), attributes)
            activeUntil = now + timings.sum()
            activeRank = rank
            true
        } catch (error: RuntimeException) {
            android.util.Log.w("LivroAlarms", "Falha ao solicitar vibração da previsão", error)
            false
        }
    }
}
