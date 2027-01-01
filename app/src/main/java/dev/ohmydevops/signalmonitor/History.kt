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


@Composable internal fun History() {
    var cursors by rememberSaveable { mutableStateOf(longArrayOf(Long.MAX_VALUE)) }
    var mode by rememberSaveable { mutableStateOf("Chart") }
    var enabled by rememberSaveable { mutableIntStateOf(1) }
    var slots by rememberSaveable { mutableIntStateOf(3) }
    var retry by remember { mutableIntStateOf(0) }
    var failed by remember { mutableStateOf(false) }
    var data by remember { mutableStateOf<Groups?>(null) }
    val list=rememberLazyListState()
    LaunchedEffect(cursors,retry,mode) {
        if(mode!="List") return@LaunchedEffect
        val before=cursors.last()
        data=null
        failed=false
        list.scrollToItem(0)
        try {
            data=withContext(Dispatchers.IO) {
                Monitor.db.recent(before).groupBy({it.first},{it.second}).toList()
            }
        } catch(e:CancellationException) { throw e }
        catch(e:Exception) { failed=true }
    }
    val page=data.orEmpty().take(60)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        for(name in listOf("Chart","List")) FilterChip(mode==name,{mode=name},{Text(name)})
        if(mode=="List") TextButton({cursors=longArrayOf(Long.MAX_VALUE);retry++}) { Text("Latest") }
    }
    if(mode!="List") {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            key(retry) {
                Timeline(false,filters={
                    Row(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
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
                    if(enabled==0) Text("Choose a measurement above.",color=muted)
                    metrics.keys.forEachIndexed { i,metric ->
                        if(enabled and (1 shl i)!=0) Plot(rows,metric,slots,start,window,step)
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
        return
    }
    LazyColumn(Modifier.fillMaxSize(),state=list,verticalArrangement=Arrangement.spacedBy(12.dp),
        contentPadding=PaddingValues(vertical=12.dp)) {
        item {
            Panel("Signal history") {
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
                    if(mode=="List") TextButton({cursors=cursors.copyOf(cursors.size-1)},enabled=cursors.size>1 && data!=null) {Text("‹ Newer")}
                    Text("Page ${cursors.size}")
                    if(mode=="List") TextButton({cursors=cursors+page.last().first},enabled=data.orEmpty().size>60) {Text("Older ›")}
                }
                when {
                    failed -> TextButton({retry++}) {Text("Could not read history. Retry")}
                    data==null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    page.isEmpty() -> Text("No readings here yet. Check phone access or refresh with Latest.",color=muted)
                    else -> Text(clock(page.last().first)+"  –  "+clock(page.first().first),color=muted,fontSize=13.sp)
                }
            }
        }
        if(page.isNotEmpty()) {
            items(page,key={it.first}) { (time,items) ->
                Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
                    Text(clock(time),color=muted,fontSize=12.sp)
                    items.forEach { Text(summary(it),color=if(it.has("slot")) ink(it.optInt("slot")) else carbonBlue) }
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
            sample?.let { Triple(t,it.optDouble(key).toFloat(),it.optInt("intervalSeconds",5)) }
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
            Canvas(Modifier.fillMaxWidth().height(152.dp).semantics {contentDescription=metrics.getValue(key)}) {
                repeat(5) { val y=size.height*it/4; drawLine(muted.copy(alpha=.16f),Offset(0f,y),Offset(size.width,y)) }
                series.forEach { (slot,points) ->
                    val color=if(speed) carbonBlue else ink(slot)
                    var last:Offset?=null
                    var previous=0L
                    for((t,value,interval) in points) {
                        val x=if(end==start) size.width/2 else size.width*(t-start)/(end-start)
                        val pos=Offset(x,size.height*(top-value)/(top-bottom))
                        if(!speed && step==0 && connected(previous,t,interval)) last?.let { drawLine(color,it,pos,2.dp.toPx()) }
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
