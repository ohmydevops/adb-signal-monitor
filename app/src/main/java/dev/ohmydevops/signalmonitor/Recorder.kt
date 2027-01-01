package dev.ohmydevops.signalmonitor

import android.app.*
import android.content.*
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
        job=CoroutineScope(worker).launch {
            var pruneAt=0L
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
                    val sims=radios(app)
                    ensureActive()
                    if(save) {
                        val fix=Gps.sample(app,start)
                        db.saveSignals(now,sims,fix,period)
                        if(fix!=null && sims.isNotEmpty()) saved.value=now
                    }
                    Snapshot(now,sims,if(sims.isEmpty()) "No active SIM detected" else null)
                } catch(e:SecurityException) {
                    Snapshot(now,emptyList(),"Phone permission required")
                } catch(e:Exception) {
                    ensureActive()
                    Snapshot(now,emptyList(),"Could not read or save signal data")
                }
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

class Recorder:Service() {
    override fun onBind(intent:Intent?)=null
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int {
        if(intent?.action=="stop") {
            stopSelf()
            return START_NOT_STICKY
        }
        val nm=getSystemService(NotificationManager::class.java)!!
        nm.createNotificationChannel(NotificationChannel("signal","Signal recording",NotificationManager.IMPORTANCE_LOW))
        val stop=PendingIntent.getService(this,0,Intent(this,Recorder::class.java).setAction("stop"),PendingIntent.FLAG_IMMUTABLE)
        val gps=Gps.enabled.value && Gps.allowed(this)
        val note=Notification.Builder(this,"signal").setSmallIcon(R.drawable.mark)
            .setContentTitle("Recording signal every ${Monitor.seconds.value} seconds").setContentText(if(gps) "Signal and GPS · Saved on this phone" else "Saved on this phone")
            .setContentIntent(PendingIntent.getActivity(this,1,Intent(this,MainActivity::class.java),PendingIntent.FLAG_IMMUTABLE))
            .setOngoing(true).addAction(Notification.Action.Builder(null as android.graphics.drawable.Icon?,"Stop",stop).build()).build()
        val special=if(Build.VERSION.SDK_INT>=34) android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        try {
            if(gps && Build.VERSION.SDK_INT>=29) {
                startForeground(1,note,special or android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
            } else if(Build.VERSION.SDK_INT>=34) startForeground(1,note,special)
            else if(Build.VERSION.SDK_INT>=29) startForeground(1,note,0)
            else startForeground(1,note)
        } catch(e:SecurityException) {
            Gps.stop()
            stopSelf()
            return START_NOT_STICKY
        }
        Monitor.update(this,background=true)
        return START_NOT_STICKY
    }
    override fun onDestroy() {
        Gps.stop()
        Monitor.update(this,background=false)
        super.onDestroy()
    }
}
