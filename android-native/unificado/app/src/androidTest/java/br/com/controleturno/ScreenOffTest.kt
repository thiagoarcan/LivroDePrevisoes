package br.com.controleturno
import androidx.test.platform.app.InstrumentationRegistry
import java.time.LocalDateTime
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test
import org.junit.Assert.assertEquals
class ScreenOffTest {
 @Test fun schedule() {
  val ctx=InstrumentationRegistry.getInstrumentation().targetContext
  val target=LocalDateTime.now().plusMinutes(2).withSecond(0).withNano(0)
  val day=target.toLocalDate().toString()
  val store=Store(ctx)
  store.data.put("profile",JSONObject().put("name","Teste de alarme").put("group",3))
  store.data.put("overrides",JSONObject().put(day,19))
  store.data.put(ALARMS,JSONArray().put(JSONObject().put("id","physical").put("label","Teste tela apagada").put("scope","date").put("date",day).put("shift",19).put("anchor","start").put("offset",target.hour*60+target.minute-19*60).put("enabled",true)))
  store.save()
  ShiftAlarms.refreshSafely(ctx,store.data)
  assertEquals(target, ShiftAlarms.next(ctx)?.first)
  val instr=InstrumentationRegistry.getInstrumentation()
  val power=ctx.getSystemService(android.os.PowerManager::class.java)
  val notifications=ctx.getSystemService(android.app.NotificationManager::class.java)
  val interactive=power.isInteractive
  fun key(code:Int){ instr.uiAutomation.executeShellCommand("input keyevent "+code).use {
      android.os.ParcelFileDescriptor.AutoCloseInputStream(it).readBytes()
  }}
  try {
    key(223)
    Thread.sleep(1500)
    org.junit.Assert.assertFalse(power.isInteractive)
    val deadline=target.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()+25000
    val id=(target.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()/60000L).toInt()
    while(System.currentTimeMillis()<deadline && notifications.activeNotifications.none { it.id==id && it.tag=="jornada" }) Thread.sleep(1000)
    org.junit.Assert.assertTrue("Notificação de alarme entregue",notifications.activeNotifications.any { it.id==id && it.tag=="jornada" })
    notifications.cancel("jornada",id)
  } finally { if(interactive)key(224) }
 }
}
