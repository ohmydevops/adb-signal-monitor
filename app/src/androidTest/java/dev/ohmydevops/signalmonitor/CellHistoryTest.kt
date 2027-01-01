package dev.ohmydevops.signalmonitor

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Test
import org.json.JSONObject

class CellHistoryTest {
    @Test fun halvesFollowSlotsEvenWhenOneIsMissing() {
        val right=JSONObject().put("slot",2).put("rsrqDb",-16).put("previousCell","A")
        val left=JSONObject().put("slot",1).put("rsrqDb",-9)
        check(mapPin(listOf(right)).singleSlot==2)
        check(mapPin(listOf(left)).singleSlot==1)
        check(mapPin(listOf(right,left)).singleSlot==null)
        check(mapPin(listOf(right.put("activeSimCount",2))).singleSlot==null)
        check(simHalf(listOf(right,left),1)==SimHalf(Pin.GOOD,false))
        check(simHalf(listOf(left,right),2)==SimHalf(Pin.POOR,true))
        check(simHalf(listOf(right),1)==SimHalf(Pin.UNKNOWN,false))
        check(simHalf(listOf(right),2)==SimHalf(Pin.POOR,true))
    }

    @Test fun colorsMatchQualityWithoutGuessingMissingSignals() {
        fun pin(q:Int)=pinFor(JSONObject().put("rsrqDb",q))
        check(pin(-10)==Pin.GOOD && pin(-11)==Pin.FAIR)
        check(pin(-15)==Pin.FAIR && pin(-16)==Pin.POOR)
        check(pinFor(null)==Pin.UNKNOWN && pin(Int.MAX_VALUE)==Pin.UNKNOWN)
        check(pinFor(JSONObject().put("event","No service"))==Pin.LOST)
    }

    @Test fun cellEventsArePerSlotAndOnlyBetweenConsecutiveReadings() {
        Archive(InstrumentationRegistry.getInstrumentation().targetContext).use { db ->
            db.clear()
            val a=Reading(1,"A","4G LTE",3,-80,-10,null,null,cell=ServingCell(8,"LTE 432-35 / 11"))
            val b=a.copy(cell=ServingCell(8,"LTE 432-35 / 12"))
            val other=a.copy(slot=2,cell=ServingCell(9,"LTE 432-11 / 20"))
            val fix=JSONObject().put("latitude",35.7).put("longitude",51.4)
            db.saveSignals(10000,listOf(a,other),null)
            db.saveSignals(20000,listOf(b,other),fix)
            db.saveSignals(30000,listOf(b,other),null)
            db.saveSignals(40000,listOf(a),null,breakBefore=true)
            db.saveSignals(50000,listOf(a.copy(cell=null)),null)
            db.saveSignals(60000,listOf(b),null)
            db.saveSignals(120000,listOf(a),null)
            val (time,event)=db.recent(Long.MAX_VALUE,true).single()
            check(db.recent(30000,true,20000,1).single().first==20000L)
            check(db.recent(30000,true,20000,2).isEmpty())
            check(db.recent(20000,true,10000,1).isEmpty())
            check(time==20000L && event.getInt("slot")==1)
            check(event.getString("previousCell")==a.cell?.identity)
            check(event.getString("cell")==b.cell?.identity)
            check(event.getJSONObject("location").getDouble("latitude")==35.7)
            db.clear()
            db.saveSignals(130000,listOf(b),null)
            check(db.recent(Long.MAX_VALUE,true).isEmpty())
            db.clear()
        }
    }
}
