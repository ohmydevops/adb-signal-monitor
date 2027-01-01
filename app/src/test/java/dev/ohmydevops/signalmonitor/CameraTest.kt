package dev.ohmydevops.signalmonitor

import org.junit.Assert.*
import org.junit.Test

class CameraTest {
    @Test fun pinchKeepsTheAnchorAndAppliesPan() {
        val a=Camera(.5,.5,12.0)
        val b=a.move(20.0,30.0,5.0,-10.0,2.0)
        assertEquals(a.x+20/a.scale,b.x+25/b.scale,1e-10)
        assertEquals(a.y+30/a.scale,b.y+20/b.scale,1e-10)
        assertEquals(13.0,b.level,0.0)
        assertEquals(19.0,b.move(0.0,0.0,0.0,0.0,1024.0).level,0.0)
    }
}
