package com.spaceapp.triwindowchronos

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayGuideTest {
    private val engine = RelayEngine()

    @Test
    fun oneGestureTeachesTheBridgeThenLeavesTheTreeForThePlayer() {
        val start = engine.start(RelayLevel.BRIDGE)
        val plank = RelayCommand.MoveProp(Era.PAST, RelayPropId.PLANK, RelaySlot.CHASM)
        assertTrue(start.teachBridge)
        assertEquals(plank, engine.hint(start)?.command)
        assertTrue(start.guideLine(Era.PAST).contains("木板"))
        assertTrue(start.guideLine(Era.FUTURE).contains("昨天"))
        val bridge = engine.execute(start, plank).world
        assertFalse(bridge.teachBridge)
        assertTrue(Era.entries.all { bridge.isGateOpen(RelayGate.CHASM, it) })
        assertTrue(bridge.guideLine(Era.PAST).contains("树"))
        assertFalse(bridge.guideLine(Era.PAST).contains("移出"))
        assertFalse(bridge.clearPath)
    }

    @Test
    fun theGoldenFruitOutlivesTheTreeOnlyInTheVault() {
        val start = engine.start(RelayLevel.TREE)
        val remove = RelayCommand.MoveProp(Era.PAST, RelayPropId.PLANT, RelaySlot.FLOOR)
        assertFalse(engine.execute(start, remove).world.isPresent(RelayPropId.FRUIT, Era.FUTURE))
        val stored = engine.execute(start, RelayCommand.StoreInVault(Era.FUTURE, RelayPropId.FRUIT)).world
        val changed = engine.execute(stored, remove).world
        assertEquals(RelayState.GOLDEN, changed.vault?.state)
        assertFalse(changed.isPresent(RelayPropId.FRUIT, Era.FUTURE))
        val finish = engine.execute(changed, RelayCommand.DropFromVault(Era.FUTURE, RelaySlot.PLATE))
        assertTrue(finish.world.clearPath)
        assertTrue(finish.world.allGatesOpen)
    }

    @Test
    fun dryFinaleHasARenderableFruitWhenWateredLater() {
        val start = engine.start(RelayLevel.HUB)
        assertFalse(start.isPresent(RelayPropId.FRUIT, Era.FUTURE))
        val watered = engine.execute(start, RelayCommand.PourWater(Era.PAST)).world
        assertEquals(RelayState.GOLDEN, watered.placement(RelayPropId.FRUIT, Era.FUTURE).state)
        assertTrue(start.sceneProps.containsAll(watered.props.keys))
    }
}
