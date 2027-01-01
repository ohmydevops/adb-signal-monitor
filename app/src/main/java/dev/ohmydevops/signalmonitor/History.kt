package dev.ohmydevops.signalmonitor

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import org.json.JSONObject
import java.text.DateFormat
import java.util.Calendar
import java.util.Date

@Composable internal fun MenuIcon(index:Int,color:Color) {
    Canvas(Modifier.size(22.dp)) {
        val u=size.width/24
        fun line(a:Int,b:Int,c:Int,d:Int)=drawLine(color,Offset(a*u,b*u),Offset(c*u,d*u),1.9f*u)
        fun ring(x:Int,y:Int,r:Int)=drawCircle(color,r*u,Offset(x*u,y*u),style=Stroke(1.8f*u))
        when(index) {
            0 -> for(i in 0..3) line(4+i*5,20,4+i*5,16-i*4)
            1 -> for(i in 0..2) { line(3,6+6*i,5,6+6*i); line(8,6+6*i,21,6+6*i) }
            2 -> { ring(12,12,9); line(12,6,12,12); line(12,12,16,15) }
            3 -> { drawArc(color,150f,240f,false,Offset(2*u,4*u),androidx.compose.ui.geometry.Size(20*u,20*u),style=Stroke(2*u)); line(12,15,17,9); ring(12,15,1) }
            4 -> for(i in 0..2) {
                val x=if(i==1) 16 else 8
                val y=6+6*i
                line(2,y,x-2,y); ring(x,y,2); line(x+2,y,22,y)
            }
            6 -> { ring(12,9,6); ring(12,9,2); line(7,13,12,22); line(17,13,12,22) }
            else -> for(x in listOf(2,22)) {
                line(12,7,x,4);line(x,4,x,18);line(x,18,12,21);line(12,7,12,21)
            }
        }
    }
}

private val metrics=linkedMapOf("rsrpDbm" to "RSRP · dBm","rsrqDb" to "RSRQ · dB",
    "snrDb" to "RSSNR / SINR · dB","rssiDbm" to "RSSI · dBm","bars" to "Signal bars",
    "downMbps" to "Download · Mbps","upMbps" to "Upload · Mbps",
    "httpsMs" to "HTTPS · ms","variationMs" to "Variation · ms")


@Composable private fun ListFilters(start:Long,end:Long,slot:Int,initial:List<Int>,dismiss:()->Unit,
    apply:(Long,Long,Int)->Unit) {
    val context=androidx.compose.ui.platform.LocalContext.current
    var from by remember { mutableLongStateOf(start) }
    var until by remember { mutableLongStateOf(end) }
    var selected by remember { mutableIntStateOf(slot) }
    val choices by produceState(initial,from,until) {
        value=withContext(Dispatchers.IO) { Monitor.db.slots(from,until) }
    }
    fun choose(time:Long,done:(Long)->Unit) {
        val cal=java.util.Calendar.getInstance()
        if(time!=0L && time!=Long.MAX_VALUE) cal.timeInMillis=time
        android.app.DatePickerDialog(context,{ _,year,month,day ->
            android.app.TimePickerDialog(context,{ _,hour,minute ->
                cal.set(year,month,day,hour,minute,0)
                cal.set(java.util.Calendar.MILLISECOND,0)
                done(cal.timeInMillis)
            },cal.get(Calendar.HOUR_OF_DAY),cal.get(Calendar.MINUTE),true).show()
        },cal.get(Calendar.YEAR),cal.get(Calendar.MONTH),cal.get(Calendar.DAY_OF_MONTH)).show()
    }
    AlertDialog(onDismissRequest=dismiss,title={Text("List filters")},text={
        Column(Modifier.verticalScroll(rememberScrollState())) {
            TextButton({choose(from){from=it}}) {Text("From · "+if(from==0L) "Beginning" else clock(from))}
            TextButton({choose(if(until==Long.MAX_VALUE) until else until-1){until=it+60000}}) {
                Text("Through · "+if(until==Long.MAX_VALUE) "Latest" else clock(until-1))
            }
            if(from>=until) Text("Choose an end after the start.",color=muted)
            if(choices.size>1) FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                for(sim in listOf(0)+choices) FilterChip(selected==sim || sim==0 && selected !in choices,
                    {selected=sim},{Text(if(sim==0) "All" else "SIM $sim")})
            }
        }
    },confirmButton={TextButton({apply(from,until,if(choices.size>1 && selected in choices) selected else 0)},enabled=from<until) {Text("Apply")}},
        dismissButton={TextButton({apply(0,Long.MAX_VALUE,0)}) {Text("Reset")}})
}

@Composable internal fun History() {
    var cursors by rememberSaveable { mutableStateOf(longArrayOf(Long.MAX_VALUE)) }
    var mode by rememberSaveable { mutableStateOf("Chart") }
    var enabled by rememberSaveable { mutableIntStateOf(1) }
    var slots by rememberSaveable { mutableIntStateOf(3) }
    var retry by remember { mutableIntStateOf(0) }
    var failed by remember { mutableStateOf(false) }
    var data by remember { mutableStateOf<Groups?>(null) }
    val list=rememberLazyListState()
    var startAt by rememberSaveable { mutableLongStateOf(0L) }
    var endAt by rememberSaveable { mutableLongStateOf(Long.MAX_VALUE) }
    var slot by rememberSaveable { mutableIntStateOf(0) }
    var showFilters by remember { mutableStateOf(false) }
    var available by remember { mutableStateOf(emptyList<Int>()) }
    LaunchedEffect(cursors,retry,mode,startAt,endAt,slot) {
        if(mode!="List" && mode!="Cells") return@LaunchedEffect
        val before=cursors.last()
        data=null
        failed=false
        list.scrollToItem(0)
        try {
            val listing=mode=="List"
            if(listing) {
                available=withContext(Dispatchers.IO) {Monitor.db.slots(startAt,endAt)}
                if(slot!=0 && (available.size<=1 || slot !in available)) {
                    slot=0
                    cursors=longArrayOf(Long.MAX_VALUE)
                    return@LaunchedEffect
                }
            }
            data=withContext(Dispatchers.IO) {
                val entries=if(listing) Monitor.db.recent(minOf(before,endAt),start=startAt,slot=slot)
                    else Monitor.db.recent(before,true)
                entries.groupBy({it.first},{it.second}).toList()
            }
        } catch(e:CancellationException) { throw e }
        catch(e:Exception) { failed=true }
    }
    val page=data.orEmpty().take(60)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        for(name in listOf("Chart","List","Map","Cells")) FilterChip(mode==name,{cursors=longArrayOf(Long.MAX_VALUE);mode=name},{Text(name)})

    }
    if(mode=="Map") {
        Column(Modifier.fillMaxSize().reveal(mode)) { Timeline(true) { _,_,_,_ -> } }
        return
    }
    if(mode=="List" || mode=="Cells") Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
        if(mode=="List") TextButton({showFilters=true}) {
            Text((if(startAt==0L && endAt==Long.MAX_VALUE) "All time" else "Custom range")+
                (if(slot>0) " · SIM $slot" else "")+" · Filters ▾")
        }
        TextButton({cursors=longArrayOf(Long.MAX_VALUE);retry++}) { Text("Refresh") }
    }
    if(showFilters) ListFilters(startAt,endAt,slot,available,{showFilters=false}) { a,b,sim ->
        startAt=a
        endAt=b
        slot=sim
        cursors=longArrayOf(Long.MAX_VALUE)
        showFilters=false
    }
    if(mode=="Chart") {
        Column(Modifier.fillMaxSize().reveal(mode).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            key(retry) {
                Timeline(false,filters={ present ->
                    if(present.size>1) Row(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                        for(i in 1..2) FilterChip(slots and i!=0,{slots=slots xor i},{Text("SIM $i",color=ink(i))})
                    }
                    FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        metrics.values.forEachIndexed { i,name ->
                            val flag=1 shl i
                            FilterChip(enabled and flag!=0,{enabled=enabled xor flag},{Text(name.substringBefore(" ·"))})
                        }
                    }
                    }) { rows,start,window,step ->
                    Text(clock(start)+" – "+clock(start+window.duration-1),color=muted,fontSize=12.sp)
                    val observed=remember(rows) { rows.flatMap { it.second }.map { it.optInt("slot",0) }.filter { it>0 }.toSet() }
                    val visible=observed.singleOrNull() ?: slots
                    Coverage(start,start+window.duration,visible)
                    if(enabled==0) Text("Choose a measurement in Filters.",color=muted)
                    metrics.keys.forEachIndexed { i,metric ->
                        if(enabled and (1 shl i)!=0) Plot(rows,metric,visible,start,window,step)
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
        return
    }
    LazyColumn(Modifier.fillMaxSize().reveal(mode to cursors.last()),state=list,verticalArrangement=Arrangement.spacedBy(12.dp),
        contentPadding=PaddingValues(vertical=12.dp)) {
        item {
            Panel(if(mode=="Cells") "Serving cell changes" else "Signal history") {
                if(mode=="Cells") Text("Times show when a change was first seen. Two cells can share a tower.",color=muted,fontSize=12.sp)
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
                    TextButton({cursors=cursors.copyOf(cursors.size-1)},enabled=cursors.size>1 && data!=null) {Text("‹ Newer")}
                    Text("Page ${cursors.size}")
                    TextButton({cursors=cursors+page.last().first},enabled=data.orEmpty().size>60) {Text("Older ›")}
                }
                when {
                    failed -> TextButton({retry++}) {Text("Could not read history. Retry")}
                    data==null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    page.isEmpty() && mode=="Cells" -> Text("No changes recorded. Enable Include location. Android 11+ must report the serving cell.",color=muted)
                    page.isEmpty() -> Text("No readings in this range.",color=muted)
                    else -> Text(clock(page.last().first)+"  –  "+clock(page.first().first),color=muted,fontSize=13.sp)
                }
            }
        }
        if(page.isNotEmpty()) {
            val gaps=data.orEmpty().filter { (_,items) -> items.any { it.has("slot") } }
                .zipWithNext().mapNotNull { (newer,older) ->
                    val period=newer.second.first { it.has("slot") }.optInt("intervalSeconds",5)
                    if(newer.second.any { it.optBoolean("breakBefore") } || !connected(older.first,newer.first,period)) newer.first to older.first else null
                }.toMap()
            items(page,key={it.first}) { (time,items) ->
                Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
                    Text(clock(time),color=muted,fontSize=12.sp)
                    if(mode=="Cells") items.forEach { sample ->
                        val location=sample.optJSONObject("location")
                        Text("SIM ${sample.getInt("slot")} · ${sample.getString("carrier")}",color=ink(sample.getInt("slot")))
                        Text("From  "+sample.getString("previousCell"),color=muted)
                        Text("To      "+sample.getString("cell"))
                        Text(if(location==null) "No GPS fix" else
                            "%.6f, %.6f".format(location.getDouble("latitude"),location.getDouble("longitude"))+
                            if(location.has("accuracyMeters")) "  ±%.0f m".format(location.getDouble("accuracyMeters")) else "",
                            color=muted,fontSize=13.sp)
                    } else items.forEach { Text(summary(it),color=if(it.has("slot")) ink(it.optInt("slot")) else carbonBlue) }
                    if(mode=="List") gaps[time]?.let { previous ->
                        Text("Recording gap · ${clock(previous)} – ${clock(time)}",color=muted,fontSize=12.sp)
                    }
                    HorizontalDivider(color=muted.copy(alpha=.18f))
                }
            }
        }
    }
}

@Composable private fun Plot(page:Groups,key:String,slots:Int,start:Long,window:Window,step:Int) {
    val speed=key.endsWith("Mbps") || key.endsWith("Ms")
    val tracks=if(speed) listOf(0) else (1..2).filter { slots and it!=0 }
    val rows=page.asReversed()
    val end=start+window.duration
    val series=tracks.associateWith { slot ->
        rows.mapNotNull { (t,items) ->
            val sample=items.find { it.optInt("slot",0)==slot && it.has(key) }
            sample?.let { Triple(t,it.optDouble(key).toFloat(),if(it.optBoolean("breakBefore")) -1 else it.optInt("intervalSeconds",5)) }
        }
    }
    val values=series.values.flatten().map { it.second }
    Panel(metrics.getValue(key)) {
        if(values.isEmpty()) {
            Text(if(tracks.isEmpty()) "Select a SIM." else "No values on this page.",color=muted)
        } else {
            val low=values.min()
            val high=values.max()
            val pad=maxOf(.1f,(high-low)*.1f)
            val top=high+pad
            val bottom=low-pad
            Text("Shown min %.1f   ·   max %.1f".format(low,high),color=muted,fontSize=13.sp)
            Canvas(Modifier.fillMaxWidth().height(152.dp).reveal(Triple(key,slots,step)).semantics {contentDescription=metrics.getValue(key)}) {
                repeat(5) { val y=size.height*it/4; drawLine(muted.copy(alpha=.16f),Offset(0f,y),Offset(size.width,y)) }
                series.forEach { (slot,points) ->
                    val color=if(speed) carbonBlue else ink(slot)
                    var last:Offset?=null
                    var previous=0L
                    for((t,value,interval) in points) {
                        val x=if(end==start) size.width/2 else size.width*(t-start)/(end-start)
                        val pos=Offset(x,size.height*(top-value)/(top-bottom))
                        if(!speed && step==0 && interval>0 && connected(previous,t,interval)) last?.let { drawLine(color,it,pos,2.dp.toPx()) }
                        drawCircle(color,if(speed || step>0) 4.dp.toPx() else 2.dp.toPx(),pos)
                        last=pos
                        previous=t
                    }
                }
            }
            val format=if(window.minutes>=1440) DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT) else DateFormat.getTimeInstance(DateFormat.MEDIUM)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                for(t in listOf(start,end)) Text(format.format(Date(t)),fontSize=12.sp,color=muted)
            }
            if(speed) Text("All tested networks",color=muted)
        }
    }
}

// Read raw timestamps even when the metric chart is grouped into hours.
internal data class Span(val from:Long,var until:Long,val state:Int)
internal fun Archive.coverage(start:Long,end:Long):Map<Int,List<Span>> {
    val result=mutableMapOf<Int,MutableList<Span>>()
    readableDatabase.rawQuery("""SELECT time,slot,
        CASE WHEN instr(data,'"event":"No service"')>0 THEN 1
             WHEN instr(data,'"event":"Emergency only"')>0 THEN 2
             WHEN instr(data,'"event":')>0 THEN 3 ELSE 0 END,
        CASE WHEN instr(data,'"breakBefore":true')>0 THEN -1
             WHEN instr(data,'"intervalSeconds":')>0 THEN
          CAST(substr(data,instr(data,'"intervalSeconds":')+18,2) AS INTEGER) ELSE 5 END
        FROM history WHERE time>=? AND time<? AND slot>0 ORDER BY time""",
        arrayOf(start.toString(),end.toString())).use { cursor ->
        while(cursor.moveToNext()) {
            val t=cursor.getLong(0)
            val spans=result.getOrPut(cursor.getInt(1)){mutableListOf()}
            val state=cursor.getInt(2)
            val previous=spans.lastOrNull()
            if(previous!=null && previous.state==state && cursor.getInt(3)>0 && connected(previous.until,t,cursor.getInt(3)))
                previous.until=t
            else {
                if(previous!=null && cursor.getInt(3)>0 && connected(previous.until,t,cursor.getInt(3)))
                    previous.until=t
                spans.add(Span(t,t,state))
            }
        }
    }
    return result
}

@Composable private fun Coverage(start:Long,end:Long,slots:Int) {
    val spans by produceState<Map<Int,List<Span>>?>(null,start,end) {
        value=null
        value=withContext(Dispatchers.IO) {
            try { Monitor.db.coverage(start,end) } catch(e:android.database.SQLException) { null }
        }
    }
    val data=spans ?: return
    val colors=listOf(carbonBlue,Color(0xffff847b),Color(0xffffce70),Color(0xffc5a3ff))
    val labels=listOf("Recorded","No service","Emergency only","Unavailable")
    val selected=data.filterKeys { it in 1..2 && slots and it!=0 }
    if(selected.isEmpty()) return
    Column(verticalArrangement=Arrangement.spacedBy(5.dp)) {
        for((slot,runs) in selected.toSortedMap()) {
            val events=runs.filter { it.state!=0 }
            Text("SIM $slot",fontSize=12.sp,color=muted)
            Canvas(Modifier.fillMaxWidth().height(9.dp).background(MaterialTheme.colorScheme.surface)) {
                fun x(t:Long)=size.width*(t-start)/(end-start)
                for(run in runs) drawRect(colors[run.state],Offset(x(run.from),0f),
                    androidx.compose.ui.geometry.Size(maxOf(1f,x(run.until)-x(run.from)),size.height))
                for(run in events) drawRect(colors[run.state],Offset(x(run.from),0f),
                    androidx.compose.ui.geometry.Size(maxOf(2f,x(run.until)-x(run.from)),size.height))
            }
        }
        FlowRow(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            for(i in labels.indices) if(selected.values.any { runs -> runs.any { it.state==i } })
                Text("● "+labels[i],color=colors[i],fontSize=12.sp)
            Text("Blank = no record",color=muted,fontSize=12.sp)
        }
    }
}
