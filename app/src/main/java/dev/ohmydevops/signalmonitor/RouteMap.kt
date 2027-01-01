package dev.ohmydevops.signalmonitor

import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.FilterQuality
import kotlinx.coroutines.*
import java.net.*
import java.io.File
import java.io.IOException
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.*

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
    fun tiles()=buildList {
        val count=1 shl zoom
        for(y in floor(y0/256).toInt() until ceil((y0+h)/256).toInt()) {
            if(y !in 0 until count) continue
            for(x in floor(x0/256).toInt() until ceil((x0+w)/256).toInt()) {
                add(Tile(zoom,Math.floorMod(x,count),y,256*x-x0,256*y-y0))
            }
        }
    }
}

internal data class Tile(val z:Int,val x:Int,val y:Int,val left:Double,val top:Double)
private val tileIO=Dispatchers.IO.limitedParallelism(3)
private fun Tile.bitmap(dir:File):ImageBitmap {
    val file=File(dir,"$z-$x-$y.png")
    val week=7L*86400000
    if(file.exists() && System.currentTimeMillis()-file.lastModified() in 0L..week)
        BitmapFactory.decodeFile(file.path)?.let { return it.asImageBitmap() }
    val url=URL("https://tile.openstreetmap.org/$z/$x/$y.png")
    val h=url.openConnection() as HttpURLConnection
    try {
        h.connectTimeout=8000
        h.readTimeout=12000
        h.setRequestProperty("User-Agent","SignalMonitor/${BuildConfig.VERSION_NAME} (https://github.com/ohmydevops/adb-signal-monitor)")
        if(h.responseCode!=200) throw IOException("HTTP ${h.responseCode}")
        val bytes=h.inputStream.use { it.readBytes() }
        val image=BitmapFactory.decodeByteArray(bytes,0,bytes.size) ?: throw IOException("Invalid tile")
        runCatching { dir.mkdirs(); file.writeBytes(bytes) }
        return image.asImageBitmap()
    } finally { h.disconnect() }
}

@Composable private fun Streets(view:Viewport,retry:Int,status:(String)->Unit) {
    val dir=File(LocalContext.current.cacheDir,"streets")
    val tiles=remember(view) { view.tiles() }
    val images=remember(view) { mutableStateMapOf<Tile,ImageBitmap>() }
    LaunchedEffect(view,retry) {
        status("Loading streets…")
        var error=""
        coroutineScope {
            for(tile in tiles) if(tile !in images) launch {
                try { images[tile]=withContext(tileIO) { tile.bitmap(dir) } }
                catch(e:CancellationException) { throw e }
                catch(e:Exception) { error=when(e) {
                    is UnknownHostException -> "DNS unavailable"
                    is SocketTimeoutException -> "Timeout"
                    else -> e.message?.takeIf { it.startsWith("HTTP ") } ?: e.javaClass.simpleName
                } }
            }
        }
        status(if(error.isEmpty()) "" else "Map ${images.size}/${tiles.size} · $error")
    }
    Canvas(Modifier.fillMaxSize()) {
        for((tile,image) in images) {
            val x=(tile.left*size.width/view.w).roundToInt()
            val y=(tile.top*size.height/view.h).roundToInt()
            drawImage(image,dstOffset=IntOffset(x,y),
                dstSize=IntSize(((tile.left+256)*size.width/view.w).roundToInt()-x,
                    ((tile.top+256)*size.height/view.h).roundToInt()-y),filterQuality=FilterQuality.Low)
        }
    }
}

@Composable internal fun RouteMap(rows:Groups,bucket:Long,live:Boolean,inspect:(Long)->Unit) {
    val points=remember(rows) { rows.map {
        val loc=it.second.first { j -> j.has("location") }.getJSONObject("location")
        Geo(loc.getDouble("latitude"),loc.getDouble("longitude"))
    } }
    var chosen by remember(live) { mutableIntStateOf(-1) }
    val index=if(chosen in rows.indices) chosen else rows.lastIndex
    val (t,items)=rows[index]
    val loc=items.first { it.has("location") }.getJSONObject("location")
    val prefs=LocalContext.current.getSharedPreferences("prefs",0)
    var streets by remember { mutableStateOf(prefs.getBoolean("streets",false)) }
    val uri=LocalUriHandler.current
    var details by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f).clipToBounds().background(Color(0xff091322))) {
            val w=maxWidth.value.roundToInt().coerceAtLeast(1)
            val h=maxHeight.value.roundToInt().coerceAtLeast(1)
            val view=remember(points,w,h) { Viewport(points,w,h) }
            val positions=remember(view) { points.map(view::position) }
            var status by remember { mutableStateOf("") }
            var retry by remember { mutableIntStateOf(0) }
            if(streets) Streets(view,retry) { status=it }
            Canvas(Modifier.fillMaxSize().pointerInput(positions) {
                detectTapGestures { tap ->
                    details=true
                    chosen=positions.indices.minBy { i ->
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
                    if(i>0 && bucket==0L && !rows[i].second.any { it.optBoolean("breakBefore") } && connected(rows[i-1].first,rows[i].first,rows[i].second.first().optInt("intervalSeconds",5)))
                        drawLine(Color(0xff4381d7),at(i-1),at(i),2.dp.toPx())
                    drawCircle(Color(0xff173558),5.dp.toPx(),at(i))
                    drawCircle(carbonBlue,3.dp.toPx(),at(i))
                }
                if(live && index!=rows.lastIndex) drawCircle(Color.White,6.dp.toPx(),at(rows.lastIndex))
                drawCircle(Color(0xff102344),10.dp.toPx(),at(index))
                drawCircle(ink(1),7.dp.toPx(),at(index))
            }
            if(streets && status.isNotEmpty()) FilledTonalButton({retry++},Modifier.align(Alignment.BottomStart)) {
                Text(status+if(status.startsWith("Map")) " · Retry" else "")
            }
            FilledTonalButton({details=true},Modifier.align(Alignment.TopEnd)) {
                Text(if(streets) "Map layers" else "Streets off ▾")
            }
        }
        if(streets) FilledTonalButton({uri.openUri("https://www.openstreetmap.org/copyright")},Modifier.align(Alignment.Start)) { Text("© OpenStreetMap contributors",fontSize=12.sp) }
        Surface(Modifier.fillMaxWidth(),color=Color(0xee12223a)) {
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween) {
                TextButton({chosen=index-1},enabled=index>0) { Text("‹ Prev") }
                TextButton({details=true},Modifier.weight(1f)) { Text(clock(t)+"\n${index+1} / ${points.size} · Details") }
                TextButton({chosen=if(index+1==rows.lastIndex) -1 else index+1},enabled=index<rows.lastIndex) { Text("Next ›") }
            }
        }
    }
    if(details) AlertDialog(onDismissRequest={details=false},title={Text(clock(t))},
        text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Text("%.6f, %.6f".format(points[index].lat,points[index].lon)+
            if(loc.has("accuracyMeters")) " · ±%.1f m".format(loc.getDouble("accuracyMeters")) else "",color=muted,fontSize=13.sp)
        Text("GPS fix · "+clock(loc.getLong("fixEpochMillis")),color=muted,fontSize=12.sp)
        items.filter { it.has("slot") }.forEach { Text(summary(it),color=ink(it.getInt("slot"))) }
        if(bucket>0) OutlinedButton({details=false;inspect(t)}) {Text("Show 5 min of readings")}
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text("Street map",Modifier.weight(1f))
            Switch(streets,{streets=it; prefs.edit().putBoolean("streets",it).apply()})
        }
        Text("Street tiles request this area from OpenStreetMap. Signal readings stay local.",fontSize=12.sp,color=muted)
        }},confirmButton={ TextButton({details=false}) { Text("Done") } })
}
