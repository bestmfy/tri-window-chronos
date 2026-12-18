package com.spaceapp.triwindowchronos

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChronosProgressTest {
    @Test
    fun chapterCardTracksTheActualSceneAndDoesNotStartTheClock() {
        val game = ChronosSession().apply { setStageVisible(true) }
        for (i in 0..3) {
            game.preparedParts = i
            assertFalse(game.sceneReady)
            game.tick(64)
        }
        assertEquals(0L, game.elapsedMs)
        game.loadedLevel = game.world.level
        assertTrue(game.sceneReady)
        game.openGallery()
        assertFalse(game.sceneReady)
        game.preparedParts = 4
        assertTrue(game.sceneReady)
        game.openGallery()
        assertTrue(game.sceneReady)
        assertFalse(game.stageReady)
        game.returnToLevelPlay()
        assertFalse(game.sceneReady)
        assertEquals(0, game.preparedParts)
        game.loadedLevel = game.world.level
        game.reset(RelayLevel.SNOW)
        assertFalse(game.sceneReady)
        assertEquals(0, game.preparedParts)
    }

    @Test
    fun defaultSnapshotUsesExpectedValues() {
        val snapshot: ProgressSnapshot = ProgressSnapshot()

        assertTrue(snapshot.collected.isEmpty())
        assertTrue(snapshot.assembled.isEmpty())
        assertEquals(RelayLevel.ORCHARD, snapshot.currentLevel)
        assertFalse(snapshot.audioMuted)
    }

    @Test
    fun encodeDecodeRoundtripPreservesFullSnapshot() {
        val snapshot: ProgressSnapshot = ProgressSnapshot(
            collected = setOf(RelayLevel.ORCHARD, RelayLevel.SNOW, RelayLevel.LIGHT, RelayLevel.GEAR),
            assembled = setOf(RelayLevel.ORCHARD, RelayLevel.LIGHT),
            currentLevel = RelayLevel.GEAR,
            audioMuted = true,
        )

        val encoded: String = ProgressCodec.encode(snapshot)

        assertEquals(
            "collected=0,1,2,3\nassembled=0,3\nlevel=2\nmuted=true\nbest=\ncontrols=false",
            encoded,
        )
        assertEquals(snapshot, ProgressCodec.decode(encoded))
    }

    @Test
    fun encodeDecodeRoundtripSupportsEmptyCollections() {
        val snapshot: ProgressSnapshot = ProgressSnapshot(
            collected = emptySet(),
            assembled = emptySet(),
            currentLevel = RelayLevel.SNOW,
            audioMuted = false,
        )

        val encoded: String = ProgressCodec.encode(snapshot)

        assertEquals(0, ProgressCodec.decode(encoded).collected.size)
        assertEquals(0, ProgressCodec.decode(encoded).assembled.size)
        assertEquals(RelayLevel.SNOW, ProgressCodec.decode(encoded).currentLevel)
        assertFalse(ProgressCodec.decode(encoded).audioMuted)
    }

    @Test
    fun decodeNullBlankAndGarbageFallsBackToDefaults() {
        assertEquals(ProgressSnapshot(), ProgressCodec.decode(null))
        assertEquals(ProgressSnapshot(), ProgressCodec.decode(""))
        assertEquals(ProgressSnapshot(), ProgressCodec.decode("   \n\t "))
        assertEquals(ProgressSnapshot(), ProgressCodec.decode("not a snapshot"))
        assertEquals(ProgressSnapshot(), ProgressCodec.decode("collected\nassembled=\nlevel=abc\nmuted=maybe"))
    }

    @Test
    fun decodeDropsAssembledEntriesNotInCollected() {
        val text: String = "collected=0,2\nassembled=0,1,2,3\nlevel=1\nmuted=false"

        val decoded: ProgressSnapshot = ProgressCodec.decode(text)

        // ordinals: 0 = ORCHARD, 1 = KETTLE, 2 = GEAR, 3 = KEY
        assertEquals(setOf(RelayLevel.ORCHARD, RelayLevel.GEAR), decoded.collected)
        assertEquals(setOf(RelayLevel.ORCHARD, RelayLevel.GEAR), decoded.assembled)
        assertEquals(RelayLevel.SNOW, decoded.currentLevel)
        assertFalse(decoded.audioMuted)
    }

    @Test
    fun decodePartiallyValidTextKeepsValidFieldsAndDefaultsInvalidOnes() {
        val text: String = "collected=0,99,abc,2\nassembled=1,-1,2\nlevel=42\nmuted=true"

        val decoded: ProgressSnapshot = ProgressCodec.decode(text)

        assertEquals(setOf(RelayLevel.ORCHARD, RelayLevel.GEAR), decoded.collected)
        assertEquals(setOf(RelayLevel.GEAR), decoded.assembled)
        assertEquals(RelayLevel.ORCHARD, decoded.currentLevel)
        assertTrue(decoded.audioMuted)
    }

    @Test
    fun decodeIgnoresUnknownKeysAndExtraWhitespace() {
        val text: String = "  collected = 0, 1 \nunknown=xxx\nlevel= 2 \nmuted=TRUE\nextra=value=1"

        val decoded: ProgressSnapshot = ProgressCodec.decode(text)

        assertEquals(setOf(RelayLevel.ORCHARD, RelayLevel.SNOW), decoded.collected)
        assertTrue(decoded.assembled.isEmpty())
        assertEquals(RelayLevel.GEAR, decoded.currentLevel)
        assertTrue(decoded.audioMuted)
    }

    @Test
    fun inMemoryStoreReturnsLastSavedSnapshot() {
        val store: ProgressStore = InMemoryProgressStore()
        assertEquals(ProgressSnapshot(), store.load())

        val first: ProgressSnapshot = ProgressSnapshot(
            collected = setOf(RelayLevel.ORCHARD),
            assembled = setOf(RelayLevel.ORCHARD),
            currentLevel = RelayLevel.SNOW,
            audioMuted = true,
        )
        store.save(first)
        assertEquals(first, store.load())

        val second: ProgressSnapshot = ProgressSnapshot(
            collected = setOf(RelayLevel.ORCHARD, RelayLevel.SNOW),
            currentLevel = RelayLevel.LIGHT,
        )
        store.save(second)
        assertEquals(second, store.load())
    }

    @Test
    fun inMemoryStoreHonorsInitialSnapshot() {
        val initial: ProgressSnapshot = ProgressSnapshot(
            collected = setOf(RelayLevel.GEAR),
            assembled = setOf(RelayLevel.GEAR),
            currentLevel = RelayLevel.GEAR,
            audioMuted = true,
        )
        val store: ProgressStore = InMemoryProgressStore(initial)

        assertEquals(initial, store.load())
    }

    @Test
    fun bestTimesRoundTripAndMalformedEntriesAreIgnored() {
        val snapshot = ProgressSnapshot(
            collected = setOf(RelayLevel.ORCHARD, RelayLevel.LIGHT),
            assembled = setOf(RelayLevel.ORCHARD),
            currentLevel = RelayLevel.LIGHT,
            audioMuted = true,
            bestTimesMs = mapOf(RelayLevel.ORCHARD to 83_400L, RelayLevel.LIGHT to 51_200L),
        )
        assertEquals(snapshot, ProgressCodec.decode(ProgressCodec.encode(snapshot)))

        val partial = ProgressCodec.decode("collected=0,2\nbest=0:83400,2:-5,x:1,99:7,1:abc,3\nlevel=1")
        assertEquals(mapOf(RelayLevel.ORCHARD to 83_400L), partial.bestTimesMs)
        assertEquals(RelayLevel.SNOW, partial.currentLevel)
    }


    @Test
    fun resumeTwoMissingPiecesThenUnlockTheFinaleOnce() {
        val rooms = RelayLevel.mainRooms.toSet()
        val store = InMemoryProgressStore(ProgressSnapshot(
            collected = rooms, assembled = rooms.take(2).toSet(), currentLevel = RelayLevel.LIGHT, audioMuted = true,
        ))
        val game = ChronosSession().apply { attachStore(store) }
        assertEquals(StageMode.ROOM_GALLERY, game.stageMode)
        assertFalse(game.startFinale())
        assertTrue(game.snapRoomIntoJigsaw(RelayLevel.GEAR))
        assertFalse(game.snapRoomIntoJigsaw(RelayLevel.GEAR))
        assertFalse(game.finaleShowcaseUnlocked)
        assertTrue(game.snapRoomIntoJigsaw(RelayLevel.LIGHT))
        assertTrue(game.assembledRooms.completesMansion())
        assertFalse(game.snapRoomIntoJigsaw(RelayLevel.HUB))
        assertTrue(game.startFinale())
        val replay = ChronosSession().apply { attachStore(store) }
        assertEquals(StageMode.LEVEL_PLAY, replay.stageMode)
        assertEquals(RelayLevel.HUB, replay.world.level)
        assertEquals(rooms, replay.assembledRooms)
    }

    @Test
    fun aForgedOrStaleCurrentLevelCannotSkipTheFourthPiece() {
        val game = ChronosSession()
        val all = RelayLevel.mainRooms.toSet()
        game.attachStore(InMemoryProgressStore(ProgressSnapshot(
            collected = all - RelayLevel.LIGHT, assembled = all, currentLevel = RelayLevel.HUB, audioMuted = true,
        )))
        assertFalse(game.finaleShowcaseUnlocked)
        assertFalse(game.startFinale())
        game.reset(RelayLevel.HUB)
        assertEquals(RelayLevel.ORCHARD, game.world.level)
        assertFalse(game.snapRoomIntoJigsaw(RelayLevel.LIGHT))
    }

    @Test
    fun hiddenGuidanceDropsTheStepAndSurvivesReloadUntilExplicitlyReopenedOrReset() {
        val legacy = ProgressCodec.decode("level=0\nmuted=true")
        assertTrue(legacy.guideVisible)
        val store = InMemoryProgressStore(legacy)
        val game = ChronosSession().apply { attachStore(store) }
        game.toggleHint()
        game.toggleHint()
        assertTrue(game.hintVisible)
        game.setGuideExpanded(false)
        game.toggleHint()
        assertFalse(game.hintVisible)
        assertFalse(ProgressCodec.decode(ProgressCodec.encode(store.load())).guideVisible)
        val next = ChronosSession().apply { attachStore(store) }
        assertFalse(next.guideVisible)
        next.setGuideExpanded(true)
        assertTrue(next.guideVisible)
        assertFalse(next.hintVisible)
        next.setGuideExpanded(false)
        next.resetAllProgress()
        assertTrue(store.load().guideVisible)
    }

    @Test
    fun allFourExhibitsUnlockTheShowWhichCanPauseAndReplayWithoutChangingTime() {
        val store = InMemoryProgressStore(ProgressSnapshot(audioMuted = true))
        val game = ChronosSession().apply { attachStore(store); setStageVisible(true) }
        assertEquals(Opening.DAYS,game.opening)
        game.finishOpening()
        fun solve() {
            game.loadedLevel = game.world.level
            repeat(550) {
                if (game.world.won) return
                val hint = game.hint
                hint?.command?.era?.let { game.focusEra(it) }
                hint?.command?.let { assertTrue(game.execute(it).accepted) }
                game.tick(64)
            }
            error("Did not finish ${game.world.level}")
        }
        for (level in RelayLevel.mainRooms) {
            assertEquals(level,game.world.level)
            solve()
            assertTrue(level in store.load().collected)
            assertFalse(game.rewardReady)
            game.continueAfterWin()
            assertEquals(level,game.world.level)
            assertEquals(StageMode.LEVEL_PLAY,game.stageMode)
            repeat(15) { game.tick(64) }
            assertTrue(game.rewardReady)
            game.continueAfterWin()
        }
        assertEquals(StageMode.ROOM_GALLERY,game.stageMode)
        assertFalse(game.startFinale())
        for (level in RelayLevel.mainRooms.reversed()) {
            assertTrue(game.snapRoomIntoJigsaw(level))
            assertFalse(game.snapRoomIntoJigsaw(level))
        }
        assertTrue(game.startFinale())
        solve()
        val time = game.elapsedMs
        val saved = store.load()
        assertEquals(time, saved.bestTimesMs[RelayLevel.HUB])
        game.setStageVisible(false)
        repeat(160) { game.tick(64) }
        assertEquals(0L, game.homecomingMs)
        game.setStageVisible(true)
        val beats = linkedSetOf<Homecoming>()
        repeat((Homecoming.DONE.atMs / 64).toInt() + 2) { game.tick(64); beats += game.homecoming }
        assertEquals(Homecoming.entries.toList(), beats.toList())
        game.replayHomecoming()
        assertEquals(Homecoming.ARRIVAL, game.homecoming)
        assertTrue(game.world.won)
        repeat(120) { game.tick(64) }
        val burst = game.homecomingMs
        val scale = game.stageScaleMultiplier
        game.showPanel(UtilityPanel.SETTINGS)
        repeat(90) { game.tick(64) }
        assertEquals(burst,game.homecomingMs)
        assertEquals(scale,game.stageScaleMultiplier,0f)
        game.showPanel(UtilityPanel.NONE)
        game.tick(64)
        assertEquals(burst+64L,game.homecomingMs)
        repeat(73) { game.tick(64) }
        assertEquals(Homecoming.DONE, game.homecoming)
        assertEquals(time, game.elapsedMs)
        assertEquals(saved, store.load())

        // A replay must lead to a playable second room, even with all four rewards already owned.
        game.select(RelayLevel.ORCHARD)
        game.loadedLevel = RelayLevel.ORCHARD
        assertTrue(game.rewardReady)
        game.continueAfterWin()
        assertEquals(RelayLevel.SNOW,game.world.level)
        assertFalse(game.world.won)
        assertTrue(game.finaleShowcaseUnlocked)
    }

    @Test
    fun fullResetFromGalleryRestoresFirstLaunchAndStaysResetAfterRelaunch() {
        val saved = ProgressSnapshot(
            collected = RelayLevel.mainRooms.toSet(),
            assembled = setOf(RelayLevel.ORCHARD, RelayLevel.SNOW),
            currentLevel = RelayLevel.LIGHT, audioMuted = true, controlsSeen = true,
            bestTimesMs = mapOf(RelayLevel.LIGHT to 4000L),
        )
        val store = InMemoryProgressStore(saved)
        val game = ChronosSession().apply { attachStore(store) }
        assertEquals(StageMode.ROOM_GALLERY, game.stageMode)
        game.stageScaleMultiplier = 0.8f
        game.focusZoomMultiplier = 1.85f
        game.toggleHint()
        game.resetAllProgress()
        assertEquals(ProgressSnapshot(), store.load())
        assertEquals(1.18f, game.stageScaleMultiplier, 0.001f)
        assertEquals(1.0f, game.focusZoomMultiplier, 0.001f)
        for (session in listOf(game, ChronosSession().apply { attachStore(store) })) {
            assertEquals(StageMode.LEVEL_PLAY, session.stageMode)
            assertEquals(Era.PAST, session.activeEra)
            assertEquals(RelayEngine().start(RelayLevel.ORCHARD),session.world)
            assertFalse(session.hintVisible)
            assertFalse(session.controlsSeen)
            assertFalse(session.audioMuted)
            assertFalse(session.startFinale())
        }
    }

    @Test
    fun onlyFullResetForgetsUnlockedFinaleAndRecords() {
        val rooms = RelayLevel.mainRooms.toSet()
        val saved = ProgressSnapshot(
            collected = rooms, assembled = rooms, currentLevel = RelayLevel.HUB, controlsSeen = true,
            bestTimesMs = mapOf(RelayLevel.ORCHARD to 12000L, RelayLevel.HUB to 35000L),
        )
        val store = InMemoryProgressStore(saved)
        val game = ChronosSession().apply { attachStore(store) }
        game.reset()
        assertEquals(saved, store.load())
        game.loadedLevel = RelayLevel.HUB
        game.setStageVisible(true)
        game.tick(40)
        game.focusEra(Era.PRESENT)
        game.execute(RelayCommand(Era.FUTURE,Piece.APPLE,Site.VAULT))
        assertTrue(game.world.vault != null)
        game.resetAllProgress()
        assertEquals(RelayEngine().start(RelayLevel.ORCHARD), game.world)
        assertEquals(0L, game.elapsedMs)
        assertEquals(null, game.statusBanner)
        assertFalse(game.finaleShowcaseUnlocked)
        assertEquals(ProgressSnapshot(), store.load())
    }

    @Test fun legacyRoomsDoNotUnlockAnUnplayedCampaign() {
        val old = ProgressSnapshot(
            collected = RelayLevel.mainRooms.toSet(),
            assembled = RelayLevel.mainRooms.toSet(),
            currentLevel = RelayLevel.SNOW, audioMuted = true, controlsSeen = true,
            bestTimesMs = RelayLevel.entries.associateWith { 1000L + it.ordinal },
        )
        val legacy = ProgressCodec.encode(old)
        val imported = readProgress(null, legacy)
        assertEquals(ProgressSnapshot(audioMuted=true), imported)
        assertEquals(ProgressSnapshot(), readProgress(ProgressCodec.encode(ProgressSnapshot()), legacy))
        val fresh = imported.copy(bestTimesMs = mapOf(RelayLevel.SNOW to 2500L))
        assertEquals(fresh, readProgress(ProgressCodec.encode(fresh), legacy))
        val session = ChronosSession()
        session.attachStore(InMemoryProgressStore(imported))
        assertEquals(RelayLevel.ORCHARD,session.world.level)
        assertEquals(Era.PAST,session.activeEra)
        assertTrue(session.audioMuted)
        assertFalse(session.finaleShowcaseUnlocked)
    }

    @Test fun tabSwitchSuspendsOnlyThisGameAndResetForgetsAllSuspendedRuns() {
        val game=ChronosSession()
        game.attachStore(InMemoryProgressStore(ProgressSnapshot(audioMuted=true)))
        game.setStageVisible(true)
        game.loadedLevel=game.world.level
        game.finishOpening()
        game.setFocus(Era.FUTURE)
        assertTrue(game.focusZoomMultiplier>1f)
        assertTrue(game.execute(game.hint!!.command).accepted)
        game.tick(32)
        val first=game.world.copy(lastSound=null)
        game.select(RelayLevel.GEAR)
        game.tick(32)
        assertEquals(0L,game.elapsedMs)
        assertFalse(game.stageReady)
        game.loadedLevel=game.world.level
        assertTrue(game.execute(game.hint!!.command).accepted)
        game.select(RelayLevel.ORCHARD)
        assertEquals(first,game.world)
        assertEquals(Era.FUTURE,game.activeEra)
        assertEquals(32L,game.elapsedMs)
        game.loadedLevel=game.world.level
        game.undo()
        assertEquals(RelayEngine().start(RelayLevel.ORCHARD),game.world)
        game.select(RelayLevel.GEAR)
        assertEquals(Piece.COG,game.world.vault?.id)
        game.resetAllProgress()
        game.select(RelayLevel.GEAR)
        assertEquals(RelayEngine().start(RelayLevel.GEAR),game.world)
        assertFalse(game.canUndo)
    }

    @Test fun oneAcceptedQueueCanWaitForTheNextDayThroughTheGalleryOrBeCancelled() {
        val game=ChronosSession()
        game.attachStore(InMemoryProgressStore(ProgressSnapshot(audioMuted=true)))
        game.reset(RelayLevel.SNOW)
        game.loadedLevel=game.world.level
        game.setStageVisible(true)
        assertTrue(game.execute(game.hint!!.command).accepted)
        game.tick(60)
        val turn=RelayCommand(Era.PAST,Piece.TROUGH,Site.PRESS)
        val walking=game.world
        assertTrue(game.preview(turn).accepted)
        assertEquals(null,game.queued)
        assertTrue(game.execute(turn).accepted)
        assertFalse(game.preview(turn).accepted)
        game.undo()
        assertEquals(null,game.queued)
        assertTrue(game.execute(turn).accepted)
        game.openGallery()
        repeat(60){ game.tick(64) }
        assertEquals(walking,game.world)
        game.returnToLevelPlay()
        game.loadedLevel=game.world.level
        repeat(54){ game.tick(64) }
        assertEquals(Era.PRESENT,game.world.robotEra)
        assertEquals(null,game.queued)
        assertTrue(game.world.diverted)
        assertTrue(game.world[Era.PRESENT].jug.wet)
    }
}
