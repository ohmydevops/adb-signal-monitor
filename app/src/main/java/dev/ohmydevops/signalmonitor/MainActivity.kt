package dev.ohmydevops.signalmonitor

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import android.Manifest.permission.*
import android.app.*
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.clipToBounds
import android.content.*
import android.net.ConnectivityManager
import android.os.*
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.semantics.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import org.json.JSONObject
import java.text.DateFormat

internal val carbonBlue=Color(0xff88baff)
internal val muted=Color(0xffafc0d4)
internal val panel=Color(0xff12223a)
internal fun ink(slot:Int)=if(slot==1) Color(0xffffcc42) else Color(0xff70bcff)
internal fun clock(t:Long)=DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.MEDIUM).format(java.util.Date(t))

class MainActivity:ComponentActivity() {
    override fun onStart() { super.onStart(); Monitor.update(this,screen=true) }
    override fun onResume() { super.onResume(); resumeRecording(true) }
    override fun onStop() { Monitor.update(this,screen=false); super.onStop() }
    override fun onCreate(state:Bundle?) {
        super.onCreate(state)
        setContent {
            MaterialTheme(colorScheme=darkColorScheme(primary=carbonBlue,onPrimary=Color(0xff08234a),secondaryContainer=Color(0xff244577),onSecondaryContainer=Color.White,surfaceContainer=panel,background=Color(0xff091322),surface=panel)) {
                Surface(Modifier.fillMaxSize(),color=MaterialTheme.colorScheme.background) { Dashboard() }
            }
        }
    }
}

@Composable internal fun Modifier.reveal(state:Any):Modifier {
    val entry=remember(state) { Animatable(0f) }
    LaunchedEffect(entry) { entry.animateTo(1f,tween(220)) }
    return graphicsLayer {
        alpha=entry.value
        translationY=10.dp.toPx()*(1f-entry.value)
    }
}

@Composable internal fun Panel(title:String,body:@Composable ColumnScope.()->Unit) {
    Column(Modifier.fillMaxWidth().background(panel,RoundedCornerShape(18.dp)).animateContentSize(tween(210)).padding(16.dp),
        verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Text(title,fontWeight=FontWeight.Bold,fontSize=17.sp)
        body()
    }
}

@Composable internal fun Line(label:String,value:Any?) {
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
        Text(label,Modifier.weight(1f),color=muted)
        Text(value?.toString()?:"—")
    }
}

@Composable private fun Dashboard() {
    val c=LocalContext.current
    val points by Monitor.samples.collectAsState()
    val recording by Monitor.recording.collectAsState()
    val last=points.lastOrNull()
    val tabs=listOf("Overview","Details","History","Speed test","Settings","Learn","Live map")
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var historyExpanded by rememberSaveable { mutableStateOf(false) }
    var historyMode by rememberSaveable { mutableStateOf("Chart") }
    val historyState=androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    LaunchedEffect(tab) { Monitor.update(c,overview=tab==0 || tab==6) }
    val permission=rememberLauncherForActivityResult(RequestPermission()) {}
    val drawer=rememberDrawerState(DrawerValue.Closed)
    androidx.activity.compose.BackHandler(enabled=tab!=0 && !drawer.isOpen) { tab=0 }
    val scope=rememberCoroutineScope()
    val updates=remember { Updates(c.applicationContext) }
    val owner=LocalLifecycleOwner.current
    LaunchedEffect(owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while(isActive) {
                updates.check(auto=true)
                delay(3600000)
            }
        }
    }
    ModalNavigationDrawer(drawerState=drawer,gesturesEnabled=drawer.isOpen,drawerContent={
        ModalDrawerSheet(drawerContainerColor=panel) {
            Column(Modifier.padding(horizontal=24.dp,vertical=16.dp)) {
                Text("Signal Monitor",fontWeight=FontWeight.Bold,fontSize=22.sp)
                Text("Version ${BuildConfig.VERSION_NAME}",color=muted,fontSize=13.sp)
            }
            Column(Modifier.verticalScroll(rememberScrollState())) {
            for(i in listOf(0,2,6,3,1,4,5)) {
                if(i==1) HorizontalDivider(Modifier.padding(horizontal=24.dp,vertical=10.dp))
                if(i==2) {
                    NavigationDrawerItem(icon={MenuIcon(i,if(tab==i) carbonBlue else muted)},
                        label={Text("History")},badge={Text(if(historyExpanded) "▴" else "▾")},
                        selected=tab==i && !historyExpanded,modifier=Modifier.padding(horizontal=12.dp),
                        onClick={historyExpanded=!historyExpanded})
                    androidx.compose.animation.AnimatedVisibility(historyExpanded) {
                        Column {
                            for(mode in listOf("Chart","List","Map","Cells")) {
                                NavigationDrawerItem(label={Text(mode)},selected=tab==2 && historyMode==mode,
                                    modifier=Modifier.padding(start=42.dp,end=12.dp),
                                    onClick={historyMode=mode;tab=2;scope.launch { drawer.close() }})
                            }
                        }
                    }
                    continue
                }
                val t=if(i==1) "Signal details" else tabs[i]
                NavigationDrawerItem(icon={MenuIcon(i,if(tab==i) carbonBlue else muted)},label={Text(if(i==4 && updates.available) "Settings · Update" else t)},selected=tab==i,
                    modifier=Modifier.padding(horizontal=12.dp,vertical=2.dp),
                    onClick={tab=i; scope.launch { drawer.close() }})
            }
            }
        }
    }) {
    Column(Modifier.safeDrawingPadding().padding(horizontal=if(tab==6) 0.dp else 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(vertical=8.dp),verticalAlignment=Alignment.CenterVertically) {
            IconButton({scope.launch { drawer.open() }},Modifier.semantics { contentDescription="Open menu" }) {
                Canvas(Modifier.size(22.dp)) {
                    for(y in listOf(.2f,.5f,.8f)) drawLine(carbonBlue,Offset(0f,size.height*y),Offset(size.width,size.height*y),2.dp.toPx())
                }
            }
            Text(if(tab==0) "Signal Monitor" else if(tab==2) "History · $historyMode" else tabs[tab],Modifier.weight(1f).reveal(tab),fontSize=21.sp,fontWeight=FontWeight.Bold)
            if(updates.available && tab!=4) TextButton({tab=4}) { Text("Update") }
            else if(tab<=1) Text(when { last==null -> "Loading"; last.error!=null -> "No data"; recording -> "● Recording"; else -> "● Live" },color=carbonBlue)
        }
        Column(Modifier.fillMaxSize().reveal(tab)) {
            if(tab==6) {
                var active by remember { mutableStateOf(false) }
                androidx.lifecycle.compose.LifecycleStartEffect(Unit) {
                    active=true
                    onStopOrDispose { active=false }
                }
                if(active) Timeline(true,live=true,openSettings={tab=4}) { _,_,_,_,_ -> }
            } else if(tab==5) Guide() else if(tab==2) {
                historyState.SaveableStateProvider("history") { History(historyMode) }
            } else
            key(tab) {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical=12.dp),
                    verticalArrangement=Arrangement.spacedBy(14.dp)) {
                    if(tab<2 && last?.error!=null) Panel(last.error) {
                        if(c.checkSelfPermission(READ_PHONE_STATE)!=android.content.pm.PackageManager.PERMISSION_GRANTED) {
                            Text("Allow Phone access to read the carrier and signal for each SIM. You can also enable it in Android app settings.",color=muted)
                            Button({permission.launch(READ_PHONE_STATE)}) { Text("Allow phone access") }
                        } else Text("Check your SIM and mobile service. Retrying automatically.",color=muted)
                    }
                    when(tab) {
                        0 -> {
                            if(last==null) LinearProgressIndicator(Modifier.fillMaxWidth())
                            else if(last.sims.isNotEmpty()) Overview(points)
                            Device(last?.time)
                        }
                        1 -> {
                            last?.sims?.forEach { s ->
                                Panel("SIM ${s.slot} · ${s.name}") {
                                    Line("Data network",s.label)
                                    Line("Android level",s.bars?.let { "$it / 4" })
                                    Line("RSRP · dBm",s.power)
                                    Line("RSRQ · dB",s.qualityDb)
                                    Line("LTE RSSNR / NR SINR · dB",s.noise)
                                    Line("LTE RSSI · dBm",s.rssi)
                                }
                            }
                            Text("A dash means Android did not report a usable value. Other available networks cannot be confirmed.",color=muted)
                        }

                        3 -> Speed()
                        4 -> { Options(recording,last?.sims?.isNotEmpty()==true); UpdatePanel(updates) }
                    }
                }
            }
        }
    }
    }
}

@Composable private fun Guide() {
    val assets=LocalContext.current.assets
    val html=remember { assets.open("learn.html").bufferedReader().use { it.readText() } }
    AndroidView(modifier=Modifier.fillMaxSize(),factory={ c ->
        android.webkit.WebView(c).apply {
            isHorizontalScrollBarEnabled=false
            setBackgroundColor(android.graphics.Color.rgb(9,14,22))
            settings.allowFileAccess=false
            settings.allowContentAccess=false
            settings.blockNetworkLoads=true
            webViewClient=object:android.webkit.WebViewClient() {
                override fun shouldOverrideUrlLoading(view:android.webkit.WebView,request:android.webkit.WebResourceRequest):Boolean {
                    if(request.url.scheme=="https") runCatching { c.startActivity(Intent(Intent.ACTION_VIEW,request.url)) }
                    return true
                }
            }
            loadDataWithBaseURL(null,html,"text/html","UTF-8",null)
        }
    })
}

@Composable private fun Overview(points:List<Snapshot>) {
    val last=points.last()
    Panel("Signal strength  ·  RSRP") {
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            last.sims.forEach { s ->
                Column(Modifier.weight(1f)) {
                    Text(s.name,color=ink(s.slot),fontWeight=FontWeight.Bold,fontSize=18.sp)
                    Text("SIM ${s.slot} · ${s.label}",color=muted,fontSize=13.sp)
                    s.bars?.let { n ->
                        Canvas(Modifier.padding(vertical=8.dp).size(30.dp,16.dp)) {
                            repeat(4) { i ->
                                val x=(i+.5f)*size.width/4
                                drawLine(ink(s.slot).copy(alpha=if(i<n) 1f else .2f),Offset(x,size.height),
                                    Offset(x,size.height*(3-i)/4),4.dp.toPx())
                            }
                        }
                    }
                    Text(s.power?.toString()?:"—",fontSize=38.sp,fontWeight=FontWeight.Bold)
                    Text("dBm · "+quality(s.qualityDb),color=muted)
                }
            }
        }
        val values=points.flatMap { it.sims }.mapNotNull { it.power }
        val floor by animateFloatAsState(Math.floorDiv((values.minOrNull()?:-100)-4,10)*10f,tween(260),label="Signal floor")
        val ceil by animateFloatAsState(Math.floorDiv((values.maxOrNull()?:-75)+13,10)*10f,tween(260),label="Signal ceil")
        if(values.isNotEmpty()) {
            Text("${Math.round(ceil)} dBm",color=muted,fontSize=12.sp)
            val scroll=remember { Animatable(0f) }
            LaunchedEffect(last.time) {
                scroll.snapTo(0f)
                scroll.animateTo(1000f,tween(1000,easing=LinearEasing))
            }
            Canvas(Modifier.fillMaxWidth().height(158.dp).clipToBounds()) {
                val inset=6.dp.toPx()
                repeat(5) { val y=size.height*it/4; drawLine(muted.copy(alpha=.16f),Offset(0f,y),Offset(size.width,y)) }
                last.sims.forEach { s ->
                    var prev:Offset?=null
                    var time=0L
                    for(p in points) {
                        val v=p.sims.find { it.slot==s.slot && it.name==s.name && it.radio==s.radio }?.power
                        if(v==null) { prev=null; continue }
                        val xy=Offset((size.width-inset)*(1-(last.time-p.time+scroll.value)/60000f),size.height*(ceil-v)/(ceil-floor))
                        val opacity=if(p==last) (scroll.value/180f).coerceIn(0f,1f) else 1f
                        if(p.time-time in 1L..3499L) prev?.let {
                            drawLine(ink(s.slot),it,it+(xy-it)*opacity,2.dp.toPx())
                        }
                        if(p==last) drawCircle(ink(s.slot).copy(alpha=.22f*opacity),6.dp.toPx(),xy)
                        drawCircle(ink(s.slot).copy(alpha=opacity),if(p==last) 3.5.dp.toPx() else 1.dp.toPx(),xy)
                        prev=xy
                        time=p.time
                    }
                }
            }
            Line("${Math.round(floor)} dBm","Last 60 seconds")
        } else Text("Waiting for LTE or NR readings",color=muted)
        Text("1s refresh · Updated "+clock(last.time),color=muted,fontSize=12.sp)
    }
}

@Composable private fun Device(t:Long?) {
    val c=LocalContext.current
    val battery=remember(t) { c.registerReceiver(null,IntentFilter(Intent.ACTION_BATTERY_CHANGED)) }
    val ram=ActivityManager.MemoryInfo().also { c.getSystemService(ActivityManager::class.java)?.getMemoryInfo(it) }
    val disk=StatFs(c.filesDir.path)
    Panel(Build.MODEL) {
        Text("Android "+Build.VERSION.RELEASE+"  ·  "+Runtime.getRuntime().availableProcessors()+" CPU cores available",color=muted,fontSize=13.sp)
        Meter("RAM",ram.totalMem,ram.availMem,carbonBlue)
        Meter("Storage",disk.totalBytes,disk.availableBytes,Color(0xff9baeff))
        HorizontalDivider(color=muted.copy(alpha=.16f))
        Line("CPU",if(Build.VERSION.SDK_INT>=31 && Build.SOC_MODEL!=Build.UNKNOWN) Build.SOC_MODEL else Build.SUPPORTED_ABIS.firstOrNull())
        Line("Battery",battery?.let { b ->
            val scale=b.getIntExtra("scale",0)
            val level=b.getIntExtra("level",-1)
            if(scale>0 && level in 0..scale) {
                val state=when(b.getIntExtra("status",-1)) {
                    BatteryManager.BATTERY_STATUS_CHARGING -> " · Charging"
                    BatteryManager.BATTERY_STATUS_FULL -> " · Full"
                    BatteryManager.BATTERY_STATUS_DISCHARGING -> " · Discharging"
                    else -> ""
                }
                "${100*level/scale}%$state"
            } else null
        })
        Line("Battery temperature",battery?.takeIf { it.hasExtra("temperature") }?.let { "${it.getIntExtra("temperature",0)/10f} °C" })
        Line("Internet route",route(c,c.getSystemService(ConnectivityManager::class.java)?.activeNetwork))
    }
}

@Composable private fun Meter(label:String,total:Long,available:Long,tint:Color) {
    if(total<=0 || available !in 0..total) { Line(label,null); return }
    val used=total-available
    val fraction=used.toFloat()/total
    val fill by animateFloatAsState(fraction,tween(280),label=label)
    Column(verticalArrangement=Arrangement.spacedBy(7.dp)) {
        Line(label,"%.1f / %.1f GiB".format(used/1073741824.0,total/1073741824.0))
        Box(Modifier.fillMaxWidth().height(7.dp).background(muted.copy(alpha=.17f),CircleShape)) {
            Box(Modifier.fillMaxWidth(fill).fillMaxHeight().background(tint,CircleShape))
        }
        Text("%.0f%% used   ·   %.1f GiB available".format(100*fraction,available/1073741824.0),fontSize=12.sp,color=muted)
    }
}

internal fun summary(j:JSONObject)=if(j.has("network"))
    j.optString("network")+" · "+if(j.has("error")) j.optString("error") else
        "↓ %.2f  ↑ %.2f Mbps".format(j.optDouble("downMbps"),j.optDouble("upMbps"))
else if(j.has("event")) "SIM ${j.getInt("slot")} · ${j.getString("carrier")} · ${j.getString("event")}"
else "SIM ${j.getInt("slot")} · ${j.getString("carrier")} · ${j.getString("radio")}   "+(j.opt("rsrpDbm")?.let { "$it dBm" }?:"—")

@Composable internal fun NumberRow(id:Int,reader:(suspend ()->String?)?=null) {
    val c=LocalContext.current
    var show by remember(id) { mutableStateOf(false) }
    var denied by remember(id) { mutableStateOf(false) }
    val ask=rememberLauncherForActivityResult(RequestPermission()) { show=it; denied=!it }
    var value by remember(id,show) { mutableStateOf<String?>(null) }
    LaunchedEffect(id,show) {
        if(show) value=withContext(Dispatchers.IO) { if(reader!=null) reader() else readNumber(c,id) } ?: "Unavailable"
    }
    val owner=LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer=androidx.lifecycle.LifecycleEventObserver { _,event ->
            if(event==Lifecycle.Event.ON_STOP) show=false
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Text(when {
            show -> value ?: "…"
            denied -> "Access denied"
            else -> "SIM number  ••••"
        },Modifier.weight(1f).horizontalScroll(rememberScrollState()),maxLines=1,color=if(show) carbonBlue else muted)
        TextButton({
            if(show) show=false
            else if(reader!=null || c.checkSelfPermission(READ_PHONE_NUMBERS)==android.content.pm.PackageManager.PERMISSION_GRANTED) show=true
            else ask.launch(READ_PHONE_NUMBERS)
        },Modifier.width(88.dp)) { Text(if(show) "Hide" else "Show") }
    }
}

@Composable private fun Speed() {
    val c=LocalContext.current
    var info by remember { mutableStateOf(Connection()) }
    var denied by remember { mutableStateOf(false) }
    val owner=LocalLifecycleOwner.current
    val ask=rememberLauncherForActivityResult(RequestPermission()) { denied=!it }
    LaunchedEffect(owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while(isActive) {
                info=withContext(Dispatchers.IO) { connection(c) }
                delay(1000)
            }
        }
    }
    if(speedResults(info)) return
    var expanded by rememberSaveable { mutableStateOf(false) }
    OutlinedButton({expanded=!expanded},Modifier.fillMaxWidth()) {
        Text(if(expanded) "Hide connection details  ▴" else "Connection details  ▾")
    }
    androidx.compose.animation.AnimatedVisibility(visible=expanded) {
        Panel("Current connection") {
            Line("Internet access",info.access)
            Line("Metered",info.metered)
            Line(if(Build.VERSION.SDK_INT>=30) "Active data SIM" else "Preferred data SIM",info.sim)
            if(c.checkSelfPermission(READ_PHONE_STATE)!=android.content.pm.PackageManager.PERMISSION_GRANTED) {
                TextButton({ask.launch(READ_PHONE_STATE)}) { Text("Allow SIM access") }
            } else if(info.sim!="Unavailable") {
                if(info.path!="Mobile data") Text("The data SIM may differ from the current internet route.",color=muted)
                info.subId?.let { key(it) { NumberRow(it) } }
            }
            if(denied) Text("Permission denied. You can still run a speed test.",color=muted)
            info.radio?.let {
                Line("Mobile network",it.label)
                it.power?.let { v -> Line("RSRP","$v dBm") }
                it.qualityDb?.let { v -> Line("RSRQ","$v dB") }
                it.noise?.let { v -> Line(if(it.radio=="5G NR") "SINR" else "RSSNR","$v dB") }
            }
        }
    }
}

@Composable private fun Options(recording:Boolean,ready:Boolean) {
    val c=LocalContext.current
    val prefs=c.getSharedPreferences("prefs",0)
    val scope=rememberCoroutineScope()
    val service=Intent(c,Recorder::class.java)
    var message by remember { mutableStateOf("") }
    fun start() {
        runCatching { c.startForegroundService(service) }.onFailure { message="Unable to start recording" }
    }
    val notify=rememberLauncherForActivityResult(RequestPermission()) { if(it) start() else message="Enable notifications to use the Stop action." }
    val gps by Gps.enabled.collectAsState()
    val gpsStatus by Gps.status.collectAsState()
    fun enableLocation() {
        Gps.start(c)
        if(recording && Gps.enabled.value) start()
    }
    var backgroundAllowed by remember { mutableStateOf(Gps.backgroundAllowed(c)) }
    val owner=LocalLifecycleOwner.current
    LaunchedEffect(owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            backgroundAllowed=Gps.backgroundAllowed(c)
        }
    }
    val location=rememberLauncherForActivityResult(RequestMultiplePermissions()) {
        if(Gps.allowed(c)) enableLocation() else message="Precise location denied. Signal recording still works."
    }
    val seconds by Monitor.seconds.collectAsState()
    Panel("Recording") {
        Text("Save readings every",color=muted)
        FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            for(n in listOf(5,10,30,60)) FilterChip(seconds==n,{
                prefs.edit().putInt("seconds",n).apply()
                Monitor.seconds.value=n
                if(recording) start()
            },{Text(if(n==60) "1 min" else "$n s")})
        }
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text("Record in background",Modifier.weight(1f))
            Switch(recording,{ on ->
                if(!on) { c.clearRecording(); c.stopService(service) }
                else if(Build.VERSION.SDK_INT>=33 && c.checkSelfPermission(POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED) notify.launch(POST_NOTIFICATIONS)
                else start()
            },enabled=ready||recording)
        }
        Text("Stop from the recording notification.",color=muted)
        if(!ready) Text("Allow phone access and check your SIM in Overview.",color=carbonBlue)
    }
    Panel("GPS · $gpsStatus") {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text("Include location",Modifier.weight(1f))
            Switch(gps,{ on ->
                if(!on) { Gps.stop(); if(recording) start() }
                else if(Gps.allowed(c)) enableLocation()
                else location.launch(arrayOf(ACCESS_COARSE_LOCATION,ACCESS_FINE_LOCATION))
            })
        }
        Text("Includes GPS and serving cell IDs in history and exports. Uses extra battery.",color=muted)
        if(gps && !backgroundAllowed) {
            Text("After an update, open the app to resume GPS. For automatic recovery, choose Permissions → Location → Allow all the time. This allows location access in the background.",color=muted)
            TextButton({
                c.startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    android.net.Uri.parse("package:"+c.packageName)))
            }) { Text("Location settings") }
        }
    }
    var days by rememberSaveable { mutableStateOf(prefs.getInt("days",30).toString()) }
    var clear by remember { mutableStateOf(false) }
    val initial=prefs.getLong("limitBytes",defaultLimit)
    var unit by rememberSaveable { mutableStateOf(prefs.getString("limitUnit","MB") ?: "MB") }
    var amount by rememberSaveable { mutableStateOf(initial.toBigDecimal().movePointLeft(if(unit=="GB") 9 else 6).stripTrailingZeros().toPlainString()) }
    val limit=parseLimit(amount,unit)
    var confirmLimit by remember { mutableStateOf(false) }
    var size by remember { mutableStateOf("…") }
    fun refresh() {
        val cache=java.io.File(c.cacheDir,"streets").listFiles()?.sumOf { it.length() } ?: 0L
        size="%.2f MB".format((c.getDatabasePath("monitor.db").length()+cache)/1e6)
    }
    LaunchedEffect(Unit) { refresh() }
    fun runTask(action:()->Unit) {
        message="Working…"
        scope.launch {
            message=runCatching { withContext(Dispatchers.IO) { action() }; "Done" }.getOrDefault("Operation failed")
            refresh()
        }
    }
    val export=rememberLauncherForActivityResult(CreateDocument("application/json")) { uri ->
        if(uri!=null) runTask {
            requireNotNull(c.contentResolver.openOutputStream(uri)).bufferedWriter().use { Monitor.db.export(it) }
        }
    }
    var storage by rememberSaveable { mutableStateOf(false) }
    OutlinedButton({storage=!storage},Modifier.fillMaxWidth()) {
        Text("Storage & export · $size "+if(storage) "▴" else "▾")
    }
    androidx.compose.animation.AnimatedVisibility(visible=storage) {
        Panel("Local storage") {
            Line("History and map cache",size)
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(amount,{amount=it},Modifier.weight(1f),label={Text("Limit")},singleLine=true,
                    isError=limit==null,keyboardOptions=androidx.compose.foundation.text.KeyboardOptions(
                        keyboardType=androidx.compose.ui.text.input.KeyboardType.Decimal))
                for(u in listOf("MB","GB")) FilterChip(u==unit,{unit=u},{Text(u)})
            }
            if(limit==null) Text("Enter at least 1 MB.",color=muted)
            OutlinedTextField(days,{days=it},label={Text("Keep history for 1–365 days")},singleLine=true)
            Text("The oldest readings expire when either limit is reached. Export first to keep a copy.",color=muted)
            Button({confirmLimit=true},enabled=limit!=null && (days.toIntOrNull()?:0) in 1..365) { Text("Save limits") }
            if(confirmLimit && limit!=null) AlertDialog(onDismissRequest={confirmLimit=false},
                title={Text("Apply storage limits?")},
                text={Text("Keep up to $days days within $amount $unit. Older records may be permanently deleted now.")},
                confirmButton={TextButton({
                    confirmLimit=false
                    val n=days.toInt()
                    val selectedUnit=unit
                    runTask {
                        Monitor.db.retention(n,limit)
                        prefs.edit().putString("limitUnit",selectedUnit).apply()
                    }
                }) { Text("Apply") }},
                dismissButton={TextButton({confirmLimit=false}) { Text("Cancel") }})
            OutlinedButton({export.launch("signal-history.json")}) { Text("Export JSON") }
            TextButton({clear=true}) { Text("Clear history",color=Color(0xffff9999)) }
        }
    }
    if(message.isNotEmpty()) Text(message,color=carbonBlue)
    if(clear) AlertDialog(onDismissRequest={clear=false},title={Text("Delete all readings and tests?")},
        text={Text("This cannot be undone. New readings will continue.")},
        confirmButton={TextButton({clear=false; runTask { Monitor.db.clear(); java.io.File(c.cacheDir,"streets").deleteRecursively(); Monitor.samples.value=emptyList() }}) {Text("Delete")}},
        dismissButton={TextButton({clear=false}) {Text("Cancel")}})
}
