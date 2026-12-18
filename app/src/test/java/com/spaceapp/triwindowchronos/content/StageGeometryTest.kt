package com.spaceapp.triwindowchronos.content

import com.pico.spatial.core.math.Vector3
import com.spaceapp.triwindowchronos.*
import com.spaceapp.triwindowchronos.Era.*
import com.spaceapp.triwindowchronos.RelayLevel.*
import com.spaceapp.triwindowchronos.Site.*
import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Test

internal val zooms = listOf(1f,1.13f,1.26f,1.4f,1.52f)
internal fun layout(l:RelayLevel, focus:Era, zoom:Float) =
    Era.entries.associateWith { StageGeometry.computeTargetAnim(it,focus,zoom,l) }

class StageGeometryTest {
    private val g = StageGeometry

    @Test fun localCoordinatesAreInvertibleAcrossFocusShelfAndRoof() {
        for (level in RelayLevel.entries) for (day in Era.entries) for (focus in Era.entries) for (zoom in zooms) {
            val a = g.computeTargetAnim(day,focus,zoom,level)
            for (yaw in listOf(a.yaw,-37f,90f)) {
                val pose = a.copy(yaw=yaw)
                for (p in listOf(g.pt(0f,0f,0f),g.pt(1.94f,4.31f,.73f),g.pt(-.61f,.9f,-.84f))) {
                    assertTrue(g.dist(p,g.stageToLocal(pose,g.localToStage(pose,p))) < .000001f)
                }
            }
        }
    }

    @Test fun changingFocusKeepsRoofsApartAndTheVaultOffThePath() {
        for (l in RelayLevel.mainRooms) for (focus in Era.entries) for (zoom in zooms) {
            val map = layout(l,focus,zoom)
            assertEquals(zoom,map.getValue(focus).scale,.00001f)
            val e = g.computeStageEnvelope(zoom,l)
            for (d in Era.entries) {
                val a = map.getValue(d)
                val edge = 2.083f*g.UNIT*a.scale
                assertTrue(abs(a.x)+edge<e.halfX)
                d.next?.let { n ->
                    val b = map.getValue(n)
                    assertTrue(a.x+edge+.019f < b.x-2.083f*g.UNIT*b.scale)
                }
                for (p in listOf(CabinPath.lip(l,d,a,true),CabinPath.lip(l,d,a,false))) {
                    assertFalse(g.isVaultDrop(p,l))
                    assertTrue(p.y>g.vaultItemPos(l).y+.05f)
                }
            }
        }
    }

    @Test fun measuredFitIsUniformRespectsRequestedScaleAndDoesNotRatchet() {
        val e = StageEnvelope(.55f,.31f,.25f)
        fun scale(s:Float) = g.fitScale(1.4f,s,e,Vector3(-.61f*s,-.33f*s,-.14f*s),Vector3(.44f*s,.35f*s,.29f*s))
        val expected = 1.4f*.25f/.29f
        assertEquals(expected,scale(.8f),.00001f)
        assertEquals(expected,scale(scale(1.2f)),.00001f)
        assertEquals(1f,g.fitScale(1f,.82f,e,Vector3(-.1f),Vector3(.1f)),.00001f)
        assertEquals(1f,g.fitScale(1f,.82f,e,Vector3(0f),Vector3(0f)),.00001f)
        assertTrue(g.clearForHud(HUB,1f)<g.clearForHud(LIGHT,1f))
    }

    @Test fun theFourTowerRoomsMatchTheUnfocusedRowAcrossTheSizeSlider() {
        for (unit in listOf(.00065f,.0008f,.0009f)) for (step in 75..118) {
            val size = step / 100f
            val a = g.rowVolume
            val b = g.towerVolume
            fun scaled(l:RelayLevel, v:StageGeometry.VolumeDp) =
                g.stageScale(l,1f,size,v.width.toFloat(),v.height.toFloat(),unit)
            val expected = scaled(ORCHARD,a)
            for (level in RelayLevel.mainRooms) assertEquals(expected,scaled(level,a),.00001f)
            val tower = scaled(HUB,b)
            for (d in Era.entries) assertEquals(expected,tower * ClockhousePath.room(d).scale,.00001f)
            assertEquals(expected,tower * ClockhousePath.SCALE,.00001f)
            val e = g.displayEnvelope(1f,HUB)
            assertTrue(tower*e.halfX < b.width*unit/2f)
            assertTrue(tower*e.halfY < b.height*unit/2f)
            assertTrue(tower*e.halfZ < b.viewportDepth*unit/2f)
        }
    }

    @Test fun looseTowerGearCanRestOnTheFloorClearOfTheLiftWalk() {
        val w = RelayEngine().start(HUB)
        val rack = g.point(w,PRESENT,RACK)
        assertEquals(g.FLOOR_Y, rack.y - .345f*g.UNIT, .00001f)
        assertTrue(rack.z < g.LANE - .035f)
        assertTrue(rack.x in 0f..(.96f*g.UNIT))
        for (site in listOf(AXLE,LOAD,STAND))
            assertTrue(g.dist(rack,g.point(w,PRESENT,site)) > g.snapRadius(Piece.COG,RACK))
        assertEquals(g.pt(-.367f,.967f,1.851f),g.point(w,FUTURE,RACK))
        val gear = RelayEngine().start(GEAR)
        assertEquals(g.pt(1.088f,4.434f,.861f),g.point(gear,PRESENT,RACK))
    }

    @Test fun pinchAndFlickAreDifferentFromAnAcceptedSnap() {
        assertTrue(g.quickRelease(.006f,600,false))
        assertTrue(g.quickRelease(.0135f,200,false))
        assertFalse(g.quickRelease(.0135f,200,true))
        assertFalse(g.quickRelease(.015f,210,false))
        assertFalse(g.quickRelease(.009f,550,false))
        assertTrue(g.canFlick(Piece.WHEEL,.08f))
        assertFalse(g.canFlick(Piece.WHEEL,.14f))
        assertFalse(g.canFlick(Piece.APPLE,.02f))
        assertFalse(g.canFlick(null,.026f))
    }

    @Test fun galleryDragRespectsRayDepthRejectsNeighbouringCellsAndSupportsAllScales() {
        for (l in RelayLevel.mainRooms) {
            val tray = g.galleryTray(l)
            val slot = g.gallerySlot(l)
            assertFalse(g.fitsGallerySlot(tray,slot))
            for (scale in listOf(.35f,.86f,1.23f)) {
                val delta = Vector3((slot.x-tray.x)*scale/1.4f,(slot.y-tray.y)*scale/1.4f,0f)
                val p = g.dragMiniature(tray,delta,scale)
                assertTrue(g.fitsGallerySlot(p,slot))
                assertEquals(tray.z,p.z,.001f)
                for (other in RelayLevel.mainRooms-l) assertFalse(g.fitsGallerySlot(p,g.gallerySlot(other)))
            }
        }
        assertEquals(g.gallerySlot(ORCHARD).x,g.gallerySlot(LIGHT).x,.0001f)
        assertEquals(g.gallerySlot(SNOW).x,g.gallerySlot(GEAR).x,.0001f)
        assertTrue(g.gallerySlot(ORCHARD).y<g.gallerySlot(LIGHT).y)
        assertTrue(g.gallerySlot(SNOW).y<g.gallerySlot(GEAR).y)
    }

    @Test fun branchCatchesTheRisingDoorUntilTheSaplingIsGone() {
        val w = machine.start(ORCHARD).act(FUTURE,Piece.APPLE,VAULT).act(PAST,Piece.APPLE,BASKET,true)
        val clear = machine.start(ORCHARD).act(FUTURE,Piece.APPLE,VAULT).act(PAST,Piece.SEED,DISH)
            .act(PAST,Piece.APPLE,BASKET,true)
        for (day in listOf(PRESENT,FUTURE)) {
            assertTrue(g.shutterTravel(w,day) in .01f.. .28f)
            assertTrue(g.shutterTravel(clear,day)>1f)
            assertTrue(g.point(clear,day,BASKET).y<g.point(w,day,BASKET).y)
        }
    }

    @Test fun aJammedWinchTakesStrainButDoesNotMoveThroughTheBranch() {
        val wet = machine.start(HUB).act(PAST,Piece.TROUGH).act(PRESENT,Piece.JUG,LOAD)
        assertTrue(g.counterStroke(wet) in .015f.. .1f)
        assertTrue(g.loadPoint(wet).y < g.loadPoint(machine.start(HUB)).y)
    }
}
