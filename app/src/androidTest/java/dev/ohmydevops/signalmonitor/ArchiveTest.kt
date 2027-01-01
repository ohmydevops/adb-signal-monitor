package dev.ohmydevops.signalmonitor

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Test
import org.json.JSONObject
import java.io.StringWriter

class ArchiveTest {
    @Test fun outagesAndUnrecordedDaysStayDistinct() {
        Archive(InstrumentationRegistry.getInstrumentation().targetContext).use { db ->
            db.clear()
            val ok=Reading(1,"Demo","4G LTE",3,-87,null,null,null)
            val lost=Reading(1,"Demo","Unknown",null,null,null,null,null,"No service")
            db.saveSignals(1000,listOf(ok),null,5)
            db.saveSignals(6000,listOf(lost),null,5)
            db.saveSignals(11000,listOf(lost),null,5)
            db.saveSignals(16000,emptyList(),null,5)
            db.saveSignals(172801000,listOf(ok),null,5)
            db.saveSignals(172806000,listOf(ok),null,5,true)
            val groups=db.range(0,Window.MINUTE,false)
            check(groups.size==3)
            check(groups.take(2).all { !it.second.single().has("bars") && !it.second.single().has("rsrpDbm") })
            check(db.range(86400000,Window.DAY,false).isEmpty())
            // Adjacent status bands meet at the change. Missing intervals stay blank.
            check(groups.last().first==1000L && groups.last().second.single().getInt("rsrpDbm")==-87)
            check(db.coverage(0,Window.WEEK.duration)[1]==listOf(
                Span(1000,6000,0),Span(6000,11000,1),Span(172801000,172801000,0),Span(172806000,172806000,0)))
            db.clear()
        }
    }
    @Test fun locationAndBuckets() {
        Archive(InstrumentationRegistry.getInstrumentation().targetContext).use { db ->
            db.clear()
            val sims=listOf(1,2).map { Reading(it,"Demo","4G LTE",3,-88,null,null,null) }
            val fix=JSONObject().put("latitude",35.7).put("longitude",51.4).put("fixEpochMillis",9900L)
            db.saveSignals(10000L,sims,fix)
            db.saveSignals(15000L,sims,fix)
            db.saveSignals(20000L,sims,null)
            db.saveSignals(300000L,sims,fix)
            check(db.range(0,Window.MINUTE,false).size==3)
            check(db.range(0,Window.MINUTE,true).size==2)
            val map=db.range(0,Window.HOUR,true)
            check(map.map { it.first }==listOf(300000L,15000L))
            check(map.all { it.second.size==2 })
            check(!map.first().second.first().optBoolean("linkedToPrevious"))
            db.saveSignals(295000L,sims,fix,5)
            check(db.range(0,Window.HOUR,true).first().second.first().optBoolean("linkedToPrevious"))
            db.saveSignals(300000L,sims,fix,5,true)
            check(!db.range(0,Window.HOUR,true).first().second.first().optBoolean("linkedToPrevious"))
            val out=StringWriter()
            db.export(out)
            val rows=org.json.JSONArray(out.toString())
            check(rows.getJSONObject(0).has("location"))
            check(!rows.getJSONObject(4).has("location"))
            db.clear()
        }
    }
    @Test fun retentionAndExport() {
        Archive(InstrumentationRegistry.getInstrumentation().targetContext).use { db ->
            db.clear()
            db.save(1,1,JSONObject())
            db.save(System.currentTimeMillis(),2,JSONObject().put("slot",2))
            db.prune(30)
            check(db.recent(Long.MAX_VALUE).size==1)
            val out=StringWriter()
            db.export(out)
            check(org.json.JSONArray(out.toString()).getJSONObject(0).getInt("slot")==2)
            db.clear()
            check(db.recent(Long.MAX_VALUE).isEmpty())
        }
    }
}
