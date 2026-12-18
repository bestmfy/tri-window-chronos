package com.spaceapp.triwindowchronos.content

import com.pico.spatial.core.math.Vector3
import com.spaceapp.triwindowchronos.*
import com.spaceapp.triwindowchronos.Era.*
import com.spaceapp.triwindowchronos.Piece.*
import com.spaceapp.triwindowchronos.RelayLevel.*
import com.spaceapp.triwindowchronos.Site.*
import org.junit.Assert.*
import org.junit.Test

class WorkbenchTest {
    private val g = StageGeometry
    private val bench = Workbench()

    private fun park(w: RelayWorld, p: Pick, i: Int): RelayWorld {
        val move = checkNotNull(bench.plan(w,p,i))
        val result = move.command?.let(w::applyCommand) ?: w
        bench.place(result,move)
        assertEquals(move.local,bench.occupant(move.slot))
        return result
    }

    @Test fun aLiftedSeedRemainsOnTheTrayAcrossFramesAndLeavesWhenReplanted() {
        val seed = Pick(PAST,SEED)
        val boxed = machine.start(ORCHARD).act(FUTURE,APPLE,VAULT)
        val bare = park(boxed,seed,1)
        val fed = bare.act(PAST,APPLE,BASKET,true)
        for (w in listOf(bare,bare.copy(lastSound=null),fed,fed.cross())) {
            bench.reconcile(w)
            assertEquals(1,bench.slot(seed))
            assertEquals(seed,bench.occupant(1))
            assertFalse(w.planted)
        }
        val planted = fed.cross().applyCommand(PropDrop.transplant(fed))
        bench.reconcile(planted)
        assertTrue(planted.planted)
        assertNull(bench.occupant(1))
        planted.finish()
    }

    @Test fun theRightTrayIsNotASecondTimeVault() {
        val seed = Pick(PAST,SEED)
        val fruit = Pick(FUTURE,APPLE)
        var w = park(machine.start(ORCHARD),fruit,1)
        assertEquals(SHELF,w[FUTURE].fruit.site)
        assertNull(w.vault)
        assertFalse(w[PAST].fruit.exists)
        assertNull(PropDrop.command(fruit, Seat(PAST,BASKET)))
        bench.reconcile(w.copy(lastSound=null))
        assertEquals(1,bench.slot(fruit))
        w = park(w,seed,0)
        assertFalse(w.planted)
        assertNull(bench.slot(fruit))
        assertTrue(w.rooms.none { it.fruit.exists })
        assertTrue(w.guideLine(true).contains("种回"))
        w.finish()
    }

    @Test fun takingAWeightOrGearOffTheMachineDisengagesTheMechanism() {
        val gear = Pick(PRESENT,COG)
        val jug = Pick(PRESENT,JUG)
        val cold = machine.start(GEAR)
        val melted = cold.act(PRESENT,COG,VAULT).act(PAST,COG,FIRE,true).act(PAST,COG,AXLE)
        val geared = melted.act(PAST,WHEEL).cross()
        val loaded = geared.act(PAST,JUG,VAULT).act(PRESENT,JUG,LOAD,true)
        assertFalse(loaded.isDayOpen(PRESENT))
        val unhooked = park(loaded,gear,1)
        assertEquals(RACK,unhooked[PRESENT].cog.site)
        assertEquals(AXLE,unhooked[PAST].cog.site)
        assertTrue(unhooked.isDayOpen(PRESENT))
        val unloaded = park(unhooked,jug,1)
        assertEquals(0,bench.slot(jug))
        assertEquals(1,bench.slot(gear))
        assertTrue(unloaded[PRESENT].jug.wet)
        assertFalse(unloaded.isDayOpen(PRESENT))
        assertNull(bench.plan(unloaded,Pick(PAST,COG),1))
        assertTrue(bench.isReturn(RelayCommand(PRESENT,COG,RACK)))
        assertFalse(bench.isReturn(RelayCommand(PRESENT,COG,AXLE)))
        assertFalse(bench.isReturn(RelayCommand(PAST,COG,RACK)))
        // Rewriting yesterday with an absent cog cannot leave a second one on the tray.
        val rewritten = unloaded.act(PAST,COG,VAULT)
        bench.reconcile(rewritten)
        assertNull(bench.slot(gear))
        assertEquals(0,bench.slot(jug))
        assertFalse(rewritten[PRESENT].cog.exists)
        rewritten.finish()
    }

    @Test fun aBoxToShelfMoveReturnsToTheSourceDayAndNeverClones() {
        val w = machine.start(GEAR).act(PRESENT,COG,VAULT)
        val offered = checkNotNull(bench.plan(w,Pick(null,COG),0) { it==0 })
        assertEquals(1,offered.slot)
        assertEquals(RelayCommand(PRESENT,COG,RACK,true),offered.command)
        val placed = park(w,Pick(null,COG),0)
        assertNull(placed.vault)
        assertTrue(placed[PRESENT].cog.frozen)
        assertFalse(placed[PAST].cog.exists)
        assertEquals(0,bench.slot(Pick(PRESENT,COG)))
        val moved = park(placed,Pick(PRESENT,COG),1)
        assertNull(bench.occupant(0))
        assertSame(placed,moved)
        assertNull(bench.plan(moved.copy(robotWalkMs=1),Pick(PRESENT,COG),1))
        assertNull(bench.plan(machine.start(HUB),Pick(FUTURE,COG),1))
        bench.clear()
        assertNull(bench.occupant(1))
    }

    @Test fun hintMountsTheParkedMirrorBeforeAskingForATurn() {
        val start = machine.start(LIGHT)
        val wrongAngle = if (start[PAST].brass.slash) start else start.act(PAST,BRASS,SPIN)
        val parked = park(wrongAngle,Pick(PAST,BRASS),0)
        val first = checkNotNull(machine.hint(parked)).command
        assertEquals(RelayCommand(PAST,BRASS,M),first)
        val mounted = parked.applyCommand(first)
        bench.reconcile(mounted)
        assertNull(bench.occupant(0))
        val second = checkNotNull(machine.hint(mounted)).command
        assertEquals(RelayCommand(PAST,BRASS,SPIN),second)
        assertTrue(mounted.applyCommand(second).isDayOpen(PAST))
    }

    @Test fun mirrorsOnTheTrayCannotReflectOrDisplaceAnOccupiedMirrorBackIntoTheWrongStand() {
        val w = machine.start(LIGHT).act(PAST,BRASS,M).act(PAST,BRASS,SPIN)
        val parked = park(w,Pick(PAST,BRASS),0)
        assertFalse(Sunlight.trace(parked,PAST).lit)
        assertEquals(GOLD_REST,parked[FUTURE].brass.site)
        val swap = RelayCommand(FUTURE,BRASS,parked[FUTURE].glass.site)
        assertFalse(machine.execute(parked,swap).accepted)
        val off = park(parked,Pick(FUTURE,GLASS),0)
        assertEquals(BLUE_REST,off[FUTURE].glass.site)
        assertEquals(GOLD_REST,off[FUTURE].brass.site)
        off.finish(verify=RelayWorld::assertSoundBoard)
    }

    @Test fun parkedGripsHaveBothRayAndHandRoutesBackToRealTargets() {
        for (l in RelayLevel.mainRooms) machine.start(l).finish { w ->
            if (w.won || w.onMove) return@finish
            for (d in Era.entries) for (id in SeasonMechanisms.controls(l,d)) {
                if (!SeasonMechanisms.visible(w,d,id) || id.switch) continue
                bench.clear()
                val pick = Pick(d,id)
                val set = park(w,pick,0)
                bench.reconcile(set.copy(lastSound=null))
                assertEquals(0,bench.slot(pick))
                val origin = g.trayPoint(0,id)
                val layout = layout(l,PRESENT,1.26f)
                val start = PropDrop.source(w,pick,layout)
                assertEquals(0,g.trayTarget(origin,start))
                assertEquals(0,g.trayTarget(Vector3(origin.x,origin.y,start.z),start))
                assertNull(g.trayTarget(origin,origin,0))
                val destinations = SeasonMechanisms.sites(l,d,id) + if (id.portable) listOf(VAULT) else emptyList()
                for (site in destinations) {
                    val c = RelayCommand(d,id,site)
                    if (!bench.isReturn(c) && !machine.execute(set,c).accepted) continue
                    val p = PropDrop.aim(set,c,layout)
                    for (z in listOf(origin.z,p.z)) {
                        assertEquals("$l $c",c,PropDrop.find(set,pick,layout,Vector3(p.x,p.y,z),0)?.command)
                    }
                }
            }
        }
    }

    @Test fun theTowerHasATrayBesideTheLiftButItsFixedPartsCannotLeave() {
        val w = machine.start(HUB)
        val rooms = layout(HUB,PAST,1f)
        assertNull(bench.plan(w,Pick(FUTURE,GLASS),0))
        assertNull(bench.plan(w,Pick(FUTURE,COG),0))
        val parked = park(w,Pick(FUTURE,APPLE),0)
        val jug = park(parked,Pick(PRESENT,JUG),0)
        assertEquals(Pick(PRESENT,JUG),bench.occupant(1))
        assertEquals(Pick(FUTURE,APPLE),bench.occupant(0))
        for (i in 0..1) {
            val p = checkNotNull(bench.occupant(i))
            val physical = g.trayPoint(i,p.id,HUB)
            val original = PropDrop.source(w,p,rooms)
            assertEquals(i,g.trayTarget(physical,original,level=HUB))
            val box = g.vaultItemPos(HUB)
            assertEquals(VAULT,PropDrop.find(jug,p,rooms,box,i)?.command?.target)
            assertTrue(physical.x > .4f && physical.y < ClockhousePath.lowY-.04f)
        }
        jug.finish(verify=RelayWorld::assertSoundBoard)
        for (l in RelayLevel.entries) {
            val e=g.computeStageEnvelope(1f,l)
            val p=g.trayOrigin(l)
            val k=g.trayScale(l)
            assertTrue(p.x+.15f*k < e.halfX)
            assertTrue(p.z+.08f*k < e.halfZ)
            assertTrue(p.y-.03f*k > -e.halfY)
            machine.start(l).finish { state ->
                if (!state.won) for (c in SeasonMechanisms.commands(state)) {
                    if (c.id.switch || c.target==SPIN || !machine.execute(state,c).accepted) continue
                    for (focus in Era.entries) for (zoom in listOf(1f,1.26f,1.52f)) {
                        val poses=layout(l,focus,zoom)
                        val a=PropDrop.source(state,Pick(c.source,c.id),poses)
                        val b=PropDrop.aim(state,c,poses)
                        check(g.trayTarget(b,a,level=l)==null) { "$l $c mistaken for tray at $b" }
                    }
                }
            }
        }
    }

    @Test fun theSnowWindowAcceptsAToyWithoutHidingTheLeverOrCup() {
        val w=machine.start(SNOW)
        for (d in Era.entries) for (zoom in zooms) {
            val rooms=layout(SNOW,d,zoom)
            val room=rooms.getValue(d)
            for (seat in g.toys(SNOW,if (d==PAST) FUTURE else PAST)) {
                val p=g.localToStage(room,Vector3(0f,.13f,.06f))
                val spot=checkNotNull(g.toyRest(w,seat,d,room,p,g.toys(SNOW,d)))
                assertTrue(spot.window)
                val pose=g.restingPose(w,spot,room)
                val local=g.stageToLocal(room,pose.centre)
                assertEquals(g.windowY,local.y-seat.toy.height*pose.scale/room.scale*.5f,.0001f)
                for (id in listOf(JUG,BOARD)) {
                    val here=PropDrop.source(w,Pick(d,id),rooms)
                    assertTrue(g.screenDist(here,pose.centre) > .058f*room.scale)
                }
                assertNull(g.toyRest(w,seat,d,room,p,g.toys(SNOW,d)+spot))
            }
        }
    }

    @Test fun aBellCanStandAtDifferentPointsInAnotherHouseAndSitInsideItsBasket() {
        val w = machine.start(ORCHARD)
        val home = g.toys(ORCHARD,FUTURE).last()
        for (zoom in zooms) for (focus in Era.entries) {
            val rooms = layout(ORCHARD,focus,zoom)
            val m = rooms.getValue(PRESENT)
            val start = g.seatPose(home,rooms.getValue(FUTURE)).centre
            fun place(p: Vector3, others: List<ToySeat> = emptyList()): ToySeat {
                val hand = g.localToStage(m,p)
                assertEquals(PRESENT,g.toyDropRoom(hand,rooms,.092f,start))
                return checkNotNull(g.toyRest(w,home,PRESENT,m,hand,others))
            }
            val left = place(Vector3(-.023f,g.TRAY_Y+.033f,g.TRAY_Z))
            val right = place(Vector3(.035f,g.TRAY_Y+.033f,g.TRAY_Z))
            assertEquals(-.023f,left.x,.00001f)
            assertEquals(.035f,right.x,.00001f)
            val neighbour = place(Vector3(left.x,g.TRAY_Y,g.TRAY_Z),listOf(left))
            assertTrue(kotlin.math.abs(neighbour.x-left.x) > home.toy.width*home.toy.scale)
            val basket = place(g.point(w,PRESENT,BASKET))
            assertEquals(BASKET,basket.bowl)
            val inside = g.restingPose(w,basket,m)
            assertTrue(g.dist(inside.centre,g.localToStage(m,g.point(w,PRESENT,BASKET))) < .013f)
            assertFalse(w.isDayOpen(PRESENT))
            assertNull(place(g.point(w,PRESENT,BASKET),listOf(basket)).bowl)
            val weighted = w.act(FUTURE,APPLE,VAULT).act(PAST,APPLE,BASKET,true)
            assertFalse(g.bowlFree(weighted,PRESENT,BASKET))
        }
    }
}
