package dev.ohmydevops.signalmonitor

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalUriHandler
import kotlinx.coroutines.*
import org.json.JSONObject
import java.net.*

private fun apkName(tag:String) = "dev.ohmydevops.signalmonitor-${tag.removePrefix("v")}.apk"

internal fun newer(tag:String,installed:String):Boolean {
    fun parts(s:String):List<Int> {
        val v=s.removePrefix("v").removeSuffix("-dev").split('.')
        require(v.size==3)
        return v.map { it.toInt() }
    }
    val a=parts(tag)
    val b=parts(installed)
    return a.indices.firstOrNull { a[it]!=b[it] }?.let { a[it]>b[it] } ?: false
}

internal class Updates(c:Context) {
    private val prefs=c.getSharedPreferences("prefs",0)
    var automatic by mutableStateOf(prefs.getBoolean("autoUpdates",false))
    var busy by mutableStateOf(false)
    var message by mutableStateOf("")
    var tag by mutableStateOf(prefs.getString("releaseTag","").orEmpty())
    val available get()=tag.isNotEmpty() && newer(tag,BuildConfig.VERSION_NAME)
    suspend fun check(auto:Boolean) {
        val now=System.currentTimeMillis()
        if(busy || auto && (!automatic || now-prefs.getLong("checked",0L) in 0L until 86400000L)) return
        busy=true
        try {
            val latest=withContext(Dispatchers.IO) {
                val h=URL("https://api.github.com/repos/ohmydevops/adb-signal-monitor/releases/latest").openConnection() as HttpURLConnection
                try {
                    h.setRequestProperty("User-Agent","SignalMonitor-Android")
                    h.connectTimeout=8000
                    h.readTimeout=10000
                    h.useCaches=false
                    check(h.responseCode==200)
                    val data=JSONObject(h.inputStream.bufferedReader().use { it.readText() })
                    val assets=data.getJSONArray("assets")
                    val tag=data.getString("tag_name")
                    require(tag.matches(Regex("v[0-9]+[.][0-9]+[.][0-9]+")))
                    check((0 until assets.length()).any { assets.getJSONObject(it).getString("name")==apkName(tag) })
                    tag
                } finally { h.disconnect() }
            }
            val update=newer(latest,BuildConfig.VERSION_NAME)
            tag=latest
            prefs.edit().putLong("checked",now).putString("releaseTag",tag).apply()
            message=if(update) "" else "You’re up to date."
        } catch(e:CancellationException) { throw e }
        catch(e:Exception) { message="Couldn’t check GitHub. Try again later." }
        finally { busy=false }
    }
}

@Composable internal fun UpdatePanel(updates:Updates) {
    val prefs=androidx.compose.ui.platform.LocalContext.current.getSharedPreferences("prefs",0)
    val scope=rememberCoroutineScope()
    val uri=LocalUriHandler.current
    Panel("Updates · v"+BuildConfig.VERSION_NAME) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text("Check GitHub daily while open",Modifier.weight(1f))
            Switch(updates.automatic,{ on ->
                updates.automatic=on
                prefs.edit().putBoolean("autoUpdates",on).apply()
                if(on) scope.launch { updates.check(true) }
            })
        }
        if(updates.available) Button({
            try { uri.openUri("https://github.com/ohmydevops/adb-signal-monitor/releases/download/${updates.tag}/${apkName(updates.tag)}") }
            catch(e:Exception) { updates.message="No browser available." }
        }) { Text("Download "+updates.tag) }
        OutlinedButton({scope.launch { updates.check(false) }},enabled=!updates.busy) {
            Text(if(updates.busy) "Checking…" else "Check for updates")
        }
        if(updates.message.isNotEmpty()) Text(updates.message,color=muted)
    }
}
