package dev.ohmydevops.signalmonitor

import org.junit.Test
import org.junit.Assert.*

class LiveMapTest {
    @Test fun decimalLimitsCanExceedOneGigabyte() {
        assertEquals(defaultLimit,parseLimit("512","MB"))
        assertEquals(2_750_000_000L,parseLimit("2.75","GB"))
        assertEquals(1_000_000L,parseLimit("0,001","GB"))
        for(bad in listOf("0","-1","1e99","NaN","99999999999999999")) assertNull(parseLimit(bad,"GB"))
    }

    @Test fun localDaysMeetAtMidnightEvenWhenClocksChange() {
        val zone=java.time.ZoneId.of("America/New_York")
        for((day,hours) in listOf("2026-03-08" to 23,"2026-11-01" to 25,"2026-02-01" to 24)) {
            val date=java.time.LocalDate.parse(day)
            val (a,b)=dayBounds(date,zone)
            assertEquals(hours*3600000L,b-a)
            assertEquals(b,dayBounds(date.plusDays(1),zone).first)
        }
    }

    @Test fun fullCircleRequiresOneObservedAndOneActiveSim() {
        assertEquals(1,fullCircleSlot(1,1))
        assertEquals(2,fullCircleSlot(2,1))
        assertEquals(2,fullCircleSlot(2,null))
        assertNull(fullCircleSlot(1,2))
        assertNull(fullCircleSlot(null,2))
        assertNull(fullCircleSlot(0,1))
    }

    @Test fun followingCentersTheNewestPointWithoutChangingZoom() {
        val point=Geo(35.7,51.4)
        val camera=Camera(.4,.4,16.5).centered(point)
        assertEquals(16.5,camera.level,0.0)
        val view=Viewport(camera,369,537)
        assertEquals(.5f,view.position(point).x,0.0001f)
        assertEquals(.5f,view.position(point).y,0.0001f)
    }

    @Test fun briefDoesNotInventQualityOrPower() {
        val sim=Reading(1,"Example","4G LTE",4,-80,-16,null,null)
        assertEquals("SIM 1 · Poor · -80 dBm · -16 dB",signalBrief(sim))
        assertEquals("SIM 1 · 4/4 bars",signalBrief(sim.copy(power=null,qualityDb=null)))
        assertEquals("SIM 1 · No service",signalBrief(sim.copy(power=null,qualityDb=null,bars=null,event="No service")))
    }
}
