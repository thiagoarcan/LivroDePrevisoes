package br.com.livrodeprevisoes.domain

import android.app.NotificationManager
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import br.com.livrodeprevisoes.alerts.AlarmRuntime
import br.com.livrodeprevisoes.alerts.BackgroundAlarmReceiver
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class AlarmeFisicoTest {
    @Test fun alarmeDoLivroEntregaNotificacaoEReconhecimentoCancela() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        check(ctx.packageName.endsWith(".verificacao"))
        val state = AlarmRuntime.get(ctx)
        val manager = ctx.getSystemService(NotificationManager::class.java)
        BackgroundAlarmReceiver.createChannel(manager)
        state.service.loadDemoData(true)
        val snapshot = state.service.snapshot()
        val rows = snapshot.getJSONObject("data").getJSONArray("events")
        val events = (0 until rows.length()).map { rows.getJSONObject(it) }
        events.forEach { it.put("hasAlarm",false) }
        val event = events.first { it.getString("status")=="pendente" }
        val id = event.getString("id")
        val due=java.time.ZonedDateTime.now().plusMinutes(1).withSecond(0).withNano(0)
        event.put("scheduledDate",due.toLocalDate().toString()).put("scheduledTime",due.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm")))
            .put("scheduledAt",due.toInstant().toString())
            .put("hasAlarm",true).put("useDefaultAlarmSettings",false)
            .put("alarmNotification",true).put("alarmVisual",false).put("alarmAudio",false)
            .put("alarmMinutesBefore",0).put("alarmRepeat",false)
            .put("alarmState","idle").put("alarmTriggerCount",0)
            .put("lastAlarmTriggeredAt",JSONObject.NULL).put("alarmSnoozedUntil",JSONObject.NULL)
        state.store.save(snapshot)
        state.schedule()
        val deadline = SystemClock.elapsedRealtime()+90000
        while(manager.activeNotifications.none { it.tag==id } && SystemClock.elapsedRealtime()<deadline)
            Thread.sleep(500)
        assertTrue("Notificação da previsão",manager.activeNotifications.any { it.tag==id })
        val audit = state.service.rows("eventHistory").last { it.optString("eventId")==id && it.optString("action")=="disparo_alarme" }
        assertTrue((0 until audit.getJSONArray("channels").length()).any { audit.getJSONArray("channels").getString(it)=="vibration" })
        assertEquals(1,state.service.rows("events").first { it.getString("id")==id }.getInt("alarmTriggerCount"))
        state.service.acknowledgeAlarm(id)
        state.schedule()
        assertFalse(manager.activeNotifications.any { it.tag==id })
    }
}
