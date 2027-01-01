package dev.ohmydevops.signalmonitor

import android.webkit.WebView
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import kotlin.math.*

internal data class Geo(val lat:Double,val lon:Double) {
    val x=(lon+180)/360
    val y=(1-asinh(tan(Math.toRadians(lat.coerceIn(-85.05112878,85.05112878))))/PI)/2
}

// Web Mercator in normalized world coordinates. Only request visible tiles on opt-in.
internal class Viewport(points:List<Geo>,val w:Int,val h:Int) {
    private val left=points.minOf { it.x }
    private val right=points.maxOf { it.x }
    private val top=points.minOf { it.y }
    private val bottom=points.maxOf { it.y }
    val zoom=(18 downTo 0).firstOrNull { z ->
        val scale=256.0*(1 shl z)
        (right-left)*scale<w*.82 && (bottom-top)*scale<h*.82
    } ?: 0
    private val scale=256.0*(1 shl zoom)
    private val x0=(left+right)/2*scale-w/2.0
    private val y0=(top+bottom)/2*scale-h/2.0
    fun position(p:Geo)=Offset(((p.x*scale-x0)/w).toFloat(),((p.y*scale-y0)/h).toFloat())
    fun tiles()=buildString {
        append("""<meta name="viewport" content="width=device-width,initial-scale=1"><style>body{background:#12223a;margin:0;overflow:hidden}img{position:absolute}</style>""")
        val count=1 shl zoom
        for(y in floor(y0/256).toInt() until ceil((y0+h)/256).toInt()) {
            if(y !in 0 until count) continue
            for(x in floor(x0/256).toInt() until ceil((x0+w)/256).toInt()) {
                val col=Math.floorMod(x,count)
                append("""<img src="https://tile.openstreetmap.org/$zoom/$col/$y.png" style="left:${(256*x-x0)*100/w}%;top:${(256*y-y0)*100/h}%;width:${25600.0/w}%;height:${25600.0/h}%">""")
            }
        }
    }
}

@Composable internal fun RouteMap(rows:Groups,bucket:Long,inspect:(Long)->Unit) {
    val points=remember(rows) { rows.map {
        val loc=it.second.first { j -> j.has("location") }.getJSONObject("location")
        Geo(loc.getDouble("latitude"),loc.getDouble("longitude"))
    } }
    var index by remember(rows) { mutableIntStateOf(rows.lastIndex) }
    val (t,items)=rows[index]
    val loc=items.first { it.has("location") }.getJSONObject("location")
    var streets by remember { mutableStateOf(false) }
    val uri=LocalUriHandler.current
    Panel("GPS · ${index+1} / ${points.size}") {
        Text(clock(t))
        BoxWithConstraints(Modifier.fillMaxWidth().height(242.dp).background(Color(0xff091322))) {
            val w=maxWidth.value.roundToInt().coerceAtLeast(1)
            val view=remember(points,w) { Viewport(points,w,242) }
            val positions=remember(view) { points.map(view::position) }
            if(streets) key(view) {
                AndroidView(factory={ c -> WebView(c).apply {
                    settings.allowFileAccess=false
                    settings.allowContentAccess=false
                    settings.userAgentString="SignalMonitor/1.4 (https://github.com/ohmydevops/adb-signal-monitor)"
                    loadDataWithBaseURL("https://ohmydevops.github.io/adb-signal-monitor/",view.tiles(),"text/html","UTF-8",null)
                } },modifier=Modifier.fillMaxSize(),onRelease={ it.destroy() })
            }
            Canvas(Modifier.fillMaxSize().pointerInput(positions) {
                detectTapGestures { tap ->
                    index=positions.indices.minBy { i ->
                        val pos=positions[i]
                        (Offset(pos.x*size.width,pos.y*size.height)-tap).getDistanceSquared()
                    }
                }
            }) {
                if(!streets) for(i in 1..5) {
                    val x=size.width*i/6
                    val y=size.height*i/6
                    drawLine(muted.copy(alpha=.18f),Offset(x,0f),Offset(x,size.height))
                    drawLine(muted.copy(alpha=.18f),Offset(0f,y),Offset(size.width,y))
                }
                fun at(i:Int)=Offset(positions[i].x*size.width,positions[i].y*size.height)
                for(i in points.indices) {
                    if(i>0 && bucket==0L && rows[i].first-rows[i-1].first in 1..8500)
                        drawLine(Color(0xff4381d7),at(i-1),at(i),2.dp.toPx())
                    drawCircle(Color(0xff173558),5.dp.toPx(),at(i))
                    drawCircle(carbonBlue,3.dp.toPx(),at(i))
                }
                drawCircle(Color(0xff102344),10.dp.toPx(),at(index))
                drawCircle(ink(1),7.dp.toPx(),at(index))
            }
        }
        if(streets) TextButton({uri.openUri("https://www.openstreetmap.org/copyright")}) { Text("© OpenStreetMap contributors") }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            TextButton({index--},enabled=index>0) { Text("‹ Previous") }
            TextButton({index++},enabled=index<rows.lastIndex) { Text("Next ›") }
        }
        Text("%.6f, %.6f".format(points[index].lat,points[index].lon)+
            if(loc.has("accuracyMeters")) " · ±%.1f m".format(loc.getDouble("accuracyMeters")) else "",color=muted,fontSize=13.sp)
        Text("GPS fix · "+clock(loc.getLong("fixEpochMillis")),color=muted,fontSize=12.sp)
        items.filter { it.has("slot") }.forEach { Text(summary(it),color=ink(it.getInt("slot"))) }
        if(bucket>0) OutlinedButton({inspect(t)}) {Text("Show 5 min of readings")}
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text("Street map",Modifier.weight(1f))
            Switch(streets,{streets=it})
        }
        Text("Street tiles request this area from OpenStreetMap. Signal readings stay local.",fontSize=12.sp,color=muted)
    }
}
