package dev.ohmydevops.signalmonitor

import androidx.compose.foundation.*
import android.app.DatePickerDialog
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.*
import org.json.JSONObject

internal typealias Groups=List<Pair<Long,List<JSONObject>>>
internal enum class Window(val label:String,val minutes:Int,private val stepMinutes:Int) {
    MINUTE("1 min",1,0), FIVE("5 min",5,0), HOUR("1 hr",60,5),
    SIX("6 hr",360,15), DAY("24 hr",1440,60), WEEK("7 days",10080,360);
    val duration get()=minutes*60000L
    val step get()=stepMinutes*60
}

// A bucket represents one real instant, including all SIMs at that instant.
// No JSON1 dependency on older Android SQLite versions.
internal fun Archive.range(start:Long,window:Window,map:Boolean,step:Int=window.step,until:Long=start+window.duration):Groups {
    val width=(step*1000L).coerceAtLeast(1)
    val where=if(map) """AND slot>0 AND instr(data,'"location":{')>0""" else ""
    val sql="""SELECT time,data FROM history WHERE time IN (
        SELECT max(time) FROM history WHERE time>=? AND time<? $where
        GROUP BY (time-?)/$width,slot=0
    ) ORDER BY time DESC,slot"""
    return readableDatabase.rawQuery(sql,arrayOf(start.toString(),until.toString(),start.toString())).use {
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

internal fun dayBounds(date:LocalDate,zone:ZoneId):Pair<Long,Long> =
    date.atStartOfDay(zone).toInstant().toEpochMilli() to
        date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()

private val dayLabel=DateTimeFormatter.ofPattern("EEE, d MMM yyyy",Locale.ENGLISH)

@Composable private fun MapDays(date:LocalDate?,
    select:(LocalDate)->Unit,custom:()->Unit) {
    val context=LocalContext.current
    var today by remember { mutableStateOf(LocalDate.now()) }
    LaunchedEffect(Unit) {
        while(true) {
            today=LocalDate.now()
            delay(30000)
        }
    }
    val initial=date ?: today
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal=10.dp),
        horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        listOf("Today","Yesterday","2 days ago").forEachIndexed { i,label ->
            val day=today.minusDays(i.toLong())
            FilterChip(day==date,{select(day)},{Text(label)})
        }
        TextButton({
            DatePickerDialog(context,{ _,y,m,d -> select(LocalDate.of(y,m+1,d)) },
                initial.year,initial.monthValue-1,initial.dayOfMonth).apply {
                datePicker.maxDate=System.currentTimeMillis()
            }.show()
        }) { Text("Calendar") }
        TextButton(custom) { Text("Custom range") }
    }
}

@Composable internal fun Timeline(map:Boolean,live:Boolean=false,openSettings:()->Unit={},slots:Int=3,enabled:Int=1,options:(Int,Int)->Unit={_,_->},body:@Composable (Groups,Long,Window,Int,Grade)->Unit) {
    val c=LocalContext.current
    var ordinal by rememberSaveable { mutableIntStateOf(if(map) Window.DAY.ordinal else Window.HOUR.ordinal) }
    val window=Window.entries[ordinal]
    var end by rememberSaveable { mutableLongStateOf(System.currentTimeMillis()+1) }
    var savedDay by rememberSaveable { mutableStateOf(if(map && !live) LocalDate.now().toString() else null) }
    val date=savedDay?.let { LocalDate.parse(it) }
    val bounds=date?.let { dayBounds(it,ZoneId.systemDefault()) }
    val start=bounds?.first ?: (end-window.duration)
    val until=bounds?.second ?: end
    var refresh by remember { mutableIntStateOf(0) }
    var following by rememberSaveable { mutableStateOf(false) }
    val opened=remember { System.currentTimeMillis() }
    var resolution by rememberSaveable { mutableIntStateOf(if(map && !live) 60 else -1) }
    var grade by rememberSaveable { mutableStateOf(Grade.ALL) }
    var events by rememberSaveable { mutableStateOf(false) }
    val step=if(events) 0 else if(resolution<0) window.step else resolution
    var failed by remember { mutableStateOf(false) }
    var rows by remember(start,until,window,map,step,live,refresh,grade,events,slots) { mutableStateOf<Groups?>(null) }
    LaunchedEffect(start,until,window,map,step,live,refresh,grade,events,slots) {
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
            } else rows=withContext(Dispatchers.IO) {
                if(events || grade!=Grade.ALL) Monitor.db.filtered(start,until,grade,events,map,step,
                    if(!map && slots in 1..2) slots else 0)
                else Monitor.db.range(start,window,map,step,until)
            }
        }
        catch(e:CancellationException) { throw e }
        catch(e:Exception) { failed=true }
    }
    var choosing by remember { mutableStateOf(false) }
    fun chooseDay(day:LocalDate) {
        savedDay=day.toString()
        ordinal=Window.DAY.ordinal
        resolution=60
        end=dayBounds(day,ZoneId.systemDefault()).second
        refresh++
    }
    var custom by remember { mutableStateOf(false) }
    if(live) LiveSignal() else {
        if(map) MapDays(date,::chooseDay,{custom=true;choosing=true})
        val multiple=remember(rows) {
            rows.orEmpty().flatMap { it.second }.map { it.optInt("slot",0) }.filter { it>0 }.distinct().size>1
        }
        val summary=(date?.let(dayLabel::format) ?: window.label)+" · "+
            (if(events) "Cell changes" else if(step==0) "All samples" else "Every ${intervalText(step)}")+grade.suffix+
            (if(!map && multiple && slots in 1..2) " · SIM $slots" else "")
        FilterBar(summary,{custom=false;choosing=true},{
            if(date==null && until>=opened) end=System.currentTimeMillis()+1
            refresh++
        })
        if(choosing) {
            val daily=date!=null && !custom
            RangeFilters(map,daily,if(custom) Window.HOUR else window,
                if(custom) System.currentTimeMillis()+1 else until,if(custom) -1 else resolution,
                slots,enabled,grade,events,{choosing=false}) { span,finish,interval,sim,mask,quality,changes ->
                grade=quality
                events=changes
                if(!daily) savedDay=null
                ordinal=span.ordinal
                end=finish
                resolution=interval
                options(sim,mask)
                choosing=false
            }
        }
    }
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
            RouteMap(temporary,0L,true,true,{following=it},location) {}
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
                    if(enabled) FollowButton(following) { following=it }
                }
            }
        }
        data.isEmpty() && events -> Text("No matching cell changes with a saved GPS fix.",Modifier.padding(16.dp),color=muted)
        data.isEmpty() && grade!=Grade.ALL -> Text("No matching readings in this range.",Modifier.padding(16.dp),color=muted)
        data.isEmpty() && !map -> Text(clock(start)+" – "+clock(end-1)+" · No records in this range.",color=muted)
        data.isEmpty() -> Column(Modifier.padding(16.dp)) {
            Text("No saved GPS points for this "+if(date==null) "range." else "day.",color=muted)
            if(date!=null) TextButton({chooseDay(date.minusDays(1))}) { Text("‹ Previous day") }
        }
        map -> key(start,step,live,grade,events) {
            RouteMap(if(live) data else data.asReversed(),if(live) 0 else step*1000L,live,live && following,{following=it},preview) { time ->
                val bucket=step*1000L
                val bucketStart=start+(time-start)/bucket*bucket
                savedDay=null
                resolution=0
                ordinal=Window.FIVE.ordinal
                end=if(step==300) bucketStart+Window.FIVE.duration else time+1
            }
        }
        else -> body(data,start,window,step,grade)
    }
}
