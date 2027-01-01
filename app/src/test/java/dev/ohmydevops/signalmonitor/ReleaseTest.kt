package dev.ohmydevops.signalmonitor

import org.junit.Assert.*
import org.junit.Test

class ReleaseTest {
    @Test fun versionsUseNumbers() {
        assertTrue(newer("v1.10.0","1.9.9"))
        assertFalse(newer("v1.5.0","1.5.0-dev"))
        assertFalse(newer("v1.4.0","1.5.0"))
    }
    @Test fun intervalChangesReschedule() {
        val clock=SamplingClock()
        assertTrue(clock.saveDue(0))
        assertEquals(10000L,clock.nextRead(0,false))
        assertFalse(clock.saveDue(5000,60000))
        assertEquals(60000L,clock.nextRead(5000,false))
        assertTrue(clock.saveDue(6000,5000))
        assertTrue(connected(0,60000,60))
        assertFalse(connected(0,20000,10))
    }
    @Test fun errorsExplainTheStageFailure() {
        assertTrue(reason(java.net.UnknownHostException()).contains("DNS"))
        assertTrue(reason(java.net.SocketTimeoutException()).contains("timed out"))
    }
}
