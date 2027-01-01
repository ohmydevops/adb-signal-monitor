package dev.ohmydevops.signalmonitor

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Test
import org.json.JSONObject
import java.io.StringWriter

class ArchiveTest {
    @Test fun subminuteBucketsQualityAndEventsUseRealSamples() {
        Archive(InstrumentationRegistry.getInstrumentation().targetContext).use { db ->
            db.clear()
            val fix=JSONObject().put("latitude",35.7).put("longitude",51.4).put("fixEpochMillis",1000L)
            for(t in listOf(1000L,6000L,11000L,16000L,31000L)) {
                val row=Reading(1,"A","LTE",3,-88,if(t==6000L) -17 else -9,null,null).json()
                    .put("location",fix).put("intervalSeconds",5)
                if(t==11000L || t==16000L) row.put("previousCell","old").put("cell","new")
                db.save(t,1,row)
                db.save(t,2,Reading(2,"B","LTE",2,-95,-12,null,null).json().put("location",fix))
            }
            check(db.range(0,Window.MINUTE,true,10).map{it.first}==listOf(31000L,16000L,6000L))
            check(db.range(0,Window.MINUTE,true,30).map{it.first}==listOf(31000L,16000L))
            val good=db.filtered(0,60000,Grade.GOOD,false,true,10)
            check(good.map { it.first }==listOf(31000L,16000L,1000L))
            check(good.none { it.second.first().optBoolean("linkedToPrevious") })
            check(good.all { mapPin(it.second).singleSlot==null && mapPin(it.second).second.pin==Pin.FILTERED })
            check(good.first().second.last().getString("carrier")=="B")
            check(db.filtered(0,60000,Grade.POOR,false,true,30).single().first==6000L)
            check(db.filtered(0,60000,Grade.FAIR,false,false,0,2).size==5)
            val changes=db.filtered(0,60000,Grade.ALL,true,true,0)
            check(changes.map { it.first }==listOf(16000L,11000L))
            check(changes.first().second.first().optBoolean("breakBefore"))
            db.clear()
        }
    }

    @Test fun archiveRollsOverWithoutSplittingSimPairs() {
        val c=InstrumentationRegistry.getInstrumentation().targetContext
        Archive(c).use { db ->
            try {
                db.clear()
                db.retention(30,1_000_000L)
                val sim=Reading(1,"Demo".repeat(250),"LTE",3,-87,-10,null,null)
                val start=System.currentTimeMillis()
                repeat(500) { db.saveSignals(start+it,listOf(sim,sim.copy(slot=2)),null) }
                check(c.getDatabasePath("monitor.db").length()<=950_000L)
                db.retention(30,defaultLimit)
                repeat(1200) { db.saveSignals(start+500+it,listOf(sim,sim.copy(slot=2)),null) }
                db.retention(30,1_000_000L)
                check(c.getDatabasePath("monitor.db").length()<=950_000L)
                db.readableDatabase.rawQuery("SELECT min(time),max(time),min(n) FROM (SELECT time,count(*) n FROM history GROUP BY time)",null).use {
                    check(it.moveToFirst() && it.getLong(0)>start && it.getLong(1)==start+1699 && it.getInt(2)==2)
                }
            } finally {
                db.clear()
                db.retention(30,defaultLimit)
            }
        }
    }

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
            check(db.slots(10000,20000)==listOf(1,2))
            check(db.recent(20000,start=10000,slot=2).map { it.first }==listOf(15000L,10000L))
            check(db.recent(20000,start=10000,slot=2).all { it.second.getInt("slot")==2 })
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
