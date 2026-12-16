package com.spaceapp.triwindowchronos

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Rule checks for the v2 relay engine (see DESIGN_MECHANICS.md; reference model: tools/rules_model.py). */
class RelayEngineTest {
    private val engine = RelayEngine()

    private fun RelayWorld.run(command: RelayCommand): RelayWorld {
        val result = engine.execute(this, command)
        assertTrue("command was refused: $command -> ${result.message}", result.accepted)
        return result.world
    }

    /** Follows the hint chain (and lets the robot walk / ice melt) until the robot is out. */
    private fun solveWithHints(level: RelayLevel): Pair<Int, List<String>> {
        var world = engine.start(level)
        val commands = mutableListOf<String>()
        var guard = 0
        while (!world.won && guard++ < 400) {
            val hint = engine.hint(world)
            if (hint?.command != null) {
                val result = engine.execute(world, hint.command)
                assertTrue("hint was refused on $level: ${hint.label} -> ${result.message}", result.accepted)
                world = result.world
                commands += hint.label
            } else {
                world = engine.advance(world, hint?.era ?: world.robotEra, 200L)
            }
        }
        assertTrue("$level was not solved by its hint chain", world.won)
        return commands.size to commands
    }

    @Test
    fun hintChainSolvesEveryLevelWithTheDesignedStepCount() {
        val expected = mapOf(
            RelayLevel.BRIDGE to 2,
            RelayLevel.KETTLE to 3,
            RelayLevel.TREE to 3,
            RelayLevel.KEY to 4, // the ice melts by itself while the robot walks
            RelayLevel.HUB to 6,
        )
        for ((level, steps) in expected) {
            val (count, labels) = solveWithHints(level)
            assertEquals("$level hint chain length (${labels.joinToString(" | ")})", steps, count)
        }
    }

    @Test
    fun robotStandsInTheEarliestDayItHasNotPassedAndWalksOutLast() {
        var world = engine.start(RelayLevel.BRIDGE)
        assertEquals(Era.PAST, world.robotEra)
        // The chasm is part of the house: it blocks the robot in yesterday too until the plank is laid there
        world = engine.advance(world, Era.PAST, 2_600L)
        assertEquals(Era.PAST, world.robotEra)
        assertEquals(0L, world.robotWalkMs)
        world = world.run(RelayCommand.MoveProp(Era.PAST, RelayPropId.PLANK, RelaySlot.CHASM))
        // The bridge laid yesterday carries over: every day has the plank across its chasm
        assertEquals(RelaySlot.CHASM, world.placement(RelayPropId.PLANK, Era.PRESENT).location)
        assertEquals(RelaySlot.CHASM, world.placement(RelayPropId.PLANK, Era.FUTURE).location)
        world = engine.advance(world, Era.PAST, 2_600L)
        assertEquals(Era.PRESENT, world.robotEra) // yesterday's door is open now: the robot is in today's room
        assertFalse(world.won)
        world = engine.advance(world, Era.PRESENT, 2_600L)
        assertEquals(Era.FUTURE, world.robotEra)
        // Tomorrow's doorway still has the tree until the sapling is moved out of its pot
        world = engine.advance(world, Era.FUTURE, 5_000L)
        assertFalse(world.won)
        world = world.run(RelayCommand.MoveProp(Era.PRESENT, RelayPropId.PLANT, RelaySlot.FLOOR))
        world = engine.advance(world, Era.FUTURE, 2_600L)
        assertTrue(world.won)
    }

    @Test
    fun forwardCausalityTouchesOnlyThePropThatWasMoved() {
        var world = engine.start(RelayLevel.BRIDGE)
        world = world.run(RelayCommand.StoreInVault(Era.PAST, RelayPropId.PLANK))
        world = world.run(RelayCommand.DropFromVault(Era.FUTURE, RelaySlot.FLOOR))
        assertFalse(world.isPresent(RelayPropId.PLANK, Era.PAST))
        assertFalse(world.isPresent(RelayPropId.PLANK, Era.PRESENT))
        // Moving the sapling today must not disturb the plank lying in tomorrow's room
        world = world.run(RelayCommand.MoveProp(Era.PRESENT, RelayPropId.PLANT, RelaySlot.FLOOR))
        assertTrue(world.isPresent(RelayPropId.PLANK, Era.FUTURE))
        assertEquals(RelayState.SAPLING, world.placement(RelayPropId.PLANT, Era.FUTURE).state)
    }

    @Test
    fun slotsExistPerDay() {
        // The chasm and the pot belong to the house: they exist on every day
        val world = engine.start(RelayLevel.BRIDGE)
        assertTrue(engine.execute(world, RelayCommand.MoveProp(Era.PAST, RelayPropId.PLANK, RelaySlot.CHASM)).accepted)
        assertTrue(RelaySlot.POT in world.slots(Era.PAST))
        assertTrue(RelaySlot.POT in world.slots(Era.PRESENT))
        assertTrue(RelaySlot.POT in world.slots(Era.FUTURE))
        // The weight plate only exists on tomorrow's door; there is none today or yesterday
        val kettleWorld = engine.start(RelayLevel.KETTLE)
        assertTrue(RelaySlot.PLATE in kettleWorld.slots(Era.FUTURE))
        assertFalse(RelaySlot.PLATE in kettleWorld.slots(Era.PRESENT))
        assertFalse(engine.execute(kettleWorld, RelayCommand.MoveProp(Era.PRESENT, RelayPropId.KETTLE, RelaySlot.PLATE)).accepted)
        // The key does not exist yesterday in the key level
        val keyWorld = engine.start(RelayLevel.KEY)
        assertFalse(keyWorld.isPresent(RelayPropId.KEY, Era.PAST))
        assertFalse(engine.execute(keyWorld, RelayCommand.StoreInVault(Era.PAST, RelayPropId.KEY)).accepted)
    }

    @Test
    fun kettleEvaporatesOvernightFreezesTomorrowAndOnlyAFullOneIsHeavy() {
        var world = engine.start(RelayLevel.KETTLE)
        assertEquals(RelayState.WATER_FULL, world.placement(RelayPropId.KETTLE, Era.PAST).state)
        assertEquals(RelayState.WATER_HALF, world.placement(RelayPropId.KETTLE, Era.PRESENT).state)
        assertEquals(RelayState.ICE_HALF, world.placement(RelayPropId.KETTLE, Era.FUTURE).state)

        // The half kettle carried straight to tomorrow's plate is too light
        world = world.run(RelayCommand.StoreInVault(Era.PRESENT, RelayPropId.KETTLE))
        world = world.run(RelayCommand.DropFromVault(Era.FUTURE, RelaySlot.PLATE))
        assertFalse(world.isGateOpen(RelayGate.PLATE, Era.FUTURE))
        // Carry the half kettle off tomorrow's plate (today's room is free), then borrow yesterday's full one:
        // dropped on tomorrow's plate it is ice, and ice is heavy
        world = world.run(RelayCommand.StoreInVault(Era.FUTURE, RelayPropId.KETTLE))
        world = world.run(RelayCommand.DropFromVault(Era.PRESENT, RelaySlot.FLOOR))
        world = world.run(RelayCommand.StoreInVault(Era.PAST, RelayPropId.KETTLE))
        world = world.run(RelayCommand.DropFromVault(Era.FUTURE, RelaySlot.PLATE))
        assertEquals(RelayState.ICE_FULL, world.placement(RelayPropId.KETTLE, Era.FUTURE).state)
        assertTrue(world.isGateOpen(RelayGate.PLATE, Era.FUTURE))
    }

    @Test
    fun rewriteErasesUnprotectedFruitButNotVaultedFruitAndTheTreeCanRegrow() {
        var world = engine.start(RelayLevel.TREE)
        assertEquals(RelayState.GOLDEN, world.placement(RelayPropId.FRUIT, Era.FUTURE).state)

        // Picking the fruit onto the plate does NOT protect it: removing the sapling erases it
        var naive = world.run(RelayCommand.MoveProp(Era.FUTURE, RelayPropId.FRUIT, RelaySlot.PLATE))
        assertTrue(naive.isGateOpen(RelayGate.PLATE, Era.FUTURE))
        naive = naive.run(RelayCommand.MoveProp(Era.PAST, RelayPropId.PLANT, RelaySlot.FLOOR))
        assertFalse(naive.isPresent(RelayPropId.FRUIT, Era.FUTURE))
        assertFalse(naive.isGateOpen(RelayGate.PLATE, Era.FUTURE))

        // The sapling goes back into yesterday's wet pot: tree and fruit grow again (watering belongs to the pot)
        naive = naive.run(RelayCommand.MoveProp(Era.PAST, RelayPropId.PLANT, RelaySlot.POT))
        assertEquals(RelayState.TREE, naive.placement(RelayPropId.PLANT, Era.PRESENT).state)
        assertEquals(RelayState.GOLDEN, naive.placement(RelayPropId.FRUIT, Era.FUTURE).state)

        // The intended order: Vault the fruit first, then rewrite, then place it
        world = world.run(RelayCommand.StoreInVault(Era.FUTURE, RelayPropId.FRUIT))
        world = world.run(RelayCommand.MoveProp(Era.PAST, RelayPropId.PLANT, RelaySlot.FLOOR))
        assertFalse(world.isPresent(RelayPropId.FRUIT, Era.FUTURE))
        world = world.run(RelayCommand.DropFromVault(Era.FUTURE, RelaySlot.PLATE))
        assertTrue(world.isGateOpen(RelayGate.TREE, Era.PRESENT))
        assertTrue(world.isGateOpen(RelayGate.PLATE, Era.FUTURE))
    }

    @Test
    fun frozenKeyThawsAtYesterdaysFireAndTheResultReachesToday() {
        var world = engine.start(RelayLevel.KEY)
        world = world.run(RelayCommand.StoreInVault(Era.PRESENT, RelayPropId.KEY))
        world = world.run(RelayCommand.DropFromVault(Era.PAST, RelaySlot.HEARTH))
        // Embers today cannot melt it: only yesterday's fire counts
        val today = engine.advance(world, Era.PRESENT, 5_000L)
        assertEquals(RelayState.KEY_FROZEN, today.placement(RelayPropId.KEY, Era.PAST).state)
        world = engine.advance(world, Era.PAST, 1_000L)
        assertEquals(RelayState.KEY_FROZEN, world.placement(RelayPropId.KEY, Era.PAST).state)
        world = engine.advance(world, Era.PAST, 600L)
        assertEquals(RelayState.KEY_THAWED, world.placement(RelayPropId.KEY, Era.PAST).state)
        assertEquals(RelayState.KEY_THAWED, world.placement(RelayPropId.KEY, Era.PRESENT).state)
        // A frozen key does not fit the lock
        val frozen = engine.start(RelayLevel.KEY)
        assertFalse(engine.execute(frozen, RelayCommand.MoveProp(Era.PRESENT, RelayPropId.KEY, RelaySlot.DOOR)).accepted)
        world = world.run(RelayCommand.MoveProp(Era.PRESENT, RelayPropId.KEY, RelaySlot.DOOR))
        assertTrue(world.isGateOpen(RelayGate.PADLOCK, Era.PRESENT))
        assertTrue(world.isGateOpen(RelayGate.PADLOCK, Era.FUTURE))
    }

    @Test
    fun vaultHoldsOneItemAndRefusesASecondCopyOnAnOccupiedDay() {
        var world = engine.start(RelayLevel.BRIDGE)
        world = world.run(RelayCommand.StoreInVault(Era.PRESENT, RelayPropId.PLANK))
        val full = engine.execute(world, RelayCommand.StoreInVault(Era.PRESENT, RelayPropId.PLANT))
        assertFalse(full.accepted)
        assertNotNull(full.message)
        // The plank is gone from today and tomorrow but still lies in yesterday's room: a second copy is refused there
        assertFalse(world.isPresent(RelayPropId.PLANK, Era.PRESENT))
        assertFalse(world.isPresent(RelayPropId.PLANK, Era.FUTURE))
        assertFalse(engine.execute(world, RelayCommand.DropFromVault(Era.PAST, RelaySlot.FLOOR)).accepted)
        // Putting it back where it came from always works
        world = world.run(RelayCommand.DropFromVault(Era.PRESENT, RelaySlot.FLOOR))
        assertEquals(null, world.vault)
    }

    @Test
    fun pouringNeedsASaplingInThePotConsumesWaterAndWatersThePot() {
        var world = engine.start(RelayLevel.HUB)
        // No sapling in yesterday's pot yet? There is: the pot is dry
        assertFalse(world.potWet[Era.PAST.ordinal])
        world = world.run(RelayCommand.PourWater(Era.PAST))
        assertTrue(world.potWet[Era.PAST.ordinal])
        assertEquals(RelayState.WATER_HALF, world.placement(RelayPropId.KETTLE, Era.PAST).state)
        assertEquals(RelayState.TREE, world.placement(RelayPropId.PLANT, Era.PRESENT).state)
        assertEquals(RelayState.GREEN, world.placement(RelayPropId.FRUIT, Era.PRESENT).state)
        assertEquals(RelayState.GOLDEN, world.placement(RelayPropId.FRUIT, Era.FUTURE).state)
        // Already watered
        assertFalse(engine.execute(world, RelayCommand.PourWater(Era.PAST)).accepted)
        // A frozen kettle cannot pour
        assertFalse(engine.execute(world, RelayCommand.PourWater(Era.FUTURE)).accepted)
    }
}
