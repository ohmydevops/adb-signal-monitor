package dev.ohmydevops.signalmonitor

import androidx.compose.foundation.*
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import java.util.Calendar
import kotlinx.coroutines.*
import org.json.JSONObject

internal typealias Groups=List<Pair<Long,List<JSONObject>>>
internal enum class Window(val label:String,val minutes:Int,val step:Int) {
    MINUTE("1 min",1,0), FIVE("5 min",5,0), HOUR("1 hr",60,5),
    SIX("6 hr",360,15), DAY("24 hr",1440,60), WEEK("7 days",10080,360);
    val duration get()=minutes*60000L
    val bucket get()=step*60000L
}

// A bucket represents one real instant, including all SIMs at that instant.
// No JSON1 dependency on older Android SQLite versions.
internal fun Archive.range(start:Long,window:Window,map:Boolean,step:Int=window.step):Groups {
    val width=(step*60000L).coerceAtLeast(1)
    val where=if(map) """AND slot>0 AND instr(data,'"location":{')>0""" else ""
    val sql="""SELECT time,data FROM history WHERE time IN (
        SELECT max(time) FROM history WHERE time>=? AND time<? $where
        GROUP BY (time-?)/$width,slot=0
    ) ORDER BY time DESC,slot"""
    return readableDatabase.rawQuery(sql,arrayOf(start.toString(),(start+window.duration).toString(),start.toString())).use {
        val rows=linkedMapOf<Long,MutableList<JSONObject>>()
        while(it.moveToNext()) rows.getOrPut(it.getLong(0)){mutableListOf()}.add(JSONObject(it.getString(1)))
        if(map && step>0 && rows.size>1) markContinuousSegments(rows)
        rows.toList()
    }
}

// Verify every intervening GPS sample before linking two reduced points.
// The flag lives only in the display query, never in the archive or export.
private fun Archive.markContinuousSegments(rows:Map<Long,List<JSONObject>>) {
    val sql="""SELECT time, CASE WHEN instr(data,'"breakBefore":true')>0 THEN -1
        WHEN instr(data,'"intervalSeconds":')>0 THEN
          CAST(substr(data,instr(data,'"intervalSeconds":')+18,2) AS INTEGER) ELSE 5 END
        FROM history WHERE time>=? AND time<=? AND slot>0 AND instr(data,'"location":{')>0
        ORDER BY time,slot"""
    val first=rows.keys.min()
    var previous=first
    var continuous=true
    readableDatabase.rawQuery(sql,arrayOf(first.toString(),rows.keys.max().toString())).use { cursor ->
        while(cursor.moveToNext()) {
            val time=cursor.getLong(0)
            if(time==previous) continue
            val interval=cursor.getInt(1)
            continuous=continuous && interval>0 && connected(previous,time,interval)
            rows[time]?.let { group ->
                if(continuous) group.first().put("linkedToPrevious",true)
                continuous=true
            }
            previous=time
        }
    }
}

internal fun connected(a:Long,b:Long,seconds:Int) = b-a in 1..(seconds*1000L+3500L)

@Composable internal fun Timeline(map:Boolean,openSettings:()->Unit={},filters:@Composable ()->Unit={},body:@Composable (Groups,Long,Window,Int)->Unit) {
    val c=LocalContext.current
    var ordinal by rememberSaveable { mutableIntStateOf(Window.FIVE.ordinal) }
    val window=Window.entries[ordinal]
    var end by rememberSaveable { mutableLongStateOf(System.currentTimeMillis()+1) }
    val start=end-window.duration
    var live by rememberSaveable { mutableStateOf(map) }
    var following by rememberSaveable { mutableStateOf(false) }
    val opened=rememberSaveable { System.currentTimeMillis() }
    var resolution by rememberSaveable { mutableIntStateOf(-1) }
    val step=if(resolution<0) window.step else resolution
    var failed by remember { mutableStateOf(false) }
    var rows by remember(start,window,map,step,live) { mutableStateOf<Groups?>(null) }
    LaunchedEffect(start,window,map,step,live) {
        failed=false
        try {
            if(live) {
                var next=opened
                var accumulated:Groups=emptyList()
                Monitor.saved.collect { saved ->
                    if(saved>=next) {
                        val chunk=withContext(Dispatchers.IO) {
                            Monitor.db.readableDatabase.rawQuery(
                                """SELECT time,data FROM history WHERE time>=? AND time<=? AND slot>0 AND instr(data,'"location":{')>0 ORDER BY time,slot""",
                                arrayOf(next.toString(),saved.toString())).use { cursor ->
                                val groups=linkedMapOf<Long,MutableList<JSONObject>>()
                                while(cursor.moveToNext()) groups.getOrPut(cursor.getLong(0)){mutableListOf()}.add(JSONObject(cursor.getString(1)))
                                groups.toList()
                            }
                        }
                        next=saved+1
                        accumulated=accumulated+chunk
                    }
                    rows=accumulated
                }
            } else rows=withContext(Dispatchers.IO) { Monitor.db.range(start,window,map,step) }
        }
        catch(e:CancellationException) { throw e }
        catch(e:Exception) { failed=true }
    }
    var choosing by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(horizontal=if(map) 12.dp else 0.dp),horizontalArrangement=Arrangement.SpaceBetween) {
        if(map) FilterChip(live,{live=true},{Text("Live")})
        if(live) FilterChip(following,{following=!following},{Text(if(following) "Locked" else "Follow GPS")})
        TextButton({choosing=true}) {
            Text(if(live) "History ▾" else window.label+" · "+(if(step==0) "All" else "$step min")+" · Filters ▾")
        }
        if(!live) TextButton({end=System.currentTimeMillis()+1}) { Text("Latest") }
    }
    if(live) LiveSignal()
    val controls:@Composable ()->Unit = {
        FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            Window.entries.forEach { w ->
                FilterChip(w==window,{ordinal=w.ordinal; if(resolution>=w.minutes || resolution==0 && w.minutes>360) resolution=-1},{Text(w.label)})
            }
        }
        Text(clock(start)+"  –  "+clock(end-1),fontSize=13.sp)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            TextButton({end-=window.duration}) { Text("‹ Older") }
            TextButton({
                val cal=Calendar.getInstance().apply { timeInMillis=start }
                DatePickerDialog(c,{ _,year,month,day ->
                    TimePickerDialog(c,{ _,hour,minute ->
                        cal.set(year,month,day,hour,minute,0)
                        cal.set(Calendar.MILLISECOND,0)
                        end=cal.timeInMillis+window.duration
                    },cal.get(Calendar.HOUR_OF_DAY),cal.get(Calendar.MINUTE),true).show()
                },cal.get(Calendar.YEAR),cal.get(Calendar.MONTH),cal.get(Calendar.DAY_OF_MONTH)).show()
            }) { Text("Set start") }
            TextButton({end=minOf(end+window.duration,System.currentTimeMillis()+1)},enabled=end<System.currentTimeMillis()) { Text("Newer ›") }
        }
        Text("Show samples",color=muted)
        FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            for(n in listOf(-1,0,1,5,15,30,60).filter { it<window.minutes && (it!=0 || window.minutes<=360) }) {
                FilterChip(resolution==n,{resolution=n},{Text(when(n) {
                    -1 -> "Auto"
                    0 -> "All"
                    else -> "$n min"
                })})
            }
        }
        Text(if(step==0) "Every recorded "+(if(map) "GPS point" else "sample")
            else "Last "+(if(map) "GPS point" else "signal and speed test")+" per $step min",color=muted,fontSize=13.sp)
    }
    if(choosing) AlertDialog(onDismissRequest={choosing=false},
        text={ Column(Modifier.verticalScroll(rememberScrollState())) { controls();filters() } },
        confirmButton={ TextButton({choosing=false; live=false}) { Text("Done") } })
    // A live fix can arrive between scheduled writes. Preview it only in memory.
    val preview by produceState<JSONObject?>(null,live,following) {
        value=null
        if(live && following) Gps.changes.collect {
            value=Gps.sample(c,android.os.SystemClock.elapsedRealtime())
        }
    }
    val data=rows
    when {
        failed -> Text("Could not load readings.")
        data==null -> LinearProgressIndicator()
        data.isEmpty() && live && following && preview!=null -> {
            val location=requireNotNull(preview)
            val temporary=listOf(location.getLong("fixEpochMillis") to listOf(JSONObject().put("location",location)))
            RouteMap(temporary,0L,true,true,{following=false},location) {}
        }
        data.isEmpty() && live -> {
            val status by Gps.status.collectAsState()
            val seconds by Monitor.seconds.collectAsState()
            val enabled by Gps.enabled.collectAsState()
            Column(Modifier.padding(16.dp)) {
                Panel(if(enabled) "GPS · $status" else "Start a live route") {
                    Text(if(enabled) "Waiting for a fresh GPS fix · every ${seconds}s"
                         else "Turn on Include location to see new readings here.",color=muted)
                    if(!enabled) Button(openSettings) { Text("Open settings") }
                    if(live) FilterChip(following,{following=!following},{Text(if(following) "Locked" else "Follow GPS")})
        TextButton({choosing=true}) { Text("View a saved route") }
                }
            }
        }
        data.isEmpty() && !map -> Text(clock(start)+" – "+clock(end-1)+" · No records in this range.",color=muted)
        data.isEmpty() -> Text("No GPS points in this range.",Modifier.padding(16.dp),color=muted)
        map -> key(start,step,live) {
            RouteMap(if(live) data else data.asReversed(),if(live) 0 else step*60000L,live,live && following,{following=false},preview) { time ->
                val bucket=step*60000L
                val bucketStart=start+(time-start)/bucket*bucket
                resolution=0
                ordinal=Window.FIVE.ordinal
                end=if(step==5) bucketStart+Window.FIVE.duration else time+1
            }
        }
        else -> body(data,start,window,step)
    }
}
