package br.com.livrodeprevisoes.domain

import android.media.AudioManager
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.os.Vibrator
import androidx.test.platform.app.InstrumentationRegistry
import br.com.livrodeprevisoes.alerts.ForecastVibration
import org.junit.Assert.*
import org.junit.Test

class VibracaoFisicaTest {
    @Test fun verificaCincoPrioridadesEmModoSonoroEVibratorio() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val ctx = inst.targetContext
        check(ctx.packageName.endsWith(".verificacao"))
        val audio = ctx.getSystemService(AudioManager::class.java)
        val original = audio.ringerMode
        val motor = ctx.getSystemService(Vibrator::class.java)
        assertTrue(motor.hasVibrator())
        fun dump() = ParcelFileDescriptor.AutoCloseInputStream(
            inst.uiAutomation.executeShellCommand("dumpsys vibrator")
        ).bufferedReader().use { it.readText() }
        try {
            for (mode in listOf(AudioManager.RINGER_MODE_NORMAL, AudioManager.RINGER_MODE_VIBRATE)) {
                audio.ringerMode = mode
                SystemClock.sleep(500)
                assertEquals(mode,audio.ringerMode)
                for ((rank,priority) in listOf("Baixa","Normal","Alta","Crítica","Urgente").withIndex()) {
                    assertTrue(ForecastVibration.dispatch(ctx,priority))
                    val periodMs = listOf(1200L, 800L, 600L, 450L, 350L)[rank]
                    val expected = mutableListOf(0L, 250L)
                    repeat(rank + 1) { expected.add(periodMs - 250L); expected.add(250L) }
                    val duration = expected.sum()
                    val evidence = dump().lineSequence().firstOrNull {
                        it.contains(ctx.packageName) && it.contains("usageHint: 4") &&
                            it.contains("mTimings=$expected") && it.contains("255")
                    }
                    assertNotNull("Pedido ao motor com amplitude máxima e uso de alarme em $priority, modo $mode",evidence)
                    SystemClock.sleep(duration+200)
                }
            }
        } finally { motor.cancel(); audio.ringerMode=original }
    }
}
