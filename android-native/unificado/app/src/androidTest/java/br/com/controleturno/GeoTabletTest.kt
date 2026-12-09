package br.com.controleturno
import android.content.Intent
import android.location.*
import android.os.*
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Test
import org.junit.Assert.*
import org.json.JSONObject
class GeoTabletTest {
 @Test fun automaticVisitsOnTablet() {
    val instr=InstrumentationRegistry.getInstrumentation()
    val ctx=instr.targetContext
    val mgr=ctx.getSystemService(LocationManager::class.java)
    val power=ctx.getSystemService(PowerManager::class.java)
    val awake=power.isInteractive
    fun shell(s:String){instr.uiAutomation.executeShellCommand(s).use {android.os.ParcelFileDescriptor.AutoCloseInputStream(it).readBytes()}}
    val store=AppStore.get(ctx)
    val intent=Intent(ctx,WorkplaceService::class.java)
    // Drive the production callback with a private provider, leaving the system GPS intact.
    val callback=WorkplaceService()
    android.content.ContextWrapper::class.java.getDeclaredMethod("attachBaseContext",android.content.Context::class.java).apply {
        isAccessible=true
        invoke(callback,ctx)
    }
    val provider="turno_qa"
    fun point(lat:Double,accuracy:Float=5f) {
        mgr.setTestProviderLocation(provider, Location(provider).apply {
            latitude=lat; longitude=0.0;this.accuracy=accuracy;time=System.currentTimeMillis();elapsedRealtimeNanos=SystemClock.elapsedRealtimeNanos()
        })
        Thread.sleep(1700)
        instr.waitForIdleSync()
    }
    mgr.addTestProvider(provider,false,false,false,false,true,true,true,1,1)
    try {
        mgr.setTestProviderEnabled(provider,true)
        mgr.requestLocationUpdates(provider,0L,0f,callback,Looper.getMainLooper())
        instr.runOnMainSync {
            store.data.put("profile",JSONObject().put("group",3))
            store.data.put("workplace",JSONObject().put("lat",0.0).put("lon",0.0).put("enabled",true))
            store.save()
            ctx.startForegroundService(intent)
        }
        Thread.sleep(1800)
        point(0.0,200f)
        assertFalse(store.data.obj("workplace").has("open"))
        point(0.0)
        val day=store.data.obj("workplace").getString("open")
        point(0.0)
        point(0.00135,15f)
        assertEquals(day,store.data.obj("workplace").getString("open"))
        shell("input keyevent 223")
        Thread.sleep(1500)
        assertFalse(power.isInteractive)
        point(0.005)
        assertFalse(store.data.obj("workplace").has("open"))
        val visits=Store(ctx).data.obj("records").obj(day).visits()
        assertEquals(1,visits.size)
        assertTrue(visits.single().end!! > visits.single().start)
    } finally {
        ctx.stopService(intent);mgr.removeUpdates(callback);mgr.removeTestProvider(provider)
        if(awake) shell("input keyevent 224")
    }
 }
}
