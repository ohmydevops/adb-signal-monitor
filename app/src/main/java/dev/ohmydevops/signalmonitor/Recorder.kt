package dev.ohmydevops.signalmonitor

import android.app.*
import android.content.*
import android.provider.Settings
import android.os.Build
import android.os.SystemClock
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow

data class Snapshot(val time:Long, val sims:List<Reading>, val error:String?=null)

internal class SamplingClock {
    private var nextSave = 0L

    private var interval=0L
    fun saveDue(now:Long,period:Long=10000L):Boolean {
        if(interval!=0L && period!=interval) nextSave+=period-interval
        interval=period
        if(now < nextSave) return false
        nextSave = now + period
        return true
    }

    fun nextRead(start:Long, live:Boolean):Long =
        if(live) minOf(start + 1000L, nextSave) else nextSave
}

object Monitor {
    private val live=MutableStateFlow(false)
    private var dashboard=true
    private val clock=SamplingClock()
    private val worker=Dispatchers.IO.limitedParallelism(1)
    val samples=MutableStateFlow<List<Snapshot>>(emptyList())
    val seconds=MutableStateFlow(10)
    val saved=MutableStateFlow(0L)
    val recording=MutableStateFlow(false)
    private var visible=false
    private var job:Job?=null
    lateinit var db:Archive
    fun update(c:Context,screen:Boolean?=null,background:Boolean?=null,overview:Boolean?=null) {
        val app=c.applicationContext
        if(!::db.isInitialized) {
            db=Archive(app)
            seconds.value=app.getSharedPreferences("prefs",0).getInt("seconds",10)
        }
        screen?.let { visible=it }
        overview?.let { dashboard=it }
        live.value=visible && dashboard
        background?.let { recording.value=it }
        if(!visible && !recording.value) {
            if(Gps.enabled.value) Gps.stop()
            job?.cancel()
            job=null
            return
        }
        if(job?.isActive==true) return
        samples.value=emptyList()
        job=CoroutineScope(worker).launch {
            var pruneAt=0L
            var breakBefore=true
            while(isActive) {
                val start=SystemClock.elapsedRealtime()
                val period=seconds.value
                val save=clock.saveDue(start,period*1000L)
                val now=System.currentTimeMillis()
                val point=try {
                    if(start>=pruneAt) {
                        db.prune(app.getSharedPreferences("prefs",0).getInt("days",30))
                        pruneAt=start+3600000L
                    }
                    fun airplane()=Settings.Global.getInt(app.contentResolver,Settings.Global.AIRPLANE_MODE_ON,0)!=0
                    val paused=airplane()
                    val sims=if(paused) emptyList() else radios(app,includeCell=save)
                    ensureActive()
                    if(paused || airplane()) Snapshot(now,emptyList(),"Airplane mode · recording paused")
                    else {
                        if(save) {
                            val fix=Gps.sample(app,start)
                            db.saveSignals(now,sims,fix,period,breakBefore)
                            breakBefore=sims.isEmpty()
                            if(fix!=null && sims.isNotEmpty()) saved.value=now
                        }
                        Snapshot(now,sims,if(sims.isEmpty()) "No active SIM or radio off" else null)
                    }
                } catch(e:SecurityException) {
                    Snapshot(now,emptyList(),"Phone permission required")
                } catch(e:Exception) {
                    ensureActive()
                    Snapshot(now,emptyList(),"Could not read or save signal data")
                }
                if(point.sims.isEmpty()) breakBefore=true
                samples.value=(samples.value.filter { now-it.time in 0..60000 }+point).takeLast(61)
                // Recalculate immediately when returning from background or switching tabs.
                while(isActive) {
                    val fast=live.value
                    val wait=clock.nextRead(start,fast)-SystemClock.elapsedRealtime()
                    if(wait<=0 || withTimeoutOrNull(wait) { combine(live,seconds) { l,s -> l!=fast || s!=period }.first { it } }==null) break
                }
            }
        }
    }
}

private fun Context.boot()=Settings.Global.getInt(contentResolver,Settings.Global.BOOT_COUNT,-1)

internal fun Context.clearRecording() {
    getSharedPreferences("prefs",0).edit().remove("recordingBoot").remove("resumeGps").remove("upgradePending").apply()
}

internal fun Context.resumeRecording(visible:Boolean) {
    val prefs=getSharedPreferences("prefs",0)
    val currentBoot=boot()
    if(currentBoot<0 || prefs.getInt("recordingBoot",-2)!=currentBoot) return
    if(!visible) prefs.edit().putBoolean("upgradePending",true).apply()
    if(visible && !Monitor.recording.value && !prefs.getBoolean("upgradePending",false) &&
        prefs.getInt("recordingVersion",0)==BuildConfig.VERSION_CODE) return
    if(checkSelfPermission(android.Manifest.permission.READ_PHONE_STATE)!=android.content.pm.PackageManager.PERMISSION_GRANTED ||
        !getSystemService(NotificationManager::class.java)!!.areNotificationsEnabled()) return
    val restoreGps=(visible || Gps.backgroundAllowed(this)) && prefs.getBoolean("resumeGps",false) && Gps.allowed(this)
    if(Monitor.recording.value && (!restoreGps || Gps.enabled.value)) return
    val intent=Intent(this,Recorder::class.java).setAction(if(visible) "resume" else "upgrade")
    runCatching { startForegroundService(intent) }
}

class UpgradeReceiver:BroadcastReceiver() {
    override fun onReceive(context:Context,intent:Intent) {
        if(intent.action==Intent.ACTION_MY_PACKAGE_REPLACED) context.resumeRecording(false)
    }
}

class Recorder:Service() {
    override fun onBind(intent:Intent?)=null
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int {
        val prefs=getSharedPreferences("prefs",0)
        if(intent?.action=="stop") {
            clearRecording()
            stopSelf()
            return START_NOT_STICKY
        }
        val restoring=intent?.action=="upgrade" || intent?.action=="resume"
        if(restoring && prefs.getInt("recordingBoot",-2)!=boot()) {
            stopSelf()
            return START_NOT_STICKY
        }
        Monitor.seconds.value=prefs.getInt("seconds",10)
        val wantsGps=if(restoring) prefs.getBoolean("resumeGps",false) else Gps.enabled.value
        val canResume=restoring && (intent?.action=="resume" || Gps.backgroundAllowed(this))
        if(canResume && wantsGps && Gps.allowed(this) && !Gps.enabled.value) Gps.start(this)
        val nm=getSystemService(NotificationManager::class.java)!!
        nm.createNotificationChannel(NotificationChannel("signal","Signal recording",NotificationManager.IMPORTANCE_LOW))
        val stop=PendingIntent.getService(this,0,Intent(this,Recorder::class.java).setAction("stop"),PendingIntent.FLAG_IMMUTABLE)
        val gps=Gps.enabled.value && Gps.allowed(this)
        fun notification(gps:Boolean)=Notification.Builder(this,"signal").setSmallIcon(R.drawable.mark)
            .setContentTitle("Recording signal every ${Monitor.seconds.value} seconds").setContentText(if(gps) "Signal and GPS · Saved on this phone" else if(wantsGps) "Open the app to resume GPS" else "Saved on this phone")
            .setContentIntent(PendingIntent.getActivity(this,1,Intent(this,MainActivity::class.java),PendingIntent.FLAG_IMMUTABLE))
            .setOngoing(true).addAction(Notification.Action.Builder(null as android.graphics.drawable.Icon?,"Stop",stop).build()).build()
        val special=if(Build.VERSION.SDK_INT>=34) android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        fun promote(gps:Boolean) {
            val note=notification(gps)
            if(gps && Build.VERSION.SDK_INT>=29) {
                startForeground(1,note,special or android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
            } else if(Build.VERSION.SDK_INT>=34) startForeground(1,note,special)
            else if(Build.VERSION.SDK_INT>=29) startForeground(1,note,0)
            else startForeground(1,note)
        }
        try {
            promote(gps)
        } catch(e:SecurityException) {
            Gps.stop()
            // A location restriction must not discard the signal-only session.
            if(!gps || runCatching { promote(false) }.isFailure) {
                stopSelf()
                return START_NOT_STICKY
            }
        }
        prefs.edit().remove("upgradePending").putInt("recordingBoot",boot()).putInt("recordingVersion",BuildConfig.VERSION_CODE).putBoolean("resumeGps",wantsGps).apply()
        Monitor.update(this,background=true)
        return START_NOT_STICKY
    }
    override fun onDestroy() {
        Gps.stop()
        Monitor.update(this,background=false)
        super.onDestroy()
    }
}
