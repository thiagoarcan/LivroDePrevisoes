package br.com.controleturno
import androidx.test.platform.app.InstrumentationRegistry
import android.net.Uri
import java.io.File
import java.time.YearMonth
import java.util.zip.ZipFile
import org.junit.Test
import org.junit.Assert.*
import org.json.JSONObject
class DeviceRoundTripTest {
 @Test fun roomEncryptedFileRestoreAndExcel() {
    val ctx=InstrumentationRegistry.getInstrumentation().targetContext
    val store=Store(ctx)
    store.data.put("profile", JSONObject().put("name","Operador QA").put("group",3))
    store.data.put("overrides",JSONObject().put("2026-10-31",19))
    store.data.put("records",JSONObject().put("2026-10-31",JSONObject().put("entry","2026-10-31T19:00").put("exit","2026-11-01T07:30").put("hett",90).put("just",5).put("bank",15)))
    store.save("Teste de integração")
    val reopened=Store(ctx); assertEquals("Operador QA",reopened.data.getJSONObject("profile").getString("name"))
    val file=File(ctx.cacheDir,"roundtrip.json")
    BackupFiles.write(ctx,Uri.fromFile(file),reopened.data.toString(),"senha-do-teste".toCharArray())
    val restored=BackupFiles.read(ctx,Uri.fromFile(file),"senha-do-teste".toCharArray())
    reopened.data.getJSONObject("profile").put("name","Alteração"); reopened.save()
    reopened.replaceFromBackup(restored)
    assertEquals("Operador QA",Store(ctx).data.getJSONObject("profile").getString("name"))
    val apkReport=File(ctx.cacheDir,"tablet.xlsx")
    apkReport.outputStream().use{ C04.export(ctx,Store(ctx).data,YearMonth.of(2026,10),it) }
    ZipFile(apkReport).use{ zip ->
        val xml=zip.getInputStream(zip.getEntry("xl/worksheets/sheet1.xml")).bufferedReader().readText()
        assertTrue(xml.contains("Operador QA"));assertTrue(xml.contains("OUTUBRO"));assertTrue(xml.contains("SUM(Z11:Z101)"));assertFalse(xml.contains("SUM(AI11:AI101)"))
    }
 }
}
