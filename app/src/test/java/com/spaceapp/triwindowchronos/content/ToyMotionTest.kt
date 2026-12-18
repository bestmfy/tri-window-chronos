package com.spaceapp.triwindowchronos.content

import com.pico.spatial.core.math.Vector3
import com.spaceapp.triwindowchronos.Era
import com.spaceapp.triwindowchronos.RelayEngine
import com.spaceapp.triwindowchronos.RelayLevel
import com.spaceapp.triwindowchronos.Site
import com.spaceapp.triwindowchronos.SoundCue
import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Test

class ToyMotionTest {
    private val g = StageGeometry

    @Test fun aDeliberatePullTowardsThePlayerClearsTheVaultUnderTheLantern() {
        val box = g.vaultItemPos(RelayLevel.HUB)
        assertTrue(g.toyTouchesVault(box, 0f, RelayLevel.HUB))
        assertFalse(g.toyTouchesVault(box,.12f,RelayLevel.HUB))
    }

    @Test fun toyShelvesStayBelowTheRouteAndClearOfNeighbours() {
        var total=0
        var hanging=0
        val all=mutableSetOf<Toy>()
        for (l in RelayLevel.entries) for (d in Era.entries) {
            val seats=g.toys(l,d)
            total+=seats.size
            all.addAll(seats.map { it.toy })
            hanging+=seats.count { it.hanging }
            for ((index,seat) in seats.withIndex()) for (focus in Era.entries) for (zoom in listOf(1f,1.26f,1.52f)) {
                val room=g.computeTargetAnim(d,focus,zoom,l)
                val pose=g.seatPose(seat,room)
                val local=g.stageToLocal(room,pose.centre)
                val half=seat.toy.height*seat.toy.scale/2
                assertEquals(seat.x,local.x,1e-5f)
                if (seat.hanging) {
                    assertEquals(g.HOOK_Y,local.y+half,1e-5f)
                    assertEquals(g.HOOK_Z,local.z,1e-5f)
                    for (angle in -38..38) {
                        val delta=g.swingOffset(seat.toy,angle.toFloat())
                        assertEquals(seat.toy.height/2,kotlin.math.hypot(delta.x,seat.toy.height/2-delta.y),1e-6f)
                    }
                } else assertEquals(g.TRAY_Y,local.y-half,1e-5f)
                assertTrue(local.z>g.lane(l)+.058f)
                assertTrue(local.y+half<g.FLOOR_Y)
                for (other in seats.drop(index+1)) assertTrue(abs(other.x-seat.x)>.138f)
                val peg=g.displayPose(seat.toy,index)
                assertEquals(pose,g.tossPose(peg,pose,1f,seat.hanging))
            }
        }
        assertEquals(24,total)
        assertEquals(8,hanging)
        assertEquals(Toy.entries.toSet(),all)
    }

    @Test fun fourMechanicalToysAndTheWaterCupHaveDistinctFeedback() {
        val special = listOf(Toy.PINWHEEL,Toy.GLOBE,Toy.BIRD,Toy.MUSIC_BOX)
        val cup = ToyMotion(Toy.CUP)
        cup.catchRain()
        assertTrue(cup.rainwater)
        assertFalse(ToyMotion(Toy.CUP).rainwater)
        for (kind in special) {
            val toy = ToyMotion(kind)
            assertEquals(kind.sound, toy.tap())
            assertEquals(1f, toy.energy)
            if (kind == Toy.PINWHEEL) {
                toy.pull(Vector3(-0.077f, 0f, 0f), 0.016f)
                assertTrue(toy.speed < 0f)
                toy.pull(Vector3(0.077f, 0f, 0f), 0.016f)
                assertTrue(toy.speed > 0f)
            }
            repeat(12) { toy.advance(0.1f, false) }
            assertTrue(toy.energy in 0.01f..0.99f)
            repeat(120) { toy.advance(0.1f, false) }
            assertEquals(0f, toy.speed)
            assertEquals(0f, toy.energy)
        }
    }

    @Test fun bellShakesButDoesNotRepeatOnPointerJitter() {
        val bell = ToyMotion(Toy.BELL)
        repeat(80) { i ->
            assertNull(bell.pull(Vector3(0.001f * (i % 2 * 2 - 1), 0f, 0f), 0.010f))
        }
        assertEquals(SoundCue.BELL, bell.pull(Vector3(0.120f, 0f, 0f), 0.060f))
        assertNull(bell.pull(Vector3(-0.120f, 0f, 0f), 0.060f))
        repeat(4) { bell.advance(0.08f, true) }
        assertEquals(SoundCue.BELL, bell.pull(Vector3(0.120f, 0f, 0f), 0.060f))
        repeat(280) { bell.advance(0.025f, false) }
        assertEquals(0f, bell.tilt, 0.01f)
        assertEquals(0f, bell.yaw, 0.01f)
        assertEquals(0f, bell.energy, 0.01f)
    }

    @Test fun lampTogglesCupSteamsAndWheelSpinsBothWaysAndSlowsToRest() {
        val lamp = ToyMotion(Toy.LAMP)
        val cup = ToyMotion(Toy.CUP)
        lamp.tap()
        assertTrue(lamp.lit)
        repeat(75) { cup.advance(0.04f, false, lamp.lit) }
        assertEquals(1f, cup.energy)
        lamp.tap()
        assertFalse(lamp.lit)
        repeat(75) { cup.advance(0.04f, false, lamp.lit) }
        assertEquals(0f, cup.energy)
        for (sign in listOf(-1f, 1f)) {
            val gear = ToyMotion(Toy.WHEEL)
            gear.pull(Vector3(0.1f * sign, 0f, 0f), 0.03f)
            assertTrue(gear.speed * sign > 0f)
            val first = gear.speed
            repeat(40) { gear.advance(0.025f, false) }
            assertTrue(abs(gear.speed) < abs(first))
            assertTrue(abs(gear.angle) > 1f)
            repeat(350) { gear.advance(0.025f, false) }
            assertEquals(0f, gear.speed)
        }
    }

    @Test fun farPinchPullsForwardAndBothPegsStayReachableAfterResizing() {
        assertEquals(1, g.shelfSlot(Vector3(0f, 0f, 0f), first = true, second = false))
        assertEquals(0, g.shelfSlot(Vector3(0f, 0f, 0f), first = false, second = true))
        for (focus in listOf(1f, 1.55f, 1.9f)) for (i in 0..1) for (kind in Toy.entries) {
            val env = g.computeStageEnvelope(focus)
            val room = g.computeTargetAnim(Era.PRESENT, Era.PRESENT, focus)
            val start = g.seatPose(ToySeat(Era.PRESENT, kind, -0.11f), room)
            val hand = g.handPoint(start.centre, Vector3(10f, 10f, -10f), env)
            assertTrue(hand.x < env.halfX && hand.y < env.halfY && hand.z > -env.halfZ)
            val ray = g.handPose(kind, start, Vector3(0.2f, 0.01f, start.centre.z))
            assertTrue(ray.centre.z > start.centre.z)
            val rest = g.displayPose(kind, i)
            assertEquals(i, g.shelfSlot(rest.centre, first = true, second = true))
            assertFalse(g.isVaultDrop(rest.centre))
            assertTrue(rest.centre.x + rest.scale * kind.width * 0.5f < env.halfX)
            assertEquals(g.SHELF_Y, rest.centre.y - rest.scale * kind.height * 0.5f, 1e-5f)
            for (j in 0..100) {
                val pose = g.tossPose(ray, rest, j * 0.01f)
                assertTrue(pose.centre.y - pose.scale * kind.height * 0.5f >= g.SHELF_Y - 1e-5f)
            }
            assertEquals(rest, g.tossPose(ray, rest, 1f))
        }
    }

    @Test fun aPureDepthGrabCanLeaveTheRoomEvenAtMaximumZoom() {
        val rooms = Era.entries.associateWith { g.computeTargetAnim(it, Era.PAST, 1.9f) }
        val toy = g.toys(RelayLevel.ORCHARD, Era.PAST).first()
        val start = g.seatPose(toy, rooms.getValue(Era.PAST))
        val hand = g.handPoint(start.centre, Vector3(0f, 0f, 0.12f), g.computeStageEnvelope(1.9f))
        assertEquals(Era.PAST, g.toyDestination(hand, rooms, 0f))
        assertNull(g.toyDestination(hand, rooms, 0.12f))
        assertEquals(g.displayScale(Toy.BELL), g.handPose(Toy.BELL, start, hand, 0.12f).scale, 1e-5f)
    }

    @Test fun decoyReleaseMatchesOnlyTheVisibleMechanism() {
        val w=RelayEngine().start(RelayLevel.GEAR)
        val room=g.computeTargetAnim(Era.PRESENT,Era.PRESENT,1.52f)
        val plate=g.localToStage(room,g.point(w,Era.PRESENT,Site.LOAD))
        assertEquals(Site.LOAD,g.mechanismAt(w,Era.PRESENT,room,plate))
        assertNull(g.mechanismAt(w,Era.FUTURE,room,plate))
        assertNull(g.mechanismAt(w,Era.PRESENT,room,g.displayPose(Toy.CUP,0).centre))
    }

    @Test fun rockerFollowsTheCurvedBaseAndComesToRest() {
        val toy = ToyMotion(Toy.ROCKER)
        toy.tap()
        val pivot = g.rockerPivot(0f)
        var amplitude = 0f
        repeat(500) {
            toy.advance(.01f,false)
            amplitude = maxOf(amplitude,abs(toy.tilt))
            val arc = g.rockerPivot(toy.tilt)
            val radius = pivot.y+Toy.ROCKER.height/2
            assertEquals(-radius*toy.tilt*0.017453293f,arc.x,1e-6f)
            assertEquals(pivot.y,arc.y,1e-6f)
        }
        assertTrue(amplitude in 10f..14f)
        assertTrue(abs(toy.tilt)<.04f)
    }

    @Test fun topSpinsInEitherDirectionAndWobblesBeforeItSettles() {
        val top = ToyMotion(Toy.TOP)
        top.tap()
        assertTrue(top.speed>0f)
        top.pull(Vector3(-.075f,0f,0f),.02f)
        assertTrue(top.speed<0f)
        var wobble = 0f
        repeat(120) {
            top.advance(.1f,false)
            wobble=maxOf(wobble,top.lean)
        }
        assertTrue(wobble in 12f..14f)
        assertEquals(0f,top.lean,1e-6f)
        assertEquals(0f,top.speed,1e-6f)
    }

    @Test fun bothOrdersOfLampAndPrismCastLightAwayFromTheOtherPeg() {
        val items = Era.entries.flatMap { g.toys(RelayLevel.LIGHT,it) }.map { it.toy }
        assertTrue(items.containsAll(listOf(Toy.LAMP,Toy.PRISM)))
        for (peg in 0..1) {
            val fan = (0..4).map { g.spectrumPoint(peg,it) }
            assertTrue(fan.zipWithNext().all { (a,b) -> b.y>a.y })
            for (tip in fan) {
                assertTrue((tip.x-g.pegX(peg))*(2*peg-1)>0f)
                assertTrue(abs(tip.x-g.SHELF_X)<.145f)
                assertTrue(tip.y in g.SHELF_Y..g.SHELF_Y+.12f)
            }
        }
    }
}
