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
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.ui.semantics.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.*

import kotlin.math.*

internal data class Geo(val lat:Double,val lon:Double) {
    val x=(lon+180)/360
    val y=(1-asinh(tan(Math.toRadians(lat.coerceIn(-85.05112878,85.05112878))))/PI)/2
}

// Web Mercator in normalized world coordinates. Only request visible tiles on opt-in.
internal data class Camera(val x:Double,val y:Double,val level:Double) {
    val scale get()=256.0*2.0.pow(level)
    fun centered(p:Geo)=copy(x=p.x,y=p.y)
    fun move(anchorX:Double,anchorY:Double,dx:Double,dy:Double,factor:Double):Camera {
        val next=copy(level=(level+log2(factor)).coerceIn(0.0,19.0))
        // Preserve the geographic point under the fingers during a pinch.
        return next.copy(
            x=(x+anchorX/scale-(anchorX+dx)/next.scale).coerceIn(0.0,1.0),
            y=(y+anchorY/scale-(anchorY+dy)/next.scale).coerceIn(0.0,1.0))
    }
}

internal fun fitCamera(points:List<Geo>,w:Int,h:Int):Camera {
    val left=points.minOf { it.x }
    val right=points.maxOf { it.x }
    val top=points.minOf { it.y }
    val bottom=points.maxOf { it.y }
    val scale=min(w*.74/(right-left),h*.76/(bottom-top))
    return Camera((left+right)/2,(top+bottom)/2,log2(scale/256).coerceIn(0.0,18.0))
}

internal class Viewport(val camera:Camera,val w:Int,val h:Int) {
    private val zoom=floor(camera.level).toInt()
    private val scale=camera.scale
    val tileSize=scale/(1 shl zoom)
    private val x0=camera.x*scale-w/2.0
    private val y0=camera.y*scale-h/2.0
    fun position(p:Geo)=Offset(((p.x*scale-x0)/w).toFloat(),((p.y*scale-y0)/h).toFloat())
    fun width(tile:Tile)=scale/(1 shl tile.z)
    fun left(tile:Tile)=tile.x*width(tile)-x0
    fun top(tile:Tile)=tile.y*width(tile)-y0
    fun tiles()=buildList {
        val count=1 shl zoom
        for(y in floor(y0/tileSize).toInt() until ceil((y0+h)/tileSize).toInt()) {
            if(y !in 0 until count) continue
            for(x in floor(x0/tileSize).toInt() until ceil((x0+w)/tileSize).toInt()) {
                if(x in 0 until count) add(Tile(zoom,x,y))
            }
        }
    }
}

internal data class Tile(val z:Int,val x:Int,val y:Int)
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
    val images=remember { mutableStateMapOf<Tile,ImageBitmap>() }
    LaunchedEffect(tiles,retry) {
        // Keep nearby tiles underneath the new zoom level while streets load.
        images.keys.toList().filterNot { it in tiles }.take((images.size-32).coerceAtLeast(0)).forEach { images.remove(it) }
        if(tiles.all { it in images }) { status(""); return@LaunchedEffect }
        delay(120)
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
        status(if(error.isEmpty()) "" else "Map ${tiles.count { it in images }}/${tiles.size} · $error")
    }
    Canvas(Modifier.fillMaxSize()) {
        val backdrop=images.keys.filter { it !in tiles && abs(it.z-view.camera.level)<=2 }
        for(tile in backdrop+tiles) {
            val image=images[tile] ?: continue
            val x=(view.left(tile)*size.width/view.w).roundToInt()
            val y=(view.top(tile)*size.height/view.h).roundToInt()
            drawImage(image,dstOffset=IntOffset(x,y),
                dstSize=IntSize(((view.left(tile)+view.width(tile))*size.width/view.w).roundToInt()-x,
                    ((view.top(tile)+view.width(tile))*size.height/view.h).roundToInt()-y),filterQuality=FilterQuality.Low)
        }
    }
}

internal fun signalBrief(s:Reading):String {
    val values=listOfNotNull(s.power?.let { "$it dBm" },s.qualityDb?.let { "$it dB" })
    val label=s.event ?: s.qualityDb?.let { quality(it) }
        ?: s.bars?.let { "$it/4 bars" } ?: "Unknown"
    return (listOf("SIM ${s.slot}",label)+values).joinToString(" · ")
}

@Composable internal fun LiveSignal() {
    val samples by Monitor.samples.collectAsState()
    val last=samples.lastOrNull()
    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)
        .horizontalScroll(rememberScrollState()).padding(horizontal=12.dp,vertical=7.dp),
        horizontalArrangement=Arrangement.spacedBy(16.dp)) {
        if(last==null || last.sims.isEmpty()) Text(last?.error ?: "Reading signal…",color=muted,fontSize=12.sp)
        else last.sims.forEach { sim ->
            Text(signalBrief(sim),color=ink(sim.slot),fontSize=12.sp,maxLines=1)
        }
    }
}

private fun DrawScope.routeSegment(from:Offset,to:Offset,streets:Boolean) {
    val delta=to-from
    val length=delta.getDistance()
    val blue=Color(0xff4381d7)
    drawLine(blue.copy(alpha=.72f),from,to,2.dp.toPx())
    // A chevron needs enough space to clear the two point markers.
    if(length<20.dp.toPx()) return
    val unit=delta/length
    val side=Offset(-unit.y,unit.x)*3.dp.toPx()
    val tip=(from+to)*.5f+unit*2.dp.toPx()
    val base=tip-unit*4.dp.toPx()
    val color=if(streets) Color(0xff173558) else Color(0xffc4dfff)
    drawLine(color.copy(alpha=.62f),base+side,tip,1.5.dp.toPx(),StrokeCap.Round)
    drawLine(color.copy(alpha=.62f),base-side,tip,1.5.dp.toPx(),StrokeCap.Round)
}

@Composable internal fun RouteMap(rows:Groups,bucket:Long,live:Boolean,following:Boolean,
    unlock:()->Unit,preview:org.json.JSONObject?,inspect:(Long)->Unit) {
    val points=remember(rows) { rows.map {
        val loc=it.second.first { j -> j.has("location") }.getJSONObject("location")
        Geo(loc.getDouble("latitude"),loc.getDouble("longitude"))
    } }
    var chosen by remember(live) { mutableIntStateOf(-1) }
    val index=if(!following && chosen in rows.indices) chosen else rows.lastIndex
    val (t,items)=rows[index]
    val loc=items.first { it.has("location") }.getJSONObject("location")
    val transient=items.none { it.has("slot") }
    val tracking=preview?.takeIf { following && it.getLong("fixEpochMillis")>=loc.getLong("fixEpochMillis") }
    val prefs=LocalContext.current.getSharedPreferences("prefs",0)
    var streets by remember { mutableStateOf(prefs.getBoolean("streets",false)) }
    val uri=LocalUriHandler.current
    var details by remember { mutableStateOf(false) }
    var layers by remember { mutableStateOf(false) }
    var manual by remember(live) { mutableStateOf<Camera?>(null) }
    Column(Modifier.fillMaxSize()) {
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f).clipToBounds().background(Color(0xff091322))) {
            val w=maxWidth.value.roundToInt().coerceAtLeast(1)
            val h=maxHeight.value.roundToInt().coerceAtLeast(1)
            val fit=remember(points,w,h) { fitCamera(points,w,h) }
            val latest=tracking?.let { Geo(it.getDouble("latitude"),it.getDouble("longitude")) } ?: points.last()
            val camera=if(following) (manual ?: fit).centered(latest) else manual ?: fit
            LaunchedEffect(following,latest) {
                if(following) {
                    chosen=-1
                    manual=camera
                }
            }
            val current by rememberUpdatedState(camera)
            val view=remember(camera,w,h) { Viewport(camera,w,h) }
            val positions=remember(view,points) { points.map(view::position) }
            var status by remember { mutableStateOf("") }
            var retry by remember { mutableIntStateOf(0) }
            if(streets) Streets(view,retry) { status=it }
            val currentPositions by rememberUpdatedState(positions)
            Canvas(Modifier.fillMaxSize().pointerInput(w,h,following) {
                detectTransformGestures { center,pan,zoom,_ ->
                    val sx=w.toDouble()/size.width
                    val sy=h.toDouble()/size.height
                    if(following) {
                        if(zoom!=1f) manual=(manual ?: current).move(0.0,0.0,0.0,0.0,zoom.toDouble())
                        return@detectTransformGestures
                    }
                    manual=(manual ?: current).move(center.x*sx-w*.5,center.y*sy-h*.5,
                        pan.x*sx,pan.y*sy,zoom.toDouble())
                }
            }.pointerInput(w,h,following) {
                detectTapGestures(onDoubleTap={ tap ->
                    manual=if(following) current.move(0.0,0.0,0.0,0.0,2.0) else current.move((tap.x/size.width-.5)*w,(tap.y/size.height-.5)*h,0.0,0.0,2.0)
                }) { tap ->
                    val visible=currentPositions
                    fun distance(i:Int):Float {
                        val pos=visible[i]
                        return (Offset(pos.x*size.width,pos.y*size.height)-tap).getDistance()
                    }
                    val nearest=visible.indices.minBy { distance(it) }
                    if(distance(nearest)<=24.dp.toPx()) { if(nearest!=visible.lastIndex) unlock(); chosen=nearest; details=true }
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
                    if(i>0) {
                        val sample=rows[i].second.first()
                        val linked=if(bucket>0) sample.optBoolean("linkedToPrevious")
                            else !sample.optBoolean("breakBefore") &&
                                connected(rows[i-1].first,rows[i].first,sample.optInt("intervalSeconds",5))
                        if(linked) routeSegment(at(i-1),at(i),streets)
                    }
                    drawCircle(Color(0xff173558),5.dp.toPx(),at(i))
                    drawCircle(carbonBlue,3.dp.toPx(),at(i))
                }
                if(live && index!=rows.lastIndex) drawCircle(Color.White,6.dp.toPx(),at(rows.lastIndex))
                if(following) drawCircle(carbonBlue.copy(alpha=.24f),18.dp.toPx(),center)
                drawCircle(Color(0xff102344),10.dp.toPx(),at(index))
                drawCircle(ink(1),7.dp.toPx(),at(index))
                if(tracking!=null) {
                    drawCircle(Color.White,8.dp.toPx(),center)
                    drawCircle(Color(0xff1761d4),6.dp.toPx(),center)
                }
            }
            if(streets && status.isNotEmpty()) FilledTonalButton({retry++},Modifier.align(Alignment.BottomStart).padding(bottom=30.dp)) {
                Text(status+if(status.startsWith("Map")) " · Retry" else "")
            }
            Row(Modifier.align(Alignment.TopEnd).padding(8.dp),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                if(manual!=null && !transient) FilledTonalButton({unlock();manual=null;chosen=-1}) { Text("Fit route") }
                FilledTonalButton({layers=true}) { Text(if(streets) "Layers" else "Streets off ▾") }
            }
            Column(Modifier.align(Alignment.CenterEnd).padding(8.dp)) {
                for(up in listOf(true,false)) FilledTonalIconButton(
                    onClick={manual=current.move(0.0,0.0,0.0,0.0,if(up) 2.0 else .5)},
                    modifier=Modifier.semantics { contentDescription=if(up) "Zoom in" else "Zoom out" },
                    enabled=if(up) camera.level<19 else camera.level>0
                ) { Text(if(up) "+" else "−",fontSize=23.sp) }
            }
            if(streets) Surface(onClick={uri.openUri("https://www.openstreetmap.org/copyright")},
                modifier=Modifier.align(Alignment.BottomEnd),color=Color(0xeb12223a)) {
                Text("© OpenStreetMap contributors",Modifier.padding(5.dp),fontSize=11.sp)
            }
        }
        fun select(i:Int) {
            unlock()
            chosen=if(i==rows.lastIndex) -1 else i
            manual=manual?.copy(x=points[i].x,y=points[i].y)
        }
        Surface(Modifier.fillMaxWidth(),color=Color(0xee12223a)) {
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween) {
                TextButton({select(index-1)},enabled=index>0) { Text("‹ Prev") }
                val stamp=(tracking ?: loc).getLong("fixEpochMillis")
                val title=if(live && index==rows.lastIndex)
                    "Last GPS · "+java.text.DateFormat.getTimeInstance().format(java.util.Date(stamp))
                    else clock(t)
                TextButton({details=true},Modifier.weight(1f)) {
                    Text(title+"\n"+if(transient) "GPS preview" else "${index+1} / ${points.size} · Saved point")
                }
                TextButton({select(index+1)},enabled=index<rows.lastIndex) { Text("Next ›") }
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
        }},confirmButton={ TextButton({details=false}) { Text("Done") } })
    if(layers) AlertDialog(onDismissRequest={layers=false},title={Text("Map layers")},
        text={Column {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text("Street map",Modifier.weight(1f))
            Switch(streets,{streets=it; prefs.edit().putBoolean("streets",it).apply()})
        }
        Text("Street tiles request this area from OpenStreetMap. Signal readings stay local.",fontSize=12.sp,color=muted)
        }},confirmButton={ TextButton({layers=false}) { Text("Done") } })
}
