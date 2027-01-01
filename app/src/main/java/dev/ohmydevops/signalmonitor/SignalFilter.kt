package dev.ohmydevops.signalmonitor

import androidx.compose.runtime.Composable
import org.json.JSONObject

internal enum class Grade(val label:String,val pin:Pin?) {
    ALL("All",null), GOOD("Good",Pin.GOOD), FAIR("Fair",Pin.FAIR), POOR("Poor",Pin.POOR);
    fun accepts(row:JSONObject)=pin==null || pinFor(row)==pin
    val suffix get()=if(this==ALL) "" else " · $label"
}

@Composable internal fun GradeChoice(grade:Grade,select:(Grade)->Unit) {
    FilterChoice("Quality · RSRQ",grade.label,Grade.entries.map { it.label }) { select(Grade.entries[it]) }
}

internal fun intervalText(seconds:Int)=when {
    seconds<0 -> "Auto"
    seconds==0 -> "All samples"
    seconds<60 -> "$seconds s"
    else -> "${seconds/60} min"
}

// Apply predicates to raw readings before selecting the last match in a bucket.
// A skipped timestamp breaks the route. Never infer travel between cell events.
internal fun Archive.filtered(start:Long,end:Long,grade:Grade,events:Boolean,map:Boolean,
    seconds:Int,slot:Int=0,limit:Int=Int.MAX_VALUE):Groups {
    val conditions=buildString {
        append("slot>0 AND time>=? AND time<?")
        if(slot>0) append(" AND slot=$slot")
        if(map) append(""" AND instr(data,'"location":{')>0""")
        if(events && !map) append(""" AND instr(data,'"previousCell":')>0""")
    }
    val width=(seconds*1000L).coerceAtLeast(1L)
    val result=mutableListOf<Pair<Long,List<JSONObject>>>()
    val sql="SELECT time,data FROM history WHERE $conditions ORDER BY time DESC,slot DESC"
    readableDatabase.rawQuery(sql,arrayOf(start.toString(),end.toString())).use { cursor ->
        var valid=cursor.moveToFirst()
        var bucket=-1L
        var newer:JSONObject?=null
        var continuous=false
        while(valid && result.size<limit) {
            val time=cursor.getLong(0)
            val items=mutableListOf<JSONObject>()
            val excluded=mutableListOf<JSONObject>()
            do {
                val row=JSONObject(cursor.getString(1))
                if(grade.accepts(row) && (!events || row.has("previousCell"))) items.add(row)
                else if(map) excluded.add(JSONObject().put("slot",row.optInt("slot"))
                    .put("carrier",row.optString("carrier")).put("filteredOut",true))
                valid=cursor.moveToNext()
            } while(valid && cursor.getLong(0)==time)
            if(items.isEmpty()) { continuous=false; continue }
            items.reverse()
            items.addAll(excluded)
            val group=(time-start)/width
            val head=items.first()
            if(group!=bucket) {
                if(continuous && !events) newer?.put("linkedToPrevious",true)
                else newer?.put("breakBefore",true)
                result.add(time to items)
                bucket=group
                newer=head
                continuous=true
            }
            if(events || head.optBoolean("breakBefore")) continuous=false
            if(valid && !connected(cursor.getLong(0),time,head.optInt("intervalSeconds",5))) continuous=false
        }
    }
    return result
}
