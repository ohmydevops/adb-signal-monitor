package dev.ohmydevops.signalmonitor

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
internal fun Archive.range(start:Long,window:Window,map:Boolean):Groups {
    val width=window.bucket.coerceAtLeast(1)
    val where=if(map) """AND slot>0 AND instr(data,'"location":{')>0""" else ""
    val sql="""SELECT time,data FROM history WHERE time IN (
        SELECT max(time) FROM history WHERE time>=? AND time<? $where
        GROUP BY (time-?)/$width,slot=0
    ) ORDER BY time DESC,slot"""
    return readableDatabase.rawQuery(sql,arrayOf(start.toString(),(start+window.duration).toString(),start.toString())).use {
        val rows=linkedMapOf<Long,MutableList<JSONObject>>()
        while(it.moveToNext()) rows.getOrPut(it.getLong(0)){mutableListOf()}.add(JSONObject(it.getString(1)))
        rows.toList()
    }
}

@Composable internal fun Timeline(map:Boolean,body:@Composable (Groups,Long,Window)->Unit) {
    val c=LocalContext.current
    var ordinal by rememberSaveable { mutableIntStateOf(Window.FIVE.ordinal) }
    val window=Window.entries[ordinal]
    var end by rememberSaveable { mutableLongStateOf(System.currentTimeMillis()+1) }
    val start=end-window.duration
    var failed by remember { mutableStateOf(false) }
    var rows by remember(start,window,map) { mutableStateOf<Groups?>(null) }
    LaunchedEffect(start,window,map) {
        failed=false
        try { rows=withContext(Dispatchers.IO) { Monitor.db.range(start,window,map) } }
        catch(e:CancellationException) { throw e }
        catch(e:Exception) { failed=true }
    }
    Panel(if(map) "Signal map" else "Signal charts") {
        FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            Window.entries.forEach { w ->
                FilterChip(w==window,{ordinal=w.ordinal},{Text(w.label)})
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
        Text(if(window.step==0) "Every recorded "+(if(map) "GPS point" else "sample")
            else "Last "+(if(map) "GPS point" else "signal and speed test")+" per ${window.step} min",color=muted,fontSize=13.sp)
    }
    val data=rows
    when {
        failed -> Text("Could not load readings.")
        data==null -> LinearProgressIndicator()
        data.isEmpty() -> Text(if(map) "No GPS points in this range. Enable Include location in Settings and wait for a GPS fix." else "No readings in this range.",color=muted)
        map -> RouteMap(data.asReversed(),window.bucket) { time ->
            val bucketStart=start+(time-start)/window.bucket*window.bucket
            ordinal=Window.FIVE.ordinal
            end=if(window.step==5) bucketStart+Window.FIVE.duration else time+1
        }
        else -> body(data,start,window)
    }
}
