package dev.ohmydevops.signalmonitor

import org.junit.Assert.*
import org.junit.Test

class SamplingClockTest {
    @Test fun staleAndFutureLocationsAreExcluded() {
        assertFalse(freshFix(-1L))
        assertTrue(freshFix(0L))
        assertTrue(freshFix(5000L))
        assertFalse(freshFix(5001L))
    }

    @Test fun dashboardAndBackgroundShareTheSameSaveDeadline() {
        val timer=SamplingClock()
        for(t in 0L..60000L step 1000L) {
            assertEquals(t%5000L==0L,timer.saveDue(t,5000L))
            assertEquals(t+1000L,timer.nextRead(t,true))
        }
        assertEquals(65000L,timer.nextRead(60000L,false))
        assertTrue(timer.saveDue(65000L,5000L))
        assertFalse(timer.saveDue(68750L,5000L))
        assertEquals(69750L,timer.nextRead(68750L,true))
        assertEquals(70000L,timer.nextRead(69750L,true))
        assertTrue(timer.saveDue(70000L,5000L))
    }

    @Test fun sleepSkipsMissedWrites() {
        val timer=SamplingClock()
        assertTrue(timer.saveDue(1L))
        assertTrue(timer.saveDue(90001L))
        assertFalse(timer.saveDue(90002L))
        assertEquals(100001L,timer.nextRead(90002L,false))
    }
}
