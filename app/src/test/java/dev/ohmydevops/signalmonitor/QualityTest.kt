package dev.ohmydevops.signalmonitor

import org.junit.Assert.assertEquals
import org.junit.Test

class QualityTest {
    @Test fun thresholds() {
        assertEquals("Unknown",quality(null))
        assertEquals("Good",quality(-10))
        assertEquals("Fair",quality(-15))
        assertEquals("Poor",quality(-16))
    }
}
