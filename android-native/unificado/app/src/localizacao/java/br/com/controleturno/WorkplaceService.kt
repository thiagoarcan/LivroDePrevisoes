package br.com.controleturno

import android.Manifest
import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.*
import android.os.Bundle
import android.os.IBinder
import android.os.SystemClock
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

internal fun Context.precise() = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED
internal interface FixListener : LocationListener {
    override fun onStatusChanged(provider:String?,status:Int,extras:Bundle?) {}
    override fun onProviderEnabled(provider:String) {}
    override fun onProviderDisabled(provider:String) {}
}
internal fun LocationManager.listen(listener:LocationListener): Boolean {
    var registered=false
    for(provider in listOf(LocationManager.GPS_PROVIDER,LocationManager.NETWORK_PROVIDER)) {
        if(provider in allProviders) {
            requestLocationUpdates(provider,10_000,0f,listener)
            registered=true
        }
    }
    return registered
}
internal fun Location.usable(limit:Double) = hasAccuracy() && accuracy<=limit &&
    (SystemClock.elapsedRealtimeNanos()-elapsedRealtimeNanos) in 0..60_000_000_000L

class WorkplaceService : Service(), FixListener {
    private val manager by lazy {getSystemService(LocationManager::class.java)}
    private val store by lazy {AppStore.get(this)}
    private val engine by lazy {Engine(this)}
    override fun onBind(intent:Intent?):IBinder?=null
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int {
        val cfg=store.data.optJSONObject("workplace")
        if(!precise() || cfg?.optBoolean("enabled")!=true) {stopSelf();return START_NOT_STICKY}
        val channel="workplace"
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(channel,"Marcação por localização",NotificationManager.IMPORTANCE_LOW))
        val pending=PendingIntent.getActivity(this,0,Intent(this,MainActivity::class.java),PendingIntent.FLAG_IMMUTABLE)
        try {
            startForeground(1907,Notification.Builder(this,channel).setSmallIcon(android.R.drawable.ic_menu_mylocation)
                .setContentTitle("Controle de Turno GPS").setContentText("Marcação por localização ativa")
                .setOngoing(true).setContentIntent(pending).build())
            if(!manager.listen(this)) {stopSelf();return START_NOT_STICKY}
        } catch(e:SecurityException) {stopSelf();return START_NOT_STICKY}
        return START_STICKY
    }
    override fun onDestroy() {manager.removeUpdates(this);super.onDestroy()}
    override fun onLocationChanged(location:Location) {
        val config=store.data.optJSONObject("workplace") ?: return
        if(!config.optBoolean("enabled")) return
        val radius=config.optDouble("radius",150.0)
        if(!location.usable(radius/2)) return
        val distance=FloatArray(1)
        Location.distanceBetween(config.getDouble("lat"),config.getDouble("lon"),location.latitude,location.longitude,distance)
        val inside=when {
            distance[0]+location.accuracy<=radius -> true
            distance[0]-location.accuracy>=radius -> false
            else -> return
        }
        val stamp=Instant.ofEpochMilli(location.time).atZone(ZoneId.systemDefault()).toLocalDateTime().truncatedTo(ChronoUnit.SECONDS)
        runCatching {
            if(recordBoundary(store.data,engine,inside,stamp)) {
                store.save(if(inside) "Entrada por localização" else "Saída por localização")
                store.locationChanged()
            }
        }.onFailure {android.util.Log.w("ControleTurnoGPS","Não foi possível registrar o ponto",it)}
    }
}
