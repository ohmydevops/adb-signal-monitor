package dev.ohmydevops.signalmonitor

import android.app.*
import android.content.*
import android.os.Build
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow

data class Snapshot(val time:Long, val sims:List<Reading>, val error:String?=null)

object Monitor {
    val samples=MutableStateFlow<List<Snapshot>>(emptyList())
    val recording=MutableStateFlow(false)
    private var visible=false
    private var job:Job?=null
    lateinit var db:Archive
    fun update(c:Context,screen:Boolean?=null,background:Boolean?=null) {
        val app=c.applicationContext
        if(!::db.isInitialized) db=Archive(app)
        screen?.let { visible=it }
        background?.let { recording.value=it }
        if(!visible && !recording.value) {
            job?.cancel()
            job=null
            return
        }
        if(job?.isActive==true) return
        job=CoroutineScope(Dispatchers.IO).launch {
            var ticks=0
            while(isActive) {
                val now=System.currentTimeMillis()
                val point=try {
                    if(ticks++%720==0) db.prune(app.getSharedPreferences("prefs",0).getInt("days",30))
                    val sims=radios(app)
                    ensureActive()
                    sims.forEach { db.save(now,it.slot,it.json()) }
                    Snapshot(now,sims,if(sims.isEmpty()) "No active SIM detected" else null)
                } catch(e:SecurityException) {
                    Snapshot(now,emptyList(),"Phone permission required")
                } catch(e:Exception) {
                    ensureActive()
                    Snapshot(now,emptyList(),"Could not read or save signal data")
                }
                samples.value=(samples.value.filter { now-it.time in 0..60000 }+point).takeLast(15)
                delay(5000)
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
        val note=Notification.Builder(this,"signal").setSmallIcon(R.drawable.mark)
            .setContentTitle("Recording signal every 5 seconds").setContentText("Saved on this phone")
            .setContentIntent(PendingIntent.getActivity(this,1,Intent(this,MainActivity::class.java),PendingIntent.FLAG_IMMUTABLE))
            .setOngoing(true).addAction(Notification.Action.Builder(null as android.graphics.drawable.Icon?,"Stop",stop).build()).build()
        if(Build.VERSION.SDK_INT>=34) startForeground(1,note,android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(1,note)
        Monitor.update(this,background=true)
        return START_NOT_STICKY
    }
    override fun onDestroy() {
        Monitor.update(this,background=false)
        super.onDestroy()
    }
}
