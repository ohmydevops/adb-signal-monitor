package dev.ohmydevops.signalmonitor

import android.database.DatabaseUtils
import android.database.sqlite.SQLiteDatabase
import java.io.File

internal const val defaultLimit=512_000_000L

internal fun parseLimit(input:String,unit:String):Long? {
    val value=input.trim().replace(',','.')
    if(!value.matches(Regex("[0-9]+([.][0-9]+)?"))) return null
    return runCatching {
        value.toBigDecimal().movePointRight(if(unit=="GB") 9 else 6).longValueExact()
    }.getOrNull()?.takeIf { it>=1_000_000L }
}

internal fun cacheLimit(limit:Long)=minOf(limit/20,16_000_000L)

// Serialize tile writes so simultaneous downloads cannot spend the same free space.
internal object StreetCache {
    private var limit=cacheLimit(defaultLimit)
    @Synchronized fun resize(dir:File,total:Long) {
        limit=cacheLimit(total)
        trim(dir,limit)
    }
    private fun trim(dir:File,budget:Long):Boolean {
        val files=dir.listFiles() ?: return true
        var used=files.sumOf { it.length() }
        if(used<=budget) return true
        for(file in files.sortedBy { it.lastModified() }) {
            val bytes=file.length()
            if(file.delete()) used-=bytes
            if(used<=budget) break
        }
        return used<=budget
    }
    @Synchronized fun write(dir:File,file:File,bytes:ByteArray) {
        if(bytes.size>limit) return
        dir.mkdirs()
        if(trim(dir,limit-bytes.size)) file.writeBytes(bytes)
    }
}

// Reserve room for B-tree splits before writing a complete multi-SIM sample.
internal class HistoryBudget(private val db:SQLiteDatabase,total:Long) {
    private val page=db.pageSize
    private val pages=(total-cacheLimit(total))/page
    private val reserve=minOf(16L,pages/5)
    private fun count(name:String)=DatabaseUtils.longForQuery(db,"PRAGMA $name",null)
    private fun used()=count("page_count")-count("freelist_count")

    fun applyLimit() {
        if(count("page_count")>pages) {
            makeRoom()
            db.execSQL("VACUUM")
        }
        db.setMaximumSize(pages*page)
    }

    fun makeRoom() {
        if(count("page_count")<pages-reserve || used()<pages-reserve) return
        val target=pages-reserve-maxOf(2L,pages/100)
        var remaining=DatabaseUtils.queryNumEntries(db,"history")
        var occupied=used()
        while(occupied>target && remaining>0) {
            // Estimate by the actual page density, then remeasure after each batch.
            // Never let a single batch consume the newest timestamp.
            val estimate=(remaining*((occupied-target).toDouble()/occupied)*.8).toLong()
            val batch=estimate.coerceIn(1L,maxOf(1L,remaining/3))
            val removed=db.delete("history","""time < (SELECT max(time) FROM history)
                AND time <= (SELECT max(time) FROM
                (SELECT time FROM history ORDER BY time LIMIT $batch))""",null)
            if(removed==0) break
            remaining-=removed
            occupied=used()
        }
    }
}
