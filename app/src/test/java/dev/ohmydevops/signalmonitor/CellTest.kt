package dev.ohmydevops.signalmonitor

import org.junit.Assert.*
import org.junit.Test

class CellTest {
    @Test fun requireUnambiguousIdentities() {
        assertNull(cellKey("LTE","432","35",Int.MAX_VALUE.toLong()))
        assertNull(cellKey("LTE",null,"35",12))
        assertNull(cellKey("GSM","432","11",125))
        assertNotEquals(cellKey("GSM","432","11",125,2),cellKey("GSM","432","11",125,3))
        assertEquals("NR 432-35 / 4294967296",cellKey("NR","432","35",4294967296L))
    }
    @Test fun rejectUnknownsAndSwappedSims() {
        val a=ServingCell(1,"LTE 432-35 / 1")
        val b=ServingCell(1,"LTE 432-35 / 2")
        assertEquals(a.identity,previousCell(a,b))
        assertNull(previousCell(a,a))
        assertNull(previousCell(a,b.copy(subscription=2)))
        assertNull(previousCell(a,null))
        assertNull(previousCell(null,b))
    }
}
