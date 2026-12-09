package br.com.controleturno
import android.location.*
import android.os.Looper
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Test
class ReferenceProbe {
 @Test fun checkRealFix() {
    val ctx=InstrumentationRegistry.getInstrumentation().targetContext
    val instr=InstrumentationRegistry.getInstrumentation()
    val activity=instr.startActivitySync(android.content.Intent(ctx,MainActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
    val mgr=ctx.getSystemService(LocationManager::class.java)
    val ready=CountDownLatch(1)
    val callback=object:FixListener {
      override fun onLocationChanged(location:Location){
        if (!location.isFromMockProvider && location.usable(40.0)) {
          Log.i("TurnoProbe","Amostra real aceita; precisao em metros: "+location.accuracy)
          ready.countDown()
        }
      }
    }
    try {
      for(p in listOf("gps","network")) if(mgr.isProviderEnabled(p))
         mgr.requestLocationUpdates(p,1000,0f,callback,Looper.getMainLooper())
      org.junit.Assert.assertTrue("Sem fixação real com precisão de até 40 m durante 120 s", ready.await(120,TimeUnit.SECONDS))
    } finally {mgr.removeUpdates(callback);instr.runOnMainSync { activity.finish() }}
 }
}
