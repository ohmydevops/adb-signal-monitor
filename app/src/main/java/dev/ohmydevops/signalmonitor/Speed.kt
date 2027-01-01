package dev.ohmydevops.signalmonitor

import android.content.Context
import android.net.ConnectivityManager
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.Alignment
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject
import java.io.*
import java.net.*
import javax.net.ssl.SSLException

internal fun reason(e:Exception)=when(e) {
    is UnknownHostException -> "DNS could not resolve speed.cloudflare.com."
    is SocketTimeoutException -> "The connection timed out. Check your signal or VPN and retry."
    is SSLException -> "Secure connection failed. Check the device clock or network filtering."
    is ConnectException -> "Cloudflare could not be reached."
    is SecurityException -> "Android blocked network access."
    is SocketException -> "The connection was closed or reset."
    is EOFException -> "The server stopped sending data early."
    is IllegalStateException -> e.message ?: "Connection changed."
    else -> "Network error (${e.javaClass.simpleName})."
}

private fun measure(c:Context,r:JSONObject,progress:(String)->Unit) {
    val cm=c.getSystemService(ConnectivityManager::class.java)!!
    val net=cm.activeNetwork ?: error("Offline. Connect to Wi-Fi or mobile data.")
    val initial=connection(c)
    val label=initial.path
    r.put("network",label).put("vpn",initial.vpn).put("dataSim",initial.sim)
    fun verify() {
        check(net==cm.activeNetwork && label==route(c,net)) { "Network or VPN changed. Retry on a stable route." }
    }
    fun transfer(size:Int,upload:Boolean=false):Double {
        verify()
        val path=if(upload) "__up" else "__down?bytes=$size"
        val h=net.openConnection(URL("https://speed.cloudflare.com/$path")) as HttpURLConnection
        h.connectTimeout=10000
        h.readTimeout=20000
        h.useCaches=false
        h.instanceFollowRedirects=false
        h.setRequestProperty("Accept-Encoding","identity")
        val start=System.nanoTime()
        try {
            if(upload) {
                h.doOutput=true
                h.setFixedLengthStreamingMode(size)
                h.outputStream.use { it.write(ByteArray(size)) }
            }
            val code=h.responseCode
            check(code in 200..299) { when(code) {
                429 -> "Cloudflare rate limit (HTTP 429). Wait before retrying."
                in 300..399 -> "Redirect (HTTP $code). Check whether Wi-Fi needs sign-in."
                else -> "Cloudflare returned HTTP $code."
            } }
            val bytes=h.inputStream.use { it.copyTo(object:OutputStream(){
                override fun write(b:Int) {}
                override fun write(b:ByteArray,off:Int,len:Int) {}
            }) }
            val elapsed=System.nanoTime()-start
            check(upload || bytes==size.toLong()) { "Expected $size bytes but received $bytes." }
            verify()
            return if(size==0) elapsed/1e6 else size*8000.0/elapsed
        } finally { h.disconnect() }
    }
    val times=mutableListOf<Double>()
    var lastError=""
    for(i in 1..5) {
        progress("HTTPS response $i / 5")
        try { times.add(transfer(0)) }
        catch(e:IOException) { lastError=reason(e) }
        r.put("responses",times.size).put("attempts",i)
        if(i==2 && times.isEmpty()) error(lastError)
    }
    check(times.size>=2) { lastError }
    val sorted=times.sorted()
    r.put("httpsMs",(sorted[(times.size-1)/2]+sorted[times.size/2])/2)
        .put("variationMs",times.zipWithNext { a,b -> kotlin.math.abs(b-a) }.average())
    progress("Download · 4 MB")
    r.put("downMbps",transfer(4000000))
    progress("Upload · 1 MB")
    r.put("upMbps",transfer(1000000,true))
}

internal object SpeedRun {
    val status=MutableStateFlow("")
    val finished=MutableStateFlow(0L)
    val unsaved=MutableStateFlow<JSONObject?>(null)
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
    fun start(app:Context) {
        if(!status.compareAndSet("","Checking route")) return
        unsaved.value=null
        scope.launch {
            val start=System.currentTimeMillis()
            val r=JSONObject().put("network","Unknown").put("startedAt",start)
            try {
                try { measure(app,r) { status.value=it } }
                catch(e:Exception) { r.put("error",status.value+" · "+reason(e)) }
                val time=System.currentTimeMillis()
                r.put("durationMs",time-start)
                try { Monitor.db.save(time,0,r) }
                catch(e:Exception) { unsaved.value=r }
                finished.value=time
            } finally { status.value="" }
        }
    }
}

@Composable private fun SpeedEntry(r:JSONObject) {
    if(r.has("error")) Text(r.getString("error"),color=androidx.compose.ui.graphics.Color(0xffffad99))
    Line("Tested route",r.optString("network"))
    if(r.has("vpn")) Line("VPN",r.optString("vpn"))
    if(r.has("dataSim")) Line("Data SIM setting",r.optString("dataSim"))
    for((key,label) in listOf("downMbps" to "Download","upMbps" to "Upload","httpsMs" to "Median HTTPS","variationMs" to "Time variation")) {
        if(r.has(key)) Line(label,"%.2f".format(r.getDouble(key))+if(key.endsWith("Mbps")) " Mbps" else " ms")
    }
    if(r.has("responses")) Line("HTTPS responses","${r.optInt("responses")} / ${r.optInt("attempts",5)}")
    if(r.has("durationMs")) Line("Duration","%.1f s".format(r.optLong("durationMs")/1000.0))
}

@Composable internal fun speedResults(info:Connection):Boolean {
    val app=LocalContext.current.applicationContext
    val stage by SpeedRun.status.collectAsState()
    val done by SpeedRun.finished.collectAsState()
    val unsaved by SpeedRun.unsaved.collectAsState()
    var history by remember { mutableStateOf(false) }
    var detail by remember { mutableStateOf<Pair<Long,JSONObject>?>(null) }
    var page by remember(done) { mutableIntStateOf(0) }
    var rows by remember { mutableStateOf<List<Pair<Long,JSONObject>>>(emptyList()) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(done,page) {
        failed=false
        try {
            rows=withContext(Dispatchers.IO) {
                Monitor.db.readableDatabase.rawQuery("SELECT time,data FROM history WHERE slot=0 ORDER BY time DESC LIMIT 6 OFFSET ?",arrayOf((page*5).toString())).use {
                    buildList { while(it.moveToNext()) add(it.getLong(0) to JSONObject(it.getString(1))) }
                }
            }
        } catch(e:CancellationException) { throw e }
        catch(e:Exception) { failed=true }
    }
    if(!history) {
        Panel(info.path+"  ·  VPN "+info.vpn) {
            if(info.path=="Mobile data") Text(info.sim,color=carbonBlue)
            if(info.access!="Validated") Text(info.access,color=muted)
            if(stage.isNotEmpty()) {
                Text(stage)
                LinearProgressIndicator(Modifier.fillMaxWidth())
            } else {
                val latest=rows.firstOrNull()
                val result=unsaved ?: latest?.second
                if(unsaved!=null) Text("Result not saved. Check free storage.")
                else if(latest!=null) Text("Last test · "+clock(latest.first)+" · "+latest.second.optString("network"),color=muted,fontSize=12.sp)
                if(result?.has("error")==true) Text(result.getString("error"),color=androidx.compose.ui.graphics.Color(0xffffad99))
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    for((key,label) in listOf("downMbps" to "↓ Download","upMbps" to "↑ Upload")) {
                        Column(Modifier.weight(1f)) {
                            Text(label,color=muted,fontSize=14.sp)
                            Text(if(result?.has(key)==true) "%.2f".format(result.getDouble(key)) else "—",
                                color=carbonBlue,fontSize=27.sp,fontWeight=FontWeight.Bold)
                            Text("Mbps",color=muted,fontSize=12.sp)
                        }
                    }
                }
                if(result?.has("httpsMs")==true) Line("HTTPS latency","%.0f ms".format(result.getDouble("httpsMs")))
                if(unsaved!=null && result!=null) SpeedEntry(result)
            }
            Button({SpeedRun.start(app)},Modifier.fillMaxWidth().height(52.dp),enabled=stage.isEmpty()) {
                Text(if(stage.isEmpty()) "Run speed test" else "Testing…")
            }
            Text("Cloudflare · About 5 MB per test",color=muted,fontSize=13.sp)
        }
        OutlinedButton({history=true},Modifier.fillMaxWidth()) { Text("Test history  →") }
    } else {
        androidx.activity.compose.BackHandler { history=false; page=0 }
        TextButton({history=false; page=0}) { Text("‹ Back to test") }
        Panel("Test history") {
            if(failed) Text("Could not read local history.")
            else if(rows.isEmpty()) Text("No tests yet.",color=muted)
            rows.take(5).forEach { entry ->
                val (time,r)=entry
                HorizontalDivider()
                Column(Modifier.fillMaxWidth().clickable {detail=entry}.padding(vertical=6.dp)) {
                    Text(clock(time)+" · "+r.optString("network"),color=muted,fontSize=13.sp)
                    Text(if(r.has("error")) "Failed · View reason ›" else
                        listOf("downMbps" to "↓","upMbps" to "↑").mapNotNull { (k,arrow) ->
                            if(r.has(k)) "$arrow %.2f Mbps".format(r.getDouble(k)) else null
                        }.joinToString("    ")+"  ›",color=carbonBlue)
                }
            }
            if(page>0 || rows.size>5) Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
                TextButton({page--},enabled=page>0) { Text("‹ Newer") }
                Text("Page ${page+1}")
                TextButton({page++},enabled=rows.size>5) { Text("Older ›") }
            }
        }
    }
    detail?.let { (time,result) ->
        AlertDialog(onDismissRequest={detail=null},title={Text(clock(time),fontSize=18.sp)},
            text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) { SpeedEntry(result) }},
            confirmButton={TextButton({detail=null}) { Text("Done") }})
    }
    return history
}
