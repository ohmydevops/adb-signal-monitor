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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.shape.RoundedCornerShape
import org.json.JSONObject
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
    fun towards(other:Camera,t:Double)=Camera(
        x+(other.x-x)*t,y+(other.y-y)*t,level+(other.level-level)*t
    )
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
        runCatching { StreetCache.write(dir,file,bytes) }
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

internal enum class Pin(val title:String,val color:Color) {
    GOOD("Good",Color(0xff39d993)), FAIR("Fair",Color(0xffffcf49)),
    POOR("Poor",Color(0xffff606a)), UNKNOWN("Unknown",Color(0xff9aabbe)),
    FILTERED("Filtered",Color(0xff293e60)),
    LOST("No service",Color(0xffff606a)), EMERGENCY("Emergency only",Color(0xffff606a))
}

internal fun pinFor(sample:JSONObject?):Pin {
    if(sample==null) return Pin.UNKNOWN
    if(sample.optBoolean("filteredOut")) return Pin.FILTERED
    return when(sample.optString("event")) {
        "No service" -> Pin.LOST
        "Emergency only" -> Pin.EMERGENCY
        "" -> when(quality((sample.opt("rsrqDb") as? Number)?.toInt()?.takeIf { it in -43..20 })) {
            "Good" -> Pin.GOOD
            "Fair" -> Pin.FAIR
            "Poor" -> Pin.POOR
            else -> Pin.UNKNOWN
        }
        else -> Pin.UNKNOWN
    }
}

internal data class SimHalf(val pin:Pin,val changed:Boolean)
internal fun simHalf(items:List<JSONObject>,slot:Int):SimHalf {
    val item=items.singleOrNull { it.optInt("slot")==slot }
    return SimHalf(pinFor(item),item?.has("previousCell")==true)
}

internal data class MapPin(val first:SimHalf,val second:SimHalf,val singleSlot:Int?)
internal fun fullCircleSlot(slot:Int?,active:Int?)=slot?.takeIf { it>0 && (active==null || active==1) }

internal fun mapPin(items:List<JSONObject>):MapPin {
    // Older archives only have one row per observed SIM and no subscription count.
    val item=items.filter { it.optInt("slot")>0 }.singleOrNull()
    val single=fullCircleSlot(item?.optInt("slot"),item?.optInt("activeSimCount",1))
    return MapPin(simHalf(items,single ?: 1),simHalf(items,2),single)
}

private val outline=Color(0xff102344)
private fun DrawScope.signalPoint(pos:Offset,marker:MapPin,radius:Float,
    detailed:Boolean,labels:android.graphics.Paint?) {
    if(detailed && radius<=4.dp.toPx()) drawCircle(outline,radius+.5.dp.toPx(),pos)
    else {
        drawCircle(Color.White,radius+2.4.dp.toPx(),pos)
        drawCircle(outline,radius+1.4.dp.toPx(),pos)
    }
    if(!detailed) {
        drawCircle(carbonBlue,radius,pos)
        return
    }
    val single=marker.singleSlot
    fun half(side:SimHalf,left:Boolean) {
        val angle=if(left) 90f else -90f
        val size=Size(2*radius,2*radius)
        if(single!=null) drawCircle(side.pin.color,radius,pos)
        else drawArc(side.pin.color,angle,180f,true,pos-Offset(radius,radius),size)
        if(side.changed) {
            val ring=radius+4.dp.toPx()
            drawArc(Color(0xffad77ff),angle,if(single!=null) 360f else 180f,false,pos-Offset(ring,ring),
                Size(2*ring,2*ring),style=Stroke(2.dp.toPx()))
        }
        val mid=if(single!=null) pos else pos+Offset(radius*(if(left) -.46f else .46f),0f)
        val lost=side.pin==Pin.LOST || side.pin==Pin.EMERGENCY
        if(side.pin==Pin.FILTERED) {
            val arm=Offset(radius*.21f,0f)
            drawLine(Color.White,mid-arm,mid+arm,1.4.dp.toPx(),StrokeCap.Round)
        } else if(labels!=null) {
            val text=if(single!=null) "S$single" else if(left) "S1" else "S2"
            drawContext.canvas.nativeCanvas.drawText(text,mid.x,mid.y-(labels.ascent()+labels.descent())/2,labels)
            if(lost) drawContext.canvas.nativeCanvas.drawText("×",mid.x,mid.y+11.dp.toPx(),labels)
        } else if(lost) {
            val d=radius*.22f
            for(dy in listOf(-d,d)) drawLine(outline,mid-Offset(d,dy),mid+Offset(d,dy),1.1.dp.toPx())
        }
    }
    half(marker.first,true)
    if(single!=null) return
    half(marker.second,false)
    drawLine(outline,pos-Offset(0f,radius),pos+Offset(0f,radius),1.dp.toPx())
}

@Composable internal fun FollowButton(locked:Boolean,change:(Boolean)->Unit) {
    val tint=if(locked) Color(0xff102344) else Color.White
    Button({change(!locked)},shape=RoundedCornerShape(26.dp),
        colors=ButtonDefaults.buttonColors(containerColor=if(locked) carbonBlue else Color(0xff122742),contentColor=tint),
        elevation=ButtonDefaults.buttonElevation(4.dp),contentPadding=PaddingValues(horizontal=16.dp,vertical=11.dp)) {
        Canvas(Modifier.size(18.dp)) {
            drawCircle(tint,6.dp.toPx(),style=Stroke(1.5.dp.toPx()))
            drawCircle(tint,2.4.dp.toPx())
            repeat(4) { i ->
                val axis=when(i) { 0->Offset(1f,0f);1->Offset(-1f,0f);2->Offset(0f,1f);else->Offset(0f,-1f) }
                drawLine(tint,center+axis*6.dp.toPx(),center+axis*9.dp.toPx(),1.6.dp.toPx())
            }
        }
        Spacer(Modifier.width(8.dp))
        Text(if(locked) "Locked" else "Follow GPS")
    }
}

private fun DrawScope.routeSegment(from:Offset,to:Offset,streets:Boolean) {
    if(from==to) return
    val edge=if(streets) Color.White else Color(0xff07152c)
    drawLine(edge.copy(alpha=.9f),from,to,5.dp.toPx(),StrokeCap.Round)
    drawLine(if(streets) Color(0xff1855ba) else Color(0xff69afff),from,to,3.dp.toPx(),StrokeCap.Round)
}

// Include outlines and leave a minimum clear span for the chevron.
internal fun arrowFits(distance:Float,fromRadius:Float,toRadius:Float,clearance:Float)=
    distance>=fromRadius+toRadius+clearance

private fun DrawScope.directionArrow(center:Offset,unit:Offset) {
    val side=Offset(-unit.y,unit.x)*4.dp.toPx()
    val tip=center+unit*3.dp.toPx()
    val base=center-unit*3.dp.toPx()
    fun chevron(color:Color,width:Float) {
        drawLine(color,base+side,tip,width,StrokeCap.Round)
        drawLine(color,base-side,tip,width,StrokeCap.Round)
    }
    chevron(Color.White,4.5.dp.toPx())
    chevron(Color(0xff082e73),2.5.dp.toPx())
}

@Composable internal fun RouteMap(rows:Groups,bucket:Long,live:Boolean,following:Boolean,
    onFollow:(Boolean)->Unit,preview:org.json.JSONObject?,inspect:(Long)->Unit) {
    val points=remember(rows) { rows.map {
        val loc=it.second.first { j -> j.has("location") }.getJSONObject("location")
        Geo(loc.getDouble("latitude"),loc.getDouble("longitude"))
    } }
    var chosen by remember(live) { mutableIntStateOf(-1) }
    val index=if(!following && chosen in rows.indices) chosen else rows.lastIndex
    val (t,items)=rows[index]
    val loc=items.first { it.has("location") }.getJSONObject("location")
    val transient=items.none { it.has("slot") }
    val pins=remember(rows) { rows.map { (_,items) -> mapPin(items) } }
    val density=LocalDensity.current.density
    val labelPaint=remember(density) {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color=outline.toArgb()
            textAlign=android.graphics.Paint.Align.CENTER
            textSize=9f*density
            isFakeBoldText=true
        }
    }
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
            val target=if(following) (manual ?: fit).centered(latest) else manual ?: fit
            LaunchedEffect(following,latest) {
                if(following) {
                    chosen=-1
                    manual=target
                }
            }
            var camera by remember(live) { mutableStateOf(target) }
            LaunchedEffect(target) {
                val from=camera
                if(from!=target) {
                    androidx.compose.animation.core.animate(0f,1f,
                        animationSpec=androidx.compose.animation.core.tween(310)) { t,_ ->
                        camera=from.towards(target,t.toDouble())
                    }
                    camera=target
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
                        if(zoom!=1f) {
                            camera=camera.move(0.0,0.0,0.0,0.0,zoom.toDouble())
                            manual=camera
                        }
                        return@detectTransformGestures
                    }
                    camera=camera.move(center.x*sx-w*.5,center.y*sy-h*.5,
                        pan.x*sx,pan.y*sy,zoom.toDouble())
                    manual=camera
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
                    if(distance(nearest)<=24.dp.toPx()) { if(nearest!=visible.lastIndex) onFollow(false); chosen=nearest; details=true }
                }
            }) {
                if(!streets) for(i in 1..5) {
                    val x=size.width*i/6
                    val y=size.height*i/6
                    drawLine(muted.copy(alpha=.18f),Offset(x,0f),Offset(x,size.height))
                    drawLine(muted.copy(alpha=.18f),Offset(0f,y),Offset(size.width,y))
                }
                fun at(i:Int)=Offset(positions[i].x*size.width,positions[i].y*size.height)
                val detailed=camera.level>=15.5
                val markers=BooleanArray(points.size) { true }
                val arrows=mutableListOf<Pair<Offset,Offset>>()
                val spacing=when { camera.level>=17 -> 54.dp; detailed -> 34.dp; else -> 26.dp }.toPx()
                var anchor=0
                fun linked(i:Int):Boolean {
                    if(i !in 1..points.lastIndex) return false
                    val sample=rows[i].second.first()
                    return rows[i].first>rows[i-1].first && if(bucket>0) sample.optBoolean("linkedToPrevious")
                        else !sample.optBoolean("breakBefore") &&
                            connected(rows[i-1].first,rows[i].first,sample.optInt("intervalSeconds",5))
                }
                fun labelAt(i:Int)=camera.level>=17 && (i==index || (at(i)-at(index)).getDistance()>42.dp.toPx())
                fun radiusAt(i:Int)=when {
                    !detailed && !live -> if(i==index) 8.dp else 4.dp
                    !detailed -> if(i==index) 5.dp else 3.dp
                    labelAt(i) -> if(i==index) 19.dp else 16.dp
                    i==index -> 10.dp
                    else -> 6.dp
                }.toPx()
                for(i in 1..points.lastIndex) {
                    if(!linked(i)) {
                        anchor=i
                        continue
                    }
                    routeSegment(at(i-1),at(i),streets)
                    // Keep every bend in the line, even when adjacent dots overlap.
                    val distance=(at(i)-at(anchor)).getDistance()
                    if(distance<spacing && i!=index && linked(i+1) &&
                        !pins[i].first.changed && !pins[i].second.changed) {
                        markers[i]=false
                        continue
                    }
                    val fromRadius=radiusAt(anchor)
                    val toRadius=radiusAt(i)
                    if(camera.level>=9 && arrowFits(distance,fromRadius,toRadius,17.dp.toPx())) {
                        // Follow the tangent of the actual segment at half the path length.
                        var half=(fromRadius-toRadius)*.5f
                        for(j in anchor+1..i) half+=(at(j)-at(j-1)).getDistance()*.5f
                        for(j in anchor+1..i) {
                            val delta=at(j)-at(j-1)
                            val length=delta.getDistance()
                            if(length>0f && half<=length) {
                                val unit=delta/length
                                val mid=at(j-1)+unit*half
                                if((mid-at(anchor)).getDistance()>fromRadius+7.dp.toPx() &&
                                    (mid-at(i)).getDistance()>toRadius+7.dp.toPx()) arrows.add(mid to unit)
                                break
                            }
                            half-=length
                        }
                    }
                    anchor=i
                }
                fun point(i:Int) {
                    val pos=at(i)
                    if(pos.x !in -100f..(size.width+100f) || pos.y !in -100f..(size.height+100f)) return
                    val showLabel=labelAt(i)
                    val radius=radiusAt(i)
                    signalPoint(pos,pins[i],radius,detailed || !live,if(showLabel) labelPaint else null)
                }
                if(!transient) {
                    for(i in points.indices) if(i!=index && markers[i]) point(i)
                    for((mid,direction) in arrows) directionArrow(mid,direction)
                    point(index)
                }
                if(tracking!=null) {
                    val position=view.position(latest)
                    val center=Offset(position.x*size.width,position.y*size.height)
                    drawCircle(carbonBlue.copy(alpha=.24f),18.dp.toPx(),center)
                    val ring=if(!transient && camera.level>=17) 26.dp else 14.dp
                    drawCircle(Color(0xff1761d4),ring.toPx(),center,style=Stroke(2.dp.toPx()))
                    if(transient || (at(index)-center).getDistance()>10.dp.toPx()) {
                        drawCircle(Color.White,7.dp.toPx(),center)
                        drawCircle(Color(0xff1761d4),5.dp.toPx(),center)
                    }
                }
            }
            if(streets && status.isNotEmpty()) FilledTonalButton({retry++},Modifier.align(Alignment.BottomStart).padding(bottom=if(live) 84.dp else 30.dp)) {
                Text(status+if(status.startsWith("Map")) " · Retry" else "")
            }
            Row(Modifier.align(Alignment.TopEnd).padding(8.dp),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                if(manual!=null && !transient) FilledTonalButton({onFollow(false);manual=null;chosen=-1}) { Text("Fit route") }
                FilledTonalButton({layers=true}) { Text(if(streets) "Layers" else "Streets off ▾") }
            }
            if(live) Box(Modifier.align(Alignment.BottomCenter).padding(bottom=if(streets) 44.dp else 10.dp)) {
                FollowButton(following,onFollow)
            }
            Column(Modifier.align(Alignment.BottomEnd).padding(end=8.dp,bottom=if(streets) 46.dp else 12.dp)) {
                for(up in listOf(true,false)) FilledTonalIconButton(
                    onClick={manual=target.move(0.0,0.0,0.0,0.0,if(up) 2.0 else .5)},
                    modifier=Modifier.semantics { contentDescription=if(up) "Zoom in" else "Zoom out" },
                    enabled=if(up) camera.level<19 else camera.level>0
                ) { Text(if(up) "+" else "−",fontSize=23.sp) }
            }
            if(streets) Surface(onClick={uri.openUri("https://www.openstreetmap.org/copyright")},
                modifier=Modifier.align(Alignment.BottomEnd),color=Color(0xeb12223a)) {
                Text("© OpenStreetMap contributors",Modifier.padding(5.dp),fontSize=11.sp)
            }
        }
        if(!transient) Column(Modifier.fillMaxWidth().background(Color(0xff12223a))
            .clickable {layers=true}.padding(horizontal=14.dp,vertical=7.dp),
            verticalArrangement=Arrangement.spacedBy(5.dp)) {
            val single=pins[index].singleSlot
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                for(slot in single?.let { listOf(it) } ?: listOf(1,2)) {
                    val carrier=items.singleOrNull { it.optInt("slot")==slot }
                        ?.optString("carrier")?.trim()?.takeUnless { it.isEmpty() || it=="null" } ?: "Unknown"
                    Row(Modifier.weight(1f),verticalAlignment=Alignment.CenterVertically,
                        horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                        Text("S$slot",Modifier.background(outline,RoundedCornerShape(6.dp))
                            .padding(horizontal=6.dp,vertical=2.dp),color=ink(slot),fontSize=12.sp)
                        val excluded=items.any { it.optInt("slot")==slot && it.optBoolean("filteredOut") }
                        Text(carrier+if(excluded) " · −" else "",color=if(excluded) muted else Color.White,fontSize=13.sp)
                    }
                }
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement=Arrangement.spacedBy(16.dp)) {
                for(pin in listOf(Pin.GOOD,Pin.FAIR,Pin.POOR,Pin.UNKNOWN)) {
                    Text("● "+pin.title,color=pin.color,fontSize=12.sp)
                }
            }
        }
        fun select(i:Int) {
            onFollow(false)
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
        items.filter { it.has("slot") && !it.optBoolean("filteredOut") }.forEach { sample ->
            val pin=pinFor(sample)
            Text(summary(sample),color=pin.color)
            if(sample.has("rsrqDb")) Text("RSRQ · ${sample.optInt("rsrqDb")} dB · ${pin.title}",color=pin.color)
            if(sample.has("previousCell")) Text("Cell change · "+sample.getString("previousCell")+" → "+sample.getString("cell"))
        }
        if(bucket>0) OutlinedButton({details=false;inspect(t)}) {Text("Show 5 min of readings")}
        }},confirmButton={ TextButton({details=false}) { Text("Done") } })
    if(layers) AlertDialog(onDismissRequest={layers=false},title={Text("Map layers")},
        text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Text(if(live) "Zoom in for signal quality · RSRQ" else "Signal quality · RSRQ")
        Text(pins[index].singleSlot?.let { "Full circle · SIM $it" } ?: "Left half · S1     Right half · S2",color=muted)
        Text("● Good    ≥ −10 dB",color=Pin.GOOD.color)
        Text("● Fair       −15 to below −10 dB",color=Pin.FAIR.color)
        Text("● Poor     < −15 dB",color=Pin.POOR.color)
        Text("A dash marks a filtered SIM. Gray means no quality reading. A red × marks no service or emergency only. A violet arc marks a cell change on that side.",color=muted)
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text("Street map",Modifier.weight(1f))
            Switch(streets,{streets=it; prefs.edit().putBoolean("streets",it).apply()})
        }
        Text("Street tiles request this area from OpenStreetMap. Signal readings stay local.",fontSize=12.sp,color=muted)
        }},confirmButton={ TextButton({layers=false}) { Text("Done") } })
}
