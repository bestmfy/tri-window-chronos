package com.spaceapp.triwindowchronos

import com.spaceapp.triwindowchronos.Era.*
import com.spaceapp.triwindowchronos.Piece.*
import com.spaceapp.triwindowchronos.RelayLevel.*
import com.spaceapp.triwindowchronos.Site.*
import org.junit.Assert.*
import org.junit.Test

class AfterShowTest {
    private val saved = ProgressSnapshot(
        collected=RelayLevel.mainRooms.toSet(),
        assembled=RelayLevel.mainRooms.toSet(),
        currentLevel=SNOW,
        bestTimesMs=mapOf(HUB to 38423L),
        audioMuted=true,
    )
    private fun open(store: ProgressStore) = ChronosSession().apply {
        attachStore(store)
        setStageVisible(true)
        loadedLevel=world.level
    }

    @Test fun noWatchUntilActuallyHomeAndNoRewardFromAReplay() {
        val before = saved.copy(bestTimesMs=emptyMap())
        val initial = open(InMemoryProgressStore(before))
        initial.openGallery()
        assertFalse(initial.watchFromGallery())
        assertFalse(initial.canWatchEnding)
        val store = InMemoryProgressStore(saved)
        val game = open(store)
        assertFalse(game.watchFromGallery())
        game.openGallery()
        assertTrue(game.watchFromGallery())
        assertTrue(game.world.won && game.world.finale && game.galleryShow)
        assertFalse(game.stageReady)
        game.tick(64)
        assertEquals(0L,game.homecomingMs)
        game.loadedLevel=HUB
        repeat(200) { game.tick(64) }
        assertEquals(Homecoming.DONE,game.homecoming)
        game.openGallery()
        game.returnToLevelPlay()
        assertFalse(game.galleryShow)
        assertEquals(machine.start(SNOW),game.world)
        assertEquals(saved,store.load())
    }

    @Test fun watchingDuringANewChallengePreservesTimeHistoryAndPendingCommand() {
        val store=InMemoryProgressStore(saved)
        val game=open(store)
        game.execute(RelayCommand(PAST,BOARD,PRESS))
        game.tick(60)
        val queue=RelayCommand(PAST,TROUGH,PRESS)
        assertTrue(game.execute(queue).accepted)
        assertEquals(queue,game.queued)
        val run=game.world
        game.openGallery()
        assertTrue(game.watchFromGallery())
        game.loadedLevel=HUB
        game.tick(64)
        game.select(SNOW)
        assertFalse(game.galleryShow)
        assertEquals(run.copy(lastSound=null),game.world)
        assertEquals(60L,game.elapsedMs)
        assertEquals(queue,game.queued)
        game.loadedLevel=SNOW
        game.undo()
        assertNull(game.queued)
        assertTrue(game.canUndo)
        game.undo()
        assertEquals(machine.start(SNOW),game.world)
        assertEquals(saved,store.load())
    }

    @Test fun returningToAPartialFinaleKeepsTheActiveTowerAndResetClearsReplays() {
        val store=InMemoryProgressStore(saved.copy(currentLevel=HUB))
        val game=open(store)
        assertTrue(game.execute(RelayCommand(FUTURE,APPLE,VAULT)).accepted)
        val before=game.world
        game.openGallery()
        assertTrue(game.watchFromGallery())
        game.loadedLevel=HUB
        game.select(HUB)
        assertTrue(game.stageReady)
        assertTrue(game.canUndo)
        assertEquals(before.copy(lastSound=null),game.world)
        game.openGallery()
        assertTrue(game.watchFromGallery())
        game.resetAllProgress()
        assertEquals(ProgressSnapshot(),store.load())
        assertFalse(game.canWatchEnding)
        assertFalse(game.galleryShow)
        game.openGallery()
        assertFalse(game.watchFromGallery())
        assertEquals(ORCHARD,game.world.level)
    }

    @Test fun observingTheMechanismDoesNotForceTheAnswer() {
        val game=open(InMemoryProgressStore(ProgressSnapshot(audioMuted=true)))
        assertFalse("果" in ORCHARD.opening)
        assertFalse("保管" in ORCHARD.opening)
        game.toggleHint()
        assertEquals(Help.IDEA,game.help)
        game.dismissHint()
        assertEquals(Help.OFF,game.help)
        assertFalse(game.hintVisible)
        assertEquals(machine.start(ORCHARD),game.world)
        assertFalse(game.controlsSeen)
    }
}
