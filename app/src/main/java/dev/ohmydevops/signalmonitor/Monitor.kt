package dev.ohmydevops.signalmonitor

import android.annotation.SuppressLint
import android.content.Context
import android.database.sqlite.*
import android.net.*
import android.os.Build
import android.telephony.*
import org.json.JSONObject
import java.net.*
import java.io.Writer

fun quality(q:Int?) = when {
    q == null -> "Unknown"
    q >= -10 -> "Good"
    q >= -15 -> "Fair"
    else -> "Poor"
}

data class Reading(val slot:Int, val name:String, val radio:String, val bars:Int?,
                   val power:Int?, val qualityDb:Int?, val noise:Int?, val rssi:Int?,
                   val event:String?=null, val cell:ServingCell?=null, val activeSimCount:Int?=null) {
    val label get()=event ?: radio
    fun json() = JSONObject().put("slot",slot).put("carrier",name).put("radio",radio)
        .put("activeSimCount",activeSimCount).put("cell",cell?.identity).put("event",event).put("bars",bars).put("rsrpDbm",power).put("rsrqDb",qualityDb)
        .put("snrDb",noise).put("rssiDbm",rssi)
}

@SuppressLint("MissingPermission")
fun radios(c:Context,includeCell:Boolean=false):List<Reading> {
    if(c.checkSelfPermission(android.Manifest.permission.READ_PHONE_STATE)!=android.content.pm.PackageManager.PERMISSION_GRANTED) throw SecurityException()
    val subs = c.getSystemService(SubscriptionManager::class.java)?.activeSubscriptionInfoList.orEmpty()
    val active=subs.filter { it.simSlotIndex>=0 }
    return active.sortedBy { it.simSlotIndex }.mapNotNull { s ->
        val slot=s.simSlotIndex+1
        fun missing(reason:String)=Reading(slot,s.carrierName?.toString().orEmpty().ifBlank { "SIM $slot" },
            "Unknown",null,null,null,null,null,reason,activeSimCount=active.size)
        try {
            val t = c.getSystemService(TelephonyManager::class.java)!!.createForSubscriptionId(s.subscriptionId)
            val useCell=includeCell && Gps.enabled.value && Gps.allowed(c)
            val state=if(useCell && Build.VERSION.SDK_INT>=33)
                runCatching { t.getServiceState(TelephonyManager.INCLUDE_LOCATION_DATA_FINE) }.getOrNull() ?: t.serviceState
                else t.serviceState
            val cell=if(useCell) runCatching { registeredCell(state,s.subscriptionId) }.getOrNull() else null
            when(state?.state) {
                ServiceState.STATE_POWER_OFF -> return@mapNotNull null
                ServiceState.STATE_OUT_OF_SERVICE -> return@mapNotNull missing("No service")
                ServiceState.STATE_EMERGENCY_ONLY -> return@mapNotNull missing("Emergency only")
                ServiceState.STATE_IN_SERVICE -> Unit
                else -> return@mapNotNull missing("Reading unavailable")
            }
            val name = when(t.simOperator) {
                "43211" -> "Hamrah Aval"
                "43235" -> "Irancell"
                else -> s.carrierName?.toString().orEmpty().ifBlank { "SIM ${s.simSlotIndex+1}" }
            }
            val radio = when(t.dataNetworkType) {
                13 -> "4G LTE"
                20 -> "5G NR"
                15 -> "H+"
                8,9,10 -> "HSPA"
                3 -> "3G"
                1,2,16 -> "2G"
                else -> "Unknown"
            }
            val signal = if(Build.VERSION.SDK_INT >= 28) t.signalStrength else null
            var power:Int?=null
            var q:Int?=null
            var noise:Int?=null
            var rssi:Int?=null
            if(Build.VERSION.SDK_INT >= 29) {
                val cells = signal?.cellSignalStrengths.orEmpty()
                if(radio=="4G LTE") cells.filterIsInstance<CellSignalStrengthLte>().singleOrNull()?.let {
                    power=it.rsrp.takeIf { v -> v in -140..-43 }
                    q=it.rsrq.takeIf { v -> v in -34..3 }
                    noise=it.rssnr.takeIf { v -> v in -20..30 }
                    rssi=it.rssi.takeIf { v -> v in -113..-51 }
                }
                if(radio=="5G NR") cells.filterIsInstance<CellSignalStrengthNr>().singleOrNull()?.let {
                    power=it.ssRsrp.takeIf { v -> v in -156..-31 }
                    q=it.ssRsrq.takeIf { v -> v in -43..20 }
                    noise=it.ssSinr.takeIf { v -> v in -23..40 }
                }
            }
            Reading(slot,name,radio,signal?.level,power,q,noise,rssi,
                if(signal==null) "Reading unavailable" else null,cell,active.size)
        } catch(e:SecurityException) { throw e }
        catch(e:RuntimeException) { missing("Reading unavailable") }
    }
}

class Archive(c:Context):SQLiteOpenHelper(c,"monitor.db",null,1) {
    private val prefs=c.getSharedPreferences("prefs",0)
    private val streets=java.io.File(c.cacheDir,"streets")
    private lateinit var budget:HistoryBudget
    private fun configure(db:SQLiteDatabase,limit:Long) {
        StreetCache.resize(streets,limit)
        budget=HistoryBudget(db,limit)
        budget.applyLimit()
    }
    override fun onOpen(db:SQLiteDatabase) {
        if(!db.isReadOnly) configure(db,prefs.getLong("limitBytes",defaultLimit))
    }
    @Synchronized fun retention(days:Int,limit:Long) {
        require(days in 1..365 && limit>=1_000_000L)
        prune(days)
        configure(writableDatabase,limit)
        prefs.edit().putInt("days",days).putLong("limitBytes",limit).apply()
    }
    override fun onCreate(db:SQLiteDatabase) {
        db.execSQL("CREATE TABLE history(time INTEGER,slot INTEGER,data TEXT,PRIMARY KEY(time,slot)) WITHOUT ROWID")
    }
    override fun onUpgrade(db:SQLiteDatabase,old:Int,new:Int) = error("Missing migration")
    @Synchronized fun save(time:Long,slot:Int,data:JSONObject) {
        val db=writableDatabase
        budget.makeRoom()
        insert(db,time,slot,data)
    }
    private fun insert(db:SQLiteDatabase,time:Long,slot:Int,data:JSONObject) {
        db.execSQL("INSERT OR REPLACE INTO history VALUES(?,?,?)",arrayOf<Any>(time,slot,data.toString()))
    }
    private var lastTime=0L
    private var cells=emptyMap<Int,ServingCell?>()
    @Synchronized fun saveSignals(time:Long,sims:List<Reading>,fix:JSONObject?,seconds:Int=10,breakBefore:Boolean=false) {
        if(sims.isEmpty()) { cells=emptyMap(); return }
        val compare=!breakBefore && connected(lastTime,time,seconds)
        val db=writableDatabase
        budget.makeRoom()
        db.beginTransaction()
        try {
            for(sim in sims) insert(db,time,sim.slot,sim.json().put("intervalSeconds",seconds).apply {
                if(compare) previousCell(cells[sim.slot],sim.cell)?.let {
                    put("previousCell",it)
                    put("previousObservedAt",lastTime)
                }
                if(breakBefore) put("breakBefore",true)
                if(fix!=null) put("location",fix)
            })
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
        cells=sims.associate { it.slot to it.cell }
        lastTime=time
    }
    @Synchronized fun prune(days:Int) {
        writableDatabase.delete("history","time < ?",arrayOf((System.currentTimeMillis()-86400000L*days.coerceIn(1,365)).toString()))
    }
    fun slots(start:Long,end:Long):List<Int> = readableDatabase.rawQuery(
        "SELECT DISTINCT slot FROM history WHERE time>=? AND time<? AND slot>0 ORDER BY slot",
        arrayOf(start.toString(),end.toString())).use { cursor ->
            buildList { while(cursor.moveToNext()) add(cursor.getInt(0)) }
        }

    fun recent(before:Long,changesOnly:Boolean=false,start:Long=0,slot:Int=0):List<Pair<Long,JSONObject>> {
        val filter=(if(slot>0) "AND slot=$slot " else "") + if(changesOnly) """AND slot>0 AND instr(data,'"previousCell":')>0""" else ""
        return readableDatabase.rawQuery("""SELECT time,data FROM history WHERE time IN
            (SELECT DISTINCT time FROM history WHERE time>=? AND time<? $filter ORDER BY time DESC LIMIT 61)
            $filter ORDER BY time DESC,slot ASC""",arrayOf(start.toString(),before.toString())).use {
            buildList { while(it.moveToNext()) add(it.getLong(0) to JSONObject(it.getString(1))) }
        }
    }
    fun export(w:Writer) {
        w.write("[")
        readableDatabase.rawQuery("SELECT time,data FROM history ORDER BY time",null).use {
            while(it.moveToNext()) {
                if(!it.isFirst) w.write(",\n")
                w.write(JSONObject(it.getString(1)).put("epochMillis",it.getLong(0)).toString())
            }
        }
        w.write("]")
    }
    @Synchronized fun clear() {
        cells=emptyMap()
        writableDatabase.delete("history",null,null)
        writableDatabase.execSQL("VACUUM")
    }
}

fun route(c:Context,n:Network?):String {
    val caps = c.getSystemService(ConnectivityManager::class.java)?.getNetworkCapabilities(n) ?: return "Unknown"
    return when {
        caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
        caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobile data"
        else -> "Other"
    }
}
