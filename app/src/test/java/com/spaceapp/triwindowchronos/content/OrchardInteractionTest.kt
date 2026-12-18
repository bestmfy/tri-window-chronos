package com.spaceapp.triwindowchronos.content

import com.pico.spatial.core.math.Vector3
import com.spaceapp.triwindowchronos.*
import com.spaceapp.triwindowchronos.Era.*
import com.spaceapp.triwindowchronos.Piece.*
import com.spaceapp.triwindowchronos.RelayLevel.*
import com.spaceapp.triwindowchronos.Site.*
import org.junit.Assert.*
import org.junit.Test

class OrchardInteractionTest {
    private val g = StageGeometry
    private val seed = Pick(PAST, SEED)
    private val start = machine.start(ORCHARD)

    @Test fun liftingOrPullingTowardsThePlayerClearsTheRimAtEveryScale() {
        for (zoom in zooms) for (focus in Era.entries) {
            val rooms = layout(ORCHARD,focus,zoom)
            val origin = PropDrop.source(start,seed,rooms)
            val k = rooms.getValue(PAST).scale
            fun land(x: Float, y: Float, z: Float) = PropDrop.find(start,seed,rooms,
                g.dragProp(origin,Vector3(x*k,y*k,z*k),ORCHARD,zoom))
            assertNull(land(.004f,.008f,0f))
            assertNull(land(0f,0f,0f))
            for (drop in listOf(land(0f,.080f,0f), land(0f,0f,.071f), land(0f,-.139f,.040f),
                land(-.043f,.019f,0f), land(.28f,0f,0f))) {
                val destination = checkNotNull(drop)
                assertEquals(PropDrop.transplant(start),destination.command)
                assertEquals(0f,g.dist(destination.point,PropDrop.aim(start,destination.command,rooms)),1e-5f)
            }
        }
    }

    @Test fun towerUsesTheSameSproutLiftAndKeepsTheJugClearOfTheTrunk() {
        val tower = machine.start(HUB)
        for (zoom in zooms) {
            val rooms = layout(HUB,PAST,zoom)
            val origin = PropDrop.source(tower,seed,rooms)
            val k = rooms.getValue(PAST).scale
            assertNull(PropDrop.find(tower,seed,rooms,origin))
            assertNull(PropDrop.find(tower,seed,rooms,g.vaultItemPos(HUB)))
            for (delta in listOf(Vector3(0f,.08f*k,0f),Vector3(0f,0f,.08f*k))) {
                val p = g.dragProp(origin,delta,HUB,zoom)
                assertEquals(PropDrop.transplant(tower),PropDrop.find(tower,seed,rooms,p)?.command)
            }
        }
        val jug = g.point(tower,PRESENT,STAND)
        assertTrue(jug.x - (-1.417f * g.UNIT) > (.377f + .302f) * g.UNIT)
    }

    @Test fun carryTheFruitToYesterdayFirstThenRescueItFromTheBasketToday() {
        val game = ChronosSession()
        game.setStageVisible(true)
        game.loadedLevel = ORCHARD
        fun act(c: RelayCommand) = assertTrue(game.execute(c).accepted)
        act(RelayCommand(FUTURE,APPLE,VAULT))
        act(RelayCommand(PAST,APPLE,BASKET,true))
        repeat(60) { game.tick(64) }
        assertEquals(PRESENT,game.world.robotEra)
        assertTrue(game.world.planted)
        game.select(GEAR)
        assertTrue(game.hasRun(ORCHARD))
        game.select(ORCHARD)
        game.loadedLevel = ORCHARD
        assertEquals(PRESENT,game.world.robotEra)
        assertTrue(game.statusBanner.orEmpty().contains("今天"))
        act(RelayCommand(PAST,APPLE,VAULT))
        val poses = layout(ORCHARD,PRESENT,1f)
        val p = PropDrop.source(game.world,seed,poses)
        val landing = PropDrop.find(game.world,seed,poses,Vector3(p.x,p.y+.115f,p.z))
        act(checkNotNull(landing).command)
        assertFalse(game.world.planted)
        assertEquals(APPLE,game.world.vault?.id)
        assertEquals(PRESENT,game.hint?.command?.era)
        act(RelayCommand(PRESENT,APPLE,BASKET,true))
        repeat(120) { game.tick(64) }
        assertTrue(game.world.won)
        assertTrue(ORCHARD in game.collectedRooms)
        game.setFocus(FUTURE)
        game.showPanel(UtilityPanel.RESTART)
        game.restartRoom()
        assertEquals(1f,game.focusZoomMultiplier,1e-6f)
        assertEquals(start,game.world)
        assertFalse(game.canUndo)
        assertTrue(ORCHARD in game.collectedRooms)
        assertTrue(ORCHARD in game.bestTimesMs)
    }

    @Test fun aLostFruitHasAVisibleReversibleRecovery() {
        val bare = start.applyCommand(PropDrop.transplant(start))
        assertTrue(bare.rooms.none { it.fruit.exists })
        assertTrue(bare.guideLine(false).contains("种回"))
        assertEquals(POT,PropDrop.transplant(bare).target)
        val restored = bare.applyCommand(PropDrop.transplant(bare))
        assertEquals(start,restored.copy(lastSound=null))
        restored.finish()
    }

    @Test fun pickerPausesTheClockAndAlwaysClosesOnSelectionIncludingTheCurrentRoom() {
        val game = ChronosSession().apply {
            setStageVisible(true)
            loadedLevel = ORCHARD
        }
        game.execute(RelayCommand(FUTURE,APPLE,VAULT))
        game.tick(60)
        val before = game.world
        game.showPanel(UtilityPanel.LEVELS)
        repeat(20) { game.tick(64) }
        assertEquals(60L,game.elapsedMs)
        game.select(ORCHARD)
        assertFalse(game.inputPaused)
        assertEquals(before,game.world)
        game.tick(60)
        assertEquals(120L,game.elapsedMs)
        game.showPanel(UtilityPanel.LEVELS)
        game.select(GEAR)
        assertFalse(game.inputPaused)
        assertEquals(GEAR,game.world.level)
        game.showPanel(UtilityPanel.LEVELS)
        game.select(ORCHARD)
        assertFalse(game.inputPaused)
        // Restore the puzzle and timer without replaying the vault sound on re-entry.
        assertEquals(before.copy(lastSound=null),game.world)
        assertEquals(120L,game.elapsedMs)
    }

    @Test fun restartDoesNotPassThroughTheConfirmationOrResumeAQueuedAction() {
        val game = ChronosSession()
        game.loadedLevel = ORCHARD
        game.setStageVisible(true)
        game.execute(RelayCommand(FUTURE,APPLE,VAULT))
        game.execute(RelayCommand(PAST,APPLE,BASKET,true))
        game.tick(60L)
        game.execute(RelayCommand(PAST,APPLE,VAULT))
        assertNotNull(game.queued)
        game.setFocus(FUTURE)
        val run = game.world
        for (panel in UtilityPanel.entries.filter { it != UtilityPanel.NONE }) {
            game.showPanel(panel)
            assertTrue(game.inputPaused)
            repeat(90) { game.tick(64) }
            assertEquals(run,game.world)
        }
        game.showPanel(UtilityPanel.NONE)
        assertEquals(run,game.world)
        assertNotNull(game.queued)
        game.showPanel(UtilityPanel.RESTART)
        game.restartRoom()
        assertNull(game.queued)
        assertFalse(game.inputPaused)
        assertEquals(0L,game.elapsedMs)
        assertEquals(PAST,game.activeEra)
        assertEquals(start,game.world)
    }
}
