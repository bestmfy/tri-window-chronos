package com.spaceapp.triwindowchronos.content

import com.pico.spatial.core.math.Vector3
import com.spaceapp.triwindowchronos.*
import com.spaceapp.triwindowchronos.Era.*
import com.spaceapp.triwindowchronos.Piece.*
import com.spaceapp.triwindowchronos.RelayLevel.*
import com.spaceapp.triwindowchronos.Site.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

internal fun verifyDrag(engine:RelayEngine,w:RelayWorld,command:RelayCommand,zoom:Float=1.52f) {
    check(engine.execute(w,command).accepted)
    if (command.id.switch || command.target==SPIN) return
    val g=StageGeometry
    val pick=Pick(command.source,command.id)
    for (focus in Era.entries) {
        val poses=layout(w.level,focus,zoom)
        val a=PropDrop.source(w,pick,poses)
        val b=PropDrop.aim(w,command,poses)
        for (translateZ in listOf(true,false)) {
            val v=Vector3(b.x-a.x,b.y-a.y,if (translateZ) b.z-a.z else 0f)
            val hand=g.dragProp(a,v,w.level,zoom)
            val landing=PropDrop.find(w,pick,poses,hand)
            check(landing?.command==command) {
                "${w.level} $command focus=$focus zoom=$zoom depth=$translateZ $a => $b clamped $hand chose $landing"
            }
        }
        val target=Seat(if (command.stores) PAST else command.era,command.target)
        check(PropDrop.command(pick,target)==command)
    }
}

class PropDropTest {
    private val g=StageGeometry

    @Test fun allAvailableChoicesOnTheWayHomeAreReachableByRayAndHandAtEveryZoom() {
        for (l in RelayLevel.entries) machine.start(l).finish { w ->
            if (!w.won) for (c in SeasonMechanisms.commands(w)) {
                if (!machine.execute(w,c).accepted) continue
                for (zoom in zooms) verifyDrag(machine,w,c,zoom)
            }
        }
    }

    @Test fun colouredGripsAndPlaythingsDoNotStealEachOthersCentres() {
        for (l in RelayLevel.entries) machine.start(l).finish { w ->
            if (!w.won) for (focus in Era.entries) for (zoom in zooms) {
                val poses=layout(l,focus,zoom)
                val visible = buildList {
                    for (day in Era.entries) for (id in SeasonMechanisms.controls(l,day)) {
                        if (SeasonMechanisms.visible(w,day,id)) add(Pick(day,id))
                    }
                    w.vault?.let { add(Pick(null,it.id)) }
                }
                for (p in visible) {
                    val point=PropDrop.source(w,p,poses)
                    val size = g.hitSize(p.id)
                    val scale = p.day?.let { poses.getValue(it).scale } ?: 1.21f
                    fun clear(other:String, q:Vector3) {
                        val dx=abs(q.x-point.x)
                        val dy=abs(q.y-point.y)
                        check(dx>size.x*.5f*scale || dy>size.y*.5f*scale) {
                            "$l $p focus=$focus z=$zoom also takes $other at $dx, $dy in $w"
                        }
                    }
                    for (q in visible-p) clear(q.toString(),PropDrop.source(w,q,poses))
                    for (day in Era.entries) for (t in g.toys(l,day)) {
                        val pose=g.seatPose(t,poses.getValue(day))
                        clear(t.toString(),pose.centre)
                        val toy=g.toyHitSize(t.toy)
                        check(abs(point.x-pose.centre.x)>toy.x*pose.scale*.5f ||
                            abs(point.y-pose.centre.y)>toy.y*pose.scale*.5f) { "$l $p behind $t focus=$focus z=$zoom" }
                    }
                }
            }
        }
    }

    @Test fun hoveringWithoutMovingMustNotAlreadyBeASuccessfulDrop() {
        for (l in RelayLevel.entries) machine.start(l).finish { w ->
            if (!w.won) for (focus in Era.entries) for (zoom in listOf(1f,1.52f)) {
                val poses=layout(l,focus,zoom)
                for (d in Era.entries) for (id in SeasonMechanisms.controls(l,d)) {
                    if (!SeasonMechanisms.visible(w,d,id) || id.switch) continue
                    val p=Pick(d,id)
                    val hand=PropDrop.source(w,p,poses)
                    val c=PropDrop.find(w,p,poses,hand)?.command ?: continue
                    assertFalse("$l $d $id resting auto drop $c",machine.execute(w,c).accepted)
                }
            }
        }
    }

    @Test fun anEmptySpaceOrAnotherRoomNeverMovesAnUnboxedObject() {
        val w=machine.start(ORCHARD)
        val picked=Pick(FUTURE,APPLE)
        val poses=layout(ORCHARD,PRESENT,1.26f)
        val yesterday=Seat(PAST,BASKET)
        assertNull(PropDrop.command(picked,yesterday))
        val wrong=PropDrop.aim(w,RelayCommand(PAST,APPLE,BASKET),poses)
        assertNull(PropDrop.find(w,picked,poses,wrong))
        val boxed=w.act(FUTURE,APPLE,VAULT)
        val loose=Pick(null,APPLE)
        assertNull(PropDrop.find(boxed,loose,poses,Vector3(-.01f,-.24f,.28f)))
        assertNull(PropDrop.command(loose,Seat(PAST,VAULT)))
        assertEquals(RelayCommand(PAST,APPLE,BASKET,true),PropDrop.command(loose,yesterday))
        assertNull(PropDrop.find(w,Pick(PAST,SEED),poses,g.vaultItemPos(ORCHARD)))
    }

    @Test fun anIntentionalDepthMissDoesNotSnapButAFarPinchWorks() {
        val w=machine.start(GEAR)
        val rooms=layout(GEAR,PAST,1f)
        val p=Pick(PRESENT,COG)
        val b=g.vaultItemPos(GEAR)
        val here=PropDrop.source(w,p,rooms)
        val ray=Vector3(b.x,b.y,here.z)
        assertEquals(VAULT,PropDrop.find(w,p,rooms,ray)?.command?.target)
        assertNull(PropDrop.find(w,p,rooms,Vector3(b.x,b.y,-.212f)))
        assertNull(PropDrop.find(w,Pick(PAST,WHEEL),rooms,b))
    }

    @Test fun validMirrorSnapOverridesAQuickPinchOnAShrunkenSideRoom() {
        val w=machine.start(LIGHT)
        val rooms=layout(LIGHT,PRESENT,1.52f)
        val p=Pick(PAST,BRASS)
        val a=PropDrop.source(w,p,rooms)
        val b=PropDrop.aim(w,RelayCommand(PAST,BRASS,W),rooms)
        val hand=g.lerp(a,b,.28f)
        val r=PropDrop.find(w,p,rooms,hand)
        assertEquals(W,r?.command?.target)
        assertTrue(g.isQuickTap(g.dist(a,hand),160))
        assertFalse(g.quickRelease(g.dist(a,hand),160,r!=null))
    }
}
