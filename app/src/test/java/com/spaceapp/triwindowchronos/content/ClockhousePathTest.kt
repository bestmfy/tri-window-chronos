package com.spaceapp.triwindowchronos.content

import com.pico.spatial.core.math.Vector3
import com.spaceapp.triwindowchronos.*
import com.spaceapp.triwindowchronos.Era.*
import com.spaceapp.triwindowchronos.RelayLevel.*
import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Test

class ClockhousePathTest {
    private val g=StageGeometry
    private val h=ClockhousePath
    private fun near(a:Vector3,b:Vector3,epsilon:Float=.00005f) {
        assertTrue("$a != $b",g.dist(a,b)<epsilon)
    }

    @Test fun everyShoePositionInTheTowerFollowsTheLiftOrAnActualDeck() {
        var prev:Vector3?=null
        for (day in Era.entries) for (ms in 0L..Clockhouse.walkMs(HUB,day)) {
            val foot=h.feet(day,ms)
            prev?.let { near(it,foot,.0006f) }
            prev=foot
            assertEquals(h.laneZ,foot.z,.0001f)
            val ride=day==PRESENT && ms in Clockhouse.BOARD_LIFT_MS..Clockhouse.LIFT_TOP_MS
            if (ride) {
                assertEquals(h.LIFT_X,foot.x,.00001f)
                assertEquals(h.liftY(day,ms),foot.y,.00001f)
            } else {
                val deck=if (day==PAST || day==PRESENT && ms<Clockhouse.BOARD_LIFT_MS) h.lowY else h.highY
                assertTrue(foot.y-deck in -.00001f.. .0052f)
            }
        }
        assertEquals(h.END_X,prev!!.x,.0001f)
    }

    @Test fun eachChapterHasContinuousContactAtTheHingesAndTheDayBoundaries() {
        for (level in RelayLevel.mainRooms) for (focus in Era.entries) for (zoom in listOf(1f,1.26f,1.52f)) {
            val rooms=layout(level,focus,zoom)
            var prev:Vector3?=null
            for (day in Era.entries) {
                val ready=machine.start(level).copy(robotEra=day)
                val duration=Clockhouse.walkMs(level,day)
                for (ms in 0L..duration step 5) {
                    val w=ready.copy(robotWalkMs=ms)
                    val pose=CabinPath.feet(w,rooms)
                    val here=rooms.getValue(day)
                    prev?.let { near(it,pose.point,.0021f) }
                    prev=pose.point
                    if (level==GEAR && ms in Clockhouse.RIDE_START..Clockhouse.RIDE_END) {
                        assertFalse(pose.stepping)
                        near(pose.point,g.localToStage(here,Vector3(0f,CabinPath.lift(w,day),g.lane(level))))
                    }
                    if (day!=FUTURE && ms in duration-930..duration-252) {
                        val other=rooms.getValue(day.next!!)
                        val a=CabinPath.lip(level,day,here,true)
                        val b=CabinPath.lip(level,day.next!!,other,false)
                        val t=(ms-duration+930)/(.73f*930)
                        near(g.lerp(a,b,t),pose.point)
                    }
                }
            }
        }
    }

    @Test fun theCounterweightDescendsBeforeBoardingAndTheCarDocksBeforeDeparture() {
        val rooms = layout(GEAR,PRESENT,1f)
        val world = machine.start(GEAR).copy(robotEra=PRESENT,wound=true)
            .edit(PRESENT) { it.copy(jug=Item(Site.LOAD,Form.FULL)) }
        fun at(ms: Long) = world.copy(robotWalkMs=ms)
        val start = CabinPath.feet(world,rooms)
        val catch = g.loadPoint(at(Clockhouse.TENSION_END)).y
        assertTrue(g.loadPoint(world).y - catch > .010f)
        assertTrue(g.loadPoint(at(Clockhouse.RIDE_END)).y < catch)
        for (ms in 0L..Clockhouse.BOARD_START step 10) {
            val pose = CabinPath.feet(at(ms),rooms)
            assertFalse(pose.stepping)
            near(start.point,pose.point)
        }
        for (ms in Clockhouse.TENSION_END..Clockhouse.RIDE_START step 10) {
            assertEquals(catch,g.loadPoint(at(ms)).y,1e-6f)
            assertEquals(g.entry(GEAR,PRESENT),CabinPath.lift(at(ms),PRESENT),1e-6f)
        }
        for (day in Era.entries) for (ms in Clockhouse.RIDE_END..Clockhouse.STEP_OFF step 10) {
            val w = at(ms).copy(robotEra=day)
            assertFalse(CabinPath.feet(w,rooms).stepping)
            assertEquals(g.exit(GEAR,day),CabinPath.lift(w,day),1e-6f)
        }
    }

    @Test fun clockSwingIsBoundedAndTheVaultAndTheUpperSocketsStayAccessible() {
        assertEquals(h.MAX_ANGLE,g.swingAngle(0f,5f),.0001f)
        assertEquals(-h.MAX_ANGLE,g.swingAngle(4f,-8f),.0001f)
        assertTrue(h.lowY<h.highY)
        val w=machine.start(HUB)
        val frame=g.computeStageEnvelope(1f,HUB)
        val map=layout(HUB,PAST,1f)
        for (p in listOf(h.lantern,h.well,h.drain,g.vaultItemPos(HUB))) {
            assertTrue(abs(p.x)<frame.halfX && abs(p.y)<frame.halfY && abs(p.z)<frame.halfZ)
        }
        near(h.drain,PropDrop.aim(w,RelayCommand(FUTURE,Piece.APPLE,Site.DRAIN),map))
        near(h.well,PropDrop.aim(w,RelayCommand(FUTURE,Piece.JUG,Site.WELL),map))
        assertTrue(g.screenDist(h.drain,h.well)>.09f)
    }
}
