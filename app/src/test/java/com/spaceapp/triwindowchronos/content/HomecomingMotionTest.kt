package com.spaceapp.triwindowchronos.content

import com.pico.spatial.core.math.Vector3
import com.spaceapp.triwindowchronos.Homecoming
import com.spaceapp.triwindowchronos.RelayLevel
import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Test

class HomecomingMotionTest {
    private val motion = HomecomingMotion
    private val g = StageGeometry
    private val bounds = g.displayEnvelope(1f, RelayLevel.HUB)

    private fun inside(p:Vector3, radius:Float) {
        assertTrue(abs(p.x)+radius <= bounds.halfX)
        assertTrue(abs(p.y)+radius <= bounds.halfY)
        assertTrue(abs(p.z)+radius <= bounds.halfZ)
    }

    @Test fun sparkArrivesAtEachRidgeBeforeTheStudsLightUpInPairs() {
        assertNull(motion.spark(0L))
        for ((i,beat) in motion.notes.withIndex()) {
            val t = beat.atMs
            assertTrue(g.dist(motion.gables[i],checkNotNull(motion.spark(t))) < .00001f)
            assertEquals(0f,motion.lights(t,i,0),0f)
            assertTrue(motion.lights(t+160L,i,0) > 0f)
            assertEquals(0f,motion.lights(t+160L,i,5),0f)
            assertTrue(motion.lights(t+750L,i,5) > .85f)
        }
        for (ms in 0L..Homecoming.DONE.atMs step 8) motion.spark(ms)?.let { inside(it,.016f) }
        assertNull(motion.spark(Homecoming.THANKS.atMs))
        assertEquals(1f,motion.reveal(620L),.00001f)
    }

    @Test fun salutesLaunchFromBothSidesClearTheHudAndFinishBeforeTheStill() {
        for (bank in motion.bursts) {
            assertTrue(bank.zipWithNext().all { (a,b) -> b.at-a.at > motion.FLIGHT+motion.FALL })
            assertTrue(bank.last().at+motion.FALL < Homecoming.DONE.atMs)
            assertTrue(bank.last().radius > bank.first().radius)
            for (b in bank) {
                val centre = motion.bankOrigin(b)
                fun world(p:Vector3) = Vector3(centre.x+p.x*motion.SKY_SCALE,centre.y+p.y*motion.SKY_SCALE,
                    centre.z+p.z*motion.SKY_SCALE)
                for (frame in 0..120) {
                    val t = frame/120f
                    inside(world(b.launch(t)),.014f)
                    for (ray in 0 until motion.RAYS) {
                        val p = b.star(ray,t)
                        if (frame==0) assertTrue(g.dist(p,b.launch(1f)) < .00001f)
                        inside(world(p),.011f*motion.SKY_SCALE)
                        inside(world(b.tail(ray,t)),.006f*motion.SKY_SCALE)
                        assertTrue(abs(world(p).x) > .414f)
                    }
                }
            }
        }
    }

    @Test fun lastFireworksDrawOneClosedHeartAndASixArmedSnowflake() {
        val (heart,snow) = motion.bursts.map { it.last() }
        for (i in 0 until motion.RAYS) {
            val next = heart.star((i+1)%motion.RAYS,.55f)
            assertTrue(g.dist(next,heart.tail(i,.55f)) < .00001f)
            val fork = snow.tail(i,.55f)
            if (i%4==0) {
                assertEquals(snow.x,fork.x,.00001f)
            } else {
                assertTrue(g.dist(fork,snow.star(i-i%4,.55f)) < .00001f)
            }
        }
    }

    @Test fun flakesLeaveTheFiguresClearAndFadeBeforeWrappingOrReplaying() {
        var largest = 0f
        for (i in 0 until motion.FLAKES) {
            for (ms in 0L..Homecoming.DONE.atMs step 10) {
                val p = motion.flake(i,ms)
                val k = motion.snowSize(i,ms,p.y)
                if (ms <= Homecoming.TODAY.atMs || ms == Homecoming.DONE.atMs) assertEquals(0f,k,0f)
                inside(p,.014f*k*motion.SKY_SCALE)
                assertTrue(p.z < -.20f || abs(p.x)-.014f*k*motion.SKY_SCALE > .436f)
                largest = maxOf(k,largest)
            }
            assertEquals(0f,motion.snowSize(i,9_000L,.473f),0f)
            assertEquals(0f,motion.snowSize(i,9_000L,-.414f),0f)
        }
        assertTrue(largest > 2.5f)
    }

    @Test fun salutesUseOnlyTheUnusedSidesOfTheExistingVolume() {
        for (zoom in zooms) {
            for (level in RelayLevel.mainRooms)
                assertEquals(g.computeStageEnvelope(zoom,level),g.displayEnvelope(zoom,level))
            val play = g.computeStageEnvelope(zoom,RelayLevel.HUB)
            assertEquals(play,bounds.copy(halfX=play.halfX))
            val v = g.towerVolume
            val scale = g.stageScale(RelayLevel.HUB,zoom,1.18f,v.width.toFloat(),v.height.toFloat(),.0008f)
            assertEquals(.77036f,scale*motion.SKY_SCALE,.001f)
        }
    }
}
