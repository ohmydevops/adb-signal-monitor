package dev.ohmydevops.signalmonitor

import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.content.Context
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.location.*
import android.os.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject

internal fun freshFix(age:Long) = age in 0..5000L

internal object Gps : LocationListener {
    val enabled=MutableStateFlow(false)
    val status=MutableStateFlow("Off")
    val changes=MutableStateFlow(0L)
    @Volatile private var fix:Location?=null
        set(value) { field=value; changes.value=value?.elapsedRealtimeNanos ?: 0L }
    private var manager:LocationManager?=null

    fun allowed(c:Context)=c.checkSelfPermission(ACCESS_FINE_LOCATION)==PERMISSION_GRANTED
    fun backgroundAllowed(c:Context)=Build.VERSION.SDK_INT<29 ||
        c.checkSelfPermission(android.Manifest.permission.ACCESS_BACKGROUND_LOCATION)==PERMISSION_GRANTED

    fun start(c:Context) {
        if(c.checkSelfPermission(ACCESS_FINE_LOCATION)!=PERMISSION_GRANTED) { status.value="Precise location is required"; return }
        val lm=c.applicationContext.getSystemService(LocationManager::class.java) ?: return
        try {
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER,5000L,0f,this,Looper.getMainLooper())
            manager=lm
            enabled.value=true
            status.value=if(lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) "Waiting for GPS" else "GPS off"
        } catch(e:SecurityException) {
            stop()
            status.value="Permission denied"
        } catch(e:IllegalArgumentException) {
            stop()
            status.value="GPS unavailable"
        }
    }

    fun stop() {
        enabled.value=false
        runCatching { manager?.removeUpdates(this) }
        manager=null
        fix=null
        status.value="Off"
    }

    override fun onProviderDisabled(provider:String) { fix=null; status.value="GPS off" }
    override fun onProviderEnabled(provider:String) { status.value="Waiting for GPS" }
    @Deprecated("Legacy callback")
    override fun onStatusChanged(provider:String?,status:Int,extras:Bundle?) {}
    override fun onLocationChanged(location:Location) {
        if(enabled.value) {
            fix=Location(location)
            status.value="Active"
        }
    }

    fun sample(c:Context,now:Long):JSONObject? {
        if(!enabled.value || !allowed(c)) return null
        val p=fix ?: return null
        if(!freshFix(now-p.elapsedRealtimeNanos/1000000L)) return null
        if(!runCatching { manager?.isProviderEnabled(LocationManager.GPS_PROVIDER)==true }.getOrDefault(false)) return null
        if(p.latitude !in -90.0..90.0 || p.longitude !in -180.0..180.0) return null
        return JSONObject().put("latitude",p.latitude).put("longitude",p.longitude)
            .put("fixEpochMillis",p.time).apply {
                if(p.hasAccuracy() && p.accuracy.isFinite()) put("accuracyMeters",p.accuracy)
            }
    }
}
