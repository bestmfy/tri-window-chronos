package com.spaceapp.triwindowchronos.content

import com.pico.spatial.core.math.Vector3
import org.junit.Assert.*
import org.junit.Test

class WaterPathTest {
    private val h = ClockhousePath
    private val g = StageGeometry

    private fun followsPipe(p:Vector3,points:List<Vector3>) {
        assertTrue(points.zipWithNext().any { (a,b) ->
            g.dist(a,p)+g.dist(p,b)-g.dist(a,b)<.000001f
        })
    }

    @Test fun eachMeltDropFollowsBothElbowsAndFallsStraightDownFromTheSpout() {
        val last=g.meltPipe.last()
        var previous=g.meltPipe.first()
        for (i in 0..1000) {
            val drop=g.meltDrop(i/1000f)
            assertTrue(drop.y<=previous.y+.00001f)
            if (i<800) followsPipe(drop,g.meltPipe)
            else {
                assertEquals(last.x,drop.x,.000001f)
                assertEquals(last.z,drop.z,.000001f)
                assertTrue(drop.y>=g.dripTray.y-.000001f)
            }
            assertTrue(g.dist(drop,previous)<.0004f)
            previous=drop
        }
        assertTrue(g.dist(g.dripTray,previous)<.000001f)
    }

    @Test fun fillingStaysAboveTheReservoirAndOnlyTheOpenDrainLeaks() {
        val start=h.inlet.first()
        assertEquals(h.well.x,start.x,.00001f)
        for (i in 0..1000) {
            val f=i/1000f
            val p=h.waterDrop(true,f)
            followsPipe(p,h.inlet)
            assertTrue(p.y-.005f>h.basinFloor+.004f)
            val spill=h.waterDrop(false,f)
            assertEquals(h.drain.x,spill.x,.0001f)
            assertTrue(spill.y<h.drain.y)
        }
        val end=h.waterDrop(true,1f)
        assertTrue(end.x in -h.GAP..0f)
        assertTrue(kotlin.math.abs(end.z-h.laneZ)<.04f)
        assertTrue(h.waterDrop(false,1f).y<h.basinFloor-.06f)
    }
}
