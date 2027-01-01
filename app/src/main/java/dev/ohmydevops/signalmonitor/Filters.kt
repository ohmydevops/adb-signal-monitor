package dev.ohmydevops.signalmonitor

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import java.util.Calendar

internal fun pickTime(c:Context,t:Long,done:(Long)->Unit) {
    val cal=Calendar.getInstance()
    if(t!=0L && t!=Long.MAX_VALUE) cal.timeInMillis=t
    DatePickerDialog(c,{ _,y,m,d ->
        TimePickerDialog(c,{ _,h,min ->
            cal.set(y,m,d,h,min,0)
            cal.set(Calendar.MILLISECOND,0)
            done(cal.timeInMillis)
        },cal.get(Calendar.HOUR_OF_DAY),cal.get(Calendar.MINUTE),true).show()
    },cal.get(Calendar.YEAR),cal.get(Calendar.MONTH),cal.get(Calendar.DAY_OF_MONTH)).show()
}

@Composable internal fun FilterBar(summary:String,open:()->Unit,refresh:()->Unit) {
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Text(summary,Modifier.weight(1f),color=muted,fontSize=12.sp,lineHeight=17.sp)
        TextButton(refresh) { Text("Refresh") }
        FilledTonalButton(open,contentPadding=PaddingValues(horizontal=14.dp)) { Text("Filters") }
    }
}

@Composable internal fun FilterPanel(title:String,dismiss:()->Unit,reset:()->Unit,
    apply:()->Unit,valid:Boolean=true,content:@Composable ColumnScope.()->Unit) {
    Dialog(onDismissRequest=dismiss) {
        Surface(shape=MaterialTheme.shapes.extraLarge,color=panel) {
            Column(Modifier.fillMaxWidth().padding(18.dp)) {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Text(title,Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
                    TextButton(reset) { Text("Reset") }
                }
                HorizontalDivider()
                Column(Modifier.weight(1f,fill=false).verticalScroll(rememberScrollState()).padding(vertical=12.dp),
                    verticalArrangement=Arrangement.spacedBy(8.dp),content=content)
                HorizontalDivider()
                Row(Modifier.fillMaxWidth().padding(top=12.dp),horizontalArrangement=Arrangement.End) {
                    TextButton(dismiss) { Text("Cancel") }
                    Spacer(Modifier.width(10.dp))
                    Button(apply,enabled=valid) { Text("Apply") }
                }
            }
        }
    }
}

@Composable internal fun FilterHeading(title:String) {
    Text(title,Modifier.padding(top=4.dp),color=carbonBlue,style=MaterialTheme.typography.labelLarge)
}

@Composable internal fun FilterChoice(name:String,value:String,options:List<String>,select:(Int)->Unit) {
    var menu by remember { mutableStateOf(false) }
    Box {
        OutlinedButton({menu=true},Modifier.fillMaxWidth(),contentPadding=PaddingValues(horizontal=12.dp)) {
            Text(name,Modifier.weight(1f),color=muted)
            Text("$value  ▾")
        }
        DropdownMenu(menu,{menu=false}) {
            options.forEachIndexed { i,label ->
                DropdownMenuItem(text={Text(label)},onClick={menu=false; select(i)})
            }
        }
    }
}

@Composable internal fun filterSlots(start:Long,end:Long,initial:List<Int> = emptyList()):List<Int> {
    val result by produceState(initial,start,end) {
        value=try {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Monitor.db.slots(start,end) }
        } catch(_:android.database.sqlite.SQLiteException) { emptyList() }
    }
    return result
}

@Composable internal fun RangeFilters(map:Boolean,day:Boolean,window:Window,end:Long,resolution:Int,
    slots:Int,enabled:Int,grade:Grade,events:Boolean,dismiss:()->Unit,apply:(Window,Long,Int,Int,Int,Grade,Boolean)->Unit) {
    val c=LocalContext.current
    var span by remember { mutableStateOf(window) }
    var until by remember { mutableLongStateOf(end) }
    var interval by remember { mutableIntStateOf(resolution) }
    var sim by remember { mutableIntStateOf(slots) }
    var metricsMask by remember { mutableIntStateOf(enabled) }
    val start=until-span.duration
    val present=if(map) emptyList() else filterSlots(start,until)
    var quality by remember { mutableStateOf(grade) }
    var changes by remember { mutableStateOf(events) }
    val intervals=listOf(-1,0,10,30,60,300,900,1800,3600).filter {
        it<span.minutes*60 && (it>0 || !day && (it<0 || span.minutes<=360))
    }
    val step=if(interval<0) span.step else interval
    FilterPanel(if(map) "Map filters" else "Chart filters",dismiss,{
        if(!day) { span=Window.HOUR; until=System.currentTimeMillis()+1 }
        interval=if(day) 60 else -1
        quality=Grade.ALL
        changes=false
        sim=3
        metricsMask=1
    },{apply(span,until,interval,if(present.size<2) 3 else sim,metricsMask,quality,changes)},map || (if(quality==Grade.ALL) metricsMask else metricsMask and 31)!=0) {
        FilterHeading("Time range")
        if(!day) {
            FilterChoice("Duration",span.label,Window.entries.map {it.label}) {
                span=Window.entries[it]
                interval=-1
            }
            Text(clock(start)+"\n"+clock(until-1),color=muted,fontSize=13.sp)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                TextButton({until-=span.duration}) { Text("Older") }
                TextButton({pickTime(c,start){until=it+span.duration}}) { Text("Set start") }
                TextButton({until=minOf(until+span.duration,System.currentTimeMillis()+1)},enabled=until<System.currentTimeMillis()) { Text("Newer") }
            }
        } else Text(java.text.DateFormat.getDateInstance().format(java.util.Date(end-1)),color=muted,fontSize=13.sp)
        if(map) {
            val views=listOf("Route","Cell changes")
            FilterChoice("Map",views[if(changes) 1 else 0],views) { changes=it==1 }
        }
        if(!changes) {
            FilterChoice("Interval",intervalText(interval),intervals.map(::intervalText)) { interval=intervals[it] }
            Text(if(step==0) "Every recorded sample" else "Last match per ${intervalText(step)}",color=muted,fontSize=12.sp)
        } else Text("Every cell change with a saved GPS fix.",color=muted,fontSize=12.sp)
        GradeChoice(quality) { quality=it }
        if(!map) {
            if(present.size>1) {
                FilterHeading("SIM")
                FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    for(i in listOf(3,1,2)) FilterChip(sim==i,{sim=i},{Text(if(i==3) "All" else "SIM $i")})
                }
            }
            metrics.values.forEachIndexed { i,name ->
                if(quality!=Grade.ALL && i>=5) return@forEachIndexed
                if(i==0 || i==5) FilterHeading(if(i==0) "Signal measurements" else "Speed tests")
                val flag=1 shl i
                val checked=metricsMask and flag!=0
                Row(Modifier.fillMaxWidth().heightIn(min=44.dp).clickable {metricsMask=metricsMask xor flag},
                    verticalAlignment=Alignment.CenterVertically) {
                    Text(name,Modifier.weight(1f),fontSize=14.sp)
                    Checkbox(checked,null)
                }
            }
            if(metricsMask==0 || quality!=Grade.ALL && metricsMask and 31==0) Text("Select a measurement.",color=muted)
        }
    }
}
