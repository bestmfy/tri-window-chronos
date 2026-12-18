package com.spaceapp.triwindowchronos.content

import com.spaceapp.triwindowchronos.*
import com.spaceapp.triwindowchronos.Era.*
import com.spaceapp.triwindowchronos.Piece.*
import com.spaceapp.triwindowchronos.RelayLevel.*
import com.spaceapp.triwindowchronos.Site.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class OrchardOpeningTest {
    private val motion = OpeningMotion
    private val g = StageGeometry

    private fun ready(store:ProgressStore) = ChronosSession().apply {
        attachStore(store)
        loadedLevel=world.level
        setStageVisible(true)
    }

    @Test fun autoplayWaitsForSceneAndSightAndDoesNotSpendPlayTimeOrTakeTheFirstTurn() {
        val store = InMemoryProgressStore(ProgressSnapshot(audioMuted=true))
        val session = ChronosSession().apply { attachStore(store); setStageVisible(true) }
        val board = session.world
        val command = checkNotNull(session.hint).command
        repeat(8) { session.tick(64) }
        assertEquals(0L,session.openingMs)
        assertEquals(Opening.DAYS,session.opening)
        session.loadedLevel=ORCHARD
        val played = mutableSetOf<Opening>()
        while (session.opening!=null && session.openingMs<Opening.END_MS) {
            val beat = checkNotNull(session.opening)
            if (played.add(beat)) {
                val here = session.openingMs
                session.setStageVisible(false)
                repeat(10) { session.tick(64) }
                session.setStageVisible(true)
                assertEquals(here,session.openingMs)
                assertFalse(session.execute(command).accepted)
                assertFalse(session.canUndo)
                assertFalse(store.load().openingSeen)
            }
            val before = session.openingMs
            session.tick(47)
            assertTrue(session.opening==null || session.openingMs>before)
        }
        assertEquals(Opening.entries.toList(),played.toList())
        assertTrue(store.load().openingSeen)
        assertFalse(session.controlsSeen)
        assertSame(board,session.world)
        assertNull(session.world.vault)
        assertEquals(0L,session.elapsedMs)
        assertTrue(session.execute(command).accepted)
        session.tick(51)
        assertTrue(session.canUndo)
        assertTrue(session.controlsSeen)
        assertEquals(51L,session.elapsedMs)
    }

    @Test fun skipAndCompletePersistButAnInterruptedOpeningIsNotMarkedAsSeen() {
        for (beat in Opening.entries) {
            val store = InMemoryProgressStore(ProgressSnapshot(audioMuted=true))
            val game = ready(store)
            repeat((beat.atMs/64).toInt()+1) { game.tick(64) }
            assertEquals(beat,game.opening)
            assertEquals(Opening.DAYS,ready(store).opening)
            game.finishOpening()
            assertNull(game.opening)
            assertEquals(RelayEngine().start(ORCHARD),game.world)
            assertEquals(0L,game.elapsedMs)
            assertFalse(game.controlsSeen)
            val saved = ProgressCodec.decode(ProgressCodec.encode(store.load()))
            assertTrue(saved.openingSeen)
            val next = ready(InMemoryProgressStore(saved))
            assertNull(next.opening)
            next.restartRoom()
            assertNull(next.opening)
            next.resetAllProgress()
            assertEquals(Opening.DAYS,next.opening)
        }
    }

    @Test fun replayWithAnOccupiedBoxPreservesUndoFocusPreferencesAndTheBoard() {
        val store = InMemoryProgressStore(ProgressSnapshot(audioMuted=true,guideVisible=false,openingSeen=true))
        val game = ready(store)
        assertTrue(game.execute(RelayCommand(FUTURE,APPLE,VAULT)).accepted)
        game.setFocus(FUTURE)
        game.tick(60L)
        val original = game.world
        val saved = store.load()
        for (skip in listOf(true,false)) {
            game.showPanel(UtilityPanel.SETTINGS)
            game.replayOpening()
            assertEquals(UtilityPanel.NONE,game.panel)
            repeat(170) { game.tick(64L) }
            assertEquals(Opening.KEEP,game.opening)
            if (skip) game.finishOpening() else while (game.opening!=null) game.tick(64L)
            assertSame(original,game.world)
            assertEquals(60L,game.elapsedMs)
            assertEquals(FUTURE,game.activeEra)
            assertEquals(1.26f,game.focusZoomMultiplier,.0001f)
            assertEquals(saved,store.load())
            assertTrue(game.canUndo)
        }
        game.undo()
        assertNull(game.world.vault)
    }

    @Test fun returningPlayersKeepTheirLevelAndOnlyANewOrchardAutoplays() {
        val old = ProgressCodec.decode("level=0\ncontrols=true")
        assertNull(ready(InMemoryProgressStore(old)).opening)
        assertNull(ready(InMemoryProgressStore(ProgressSnapshot(collected=setOf(ORCHARD)))).opening)
        for (level in listOf(SNOW,GEAR,LIGHT,HUB)) {
            val rooms = RelayLevel.mainRooms.toSet()
            val game = ready(InMemoryProgressStore(ProgressSnapshot(rooms,rooms,level)))
            assertEquals(level,game.world.level)
            game.replayOpening()
            assertNull(game.opening)
        }
    }

    @Test fun theDemonstratedLandingIsLegalAndDoesNotOpenTheGate() {
        val engine = RelayEngine()
        val start = engine.start(ORCHARD)
        val stored = engine.execute(start,RelayCommand(FUTURE,APPLE,VAULT))
        assertTrue(stored.accepted)
        val take = RelayCommand(PAST,APPLE,SHELF,unbox=true)
        val result = engine.execute(stored.world,take)
        assertTrue(result.accepted)
        assertFalse(result.world.isDayOpen(PAST))
        val rooms = layout(ORCHARD,PAST,1f)
        assertEquals(PropDrop.source(start,Pick(FUTURE,APPLE),rooms),motion.branch)
        assertEquals(PropDrop.source(stored.world,Pick(null,APPLE),rooms),motion.vault)
        assertEquals(PropDrop.aim(stored.world,take,rooms),motion.shelf)
        assertEquals(motion.dish,motion.seed(0))
        assertEquals(motion.pot,motion.seed(Opening.TREE.atMs))
        assertEquals(motion.branch,motion.fruit(Opening.STORE.atMs))
        assertEquals(motion.vault,motion.fruit(Opening.KEEP.atMs))
        assertEquals(motion.shelf,motion.fruit(motion.LAND_MS))
        assertEquals(motion.vault,motion.destination(Opening.STORE.atMs))
        assertNull(motion.destination(Opening.KEEP.atMs-100))
        assertEquals(motion.shelf,motion.destination(Opening.RETURN.atMs))
        assertNull(motion.destination(motion.LAND_MS))
    }

    @Test fun growthPrecedesFruitAndBothFlightsStayInsideTheVolume() {
        assertEquals(0f,motion.growth(PRESENT,Opening.SEED.atMs),0f)
        assertEquals(1f,motion.growth(PRESENT,Opening.FRUIT.atMs),0f)
        assertEquals(0f,motion.fruitSize(Opening.FRUIT.atMs),0f)
        assertEquals(1f,motion.fruitSize(Opening.STORE.atMs),0f)
        val e = g.displayEnvelope(1f,ORCHARD)
        for (ms in 0L..Opening.READY.atMs step 16) {
            assertTrue(motion.growth(PRESENT,ms)>=motion.growth(FUTURE,ms))
            for (p in listOf(motion.seed(ms),motion.fruit(ms))) {
                assertTrue(abs(p.x)+.050f < e.halfX)
                assertTrue(abs(p.y)+.050f < e.halfY)
                assertTrue(abs(p.z)+.050f < e.halfZ)
            }
            assertTrue(g.dist(motion.fruit(ms),motion.fruit(ms+16L)) < .022f)
        }
    }
}
