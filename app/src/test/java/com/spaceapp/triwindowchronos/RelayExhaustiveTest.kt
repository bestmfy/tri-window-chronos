package com.spaceapp.triwindowchronos

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

/**
 * Exhaustive verification of the v2 relay rule engine, mirroring `tools/rules_model.py`'s `analyse()`:
 * full state-space enumeration for the four main rooms, necessity checks, HUB random-walk fuzzing with
 * hint + BFS fallback, and replaying each shortest winning sequence until the robot walks out.
 */
class RelayExhaustiveTest {
    private val engine = RelayEngine()

    private sealed interface Step {
        data class Cmd(val command: RelayCommand) : Step
        data object Thaw : Step
    }

    private data class Next(val step: Step, val world: RelayWorld)

    /** Canonical state key: level, props (placement + state per era), potWet, vault. */
    private data class Canon(
        val level: RelayLevel,
        val props: Map<RelayPropId, List<RelayPlacement>>,
        val potWet: List<Boolean>,
        val vault: RelayVaulted?,
    )

    private fun canon(world: RelayWorld): Canon = Canon(
        level = world.level,
        props = RelayPropId.entries.associateWith { id ->
            Era.entries.map { era -> world.placement(id, era) }
        },
        potWet = world.potWet.toList(),
        vault = world.vault,
    )

    /** Every RelayCommand the engine would accept in [world] (thaw is not a command). */
    private fun allCommands(world: RelayWorld): List<RelayCommand> {
        val commands = mutableListOf<RelayCommand>()
        for (era in Era.entries) {
            for (prop in RelayPropId.entries) {
                for (slot in RelaySlot.entries) {
                    if (engine.canMove(world, era, prop, slot)) {
                        commands += RelayCommand.MoveProp(era, prop, slot)
                    }
                }
                val placement = world.placement(prop, era)
                if (world.vault == null && placement.isPresent &&
                    (prop != RelayPropId.PLANT || placement.state == RelayState.SAPLING)
                ) {
                    commands += RelayCommand.StoreInVault(era, prop)
                }
            }
            val kettle = world.placement(RelayPropId.KETTLE, era)
            val plant = world.placement(RelayPropId.PLANT, era)
            val liquidWater = kettle.isPresent &&
                (kettle.state == RelayState.WATER_FULL || kettle.state == RelayState.WATER_HALF)
            if (liquidWater && plant.location == RelaySlot.POT && plant.state == RelayState.SAPLING &&
                !world.potWet[era.ordinal]
            ) {
                commands += RelayCommand.PourWater(era)
            }
            for (slot in RelaySlot.entries) {
                if (engine.canDrop(world, era, slot)) {
                    commands += RelayCommand.DropFromVault(era, slot)
                }
            }
        }
        return commands
    }

    private fun thawPending(world: RelayWorld): Boolean {
        val key = world.placement(RelayPropId.KEY, Era.PAST)
        return key.location == RelaySlot.HEARTH && key.state == RelayState.KEY_FROZEN
    }

    private fun transitions(
        world: RelayWorld,
        allowVault: Boolean = true,
        allowThaw: Boolean = true,
    ): List<Next> {
        val out = mutableListOf<Next>()
        for (command in allCommands(world)) {
            if (!allowVault && (command is RelayCommand.StoreInVault || command is RelayCommand.DropFromVault)) continue
            val result = engine.execute(world, command)
            assertTrue("enumerated command refused: $command -> ${result.message}", result.accepted)
            out += Next(Step.Cmd(command), result.world)
        }
        if (allowThaw && thawPending(world)) {
            out += Next(Step.Thaw, engine.advance(world, Era.PAST, 1_500L))
        }
        return out
    }

    private fun applyStep(world: RelayWorld, step: Step): RelayWorld = when (step) {
        is Step.Cmd -> {
            val result = engine.execute(world, step.command)
            assertTrue("step refused: ${step.command} -> ${result.message}", result.accepted)
            result.world
        }
        Step.Thaw -> engine.advance(world, Era.PAST, 1_500L)
    }

    private data class Graph(
        val worlds: Map<Canon, RelayWorld>,
        val edges: Map<Canon, List<Canon>>,
    )

    /** BFS over the full transition set; fails if the reachable state space exceeds [maxStates]. */
    private fun explore(
        startWorld: RelayWorld,
        maxStates: Int,
        allowVault: Boolean = true,
        allowThaw: Boolean = true,
    ): Graph {
        val startKey = canon(startWorld)
        val worlds = linkedMapOf(startKey to startWorld)
        val edges = linkedMapOf<Canon, List<Canon>>()
        val queue = ArrayDeque<Canon>()
        queue.add(startKey)
        while (queue.isNotEmpty()) {
            val key = queue.removeFirst()
            val world = worlds.getValue(key)
            val successors = mutableListOf<Canon>()
            for (next in transitions(world, allowVault, allowThaw)) {
                val nextKey = canon(next.world)
                successors += nextKey
                if (nextKey !in worlds) {
                    if (worlds.size >= maxStates) {
                        throw AssertionError("${startWorld.level}: reachable states exceeded cap $maxStates")
                    }
                    worlds[nextKey] = next.world
                    queue.add(nextKey)
                }
            }
            edges[key] = successors
        }
        return Graph(worlds, edges)
    }

    /** Shortest winning sequence by BFS (thaw is one step), or null if no goal is reachable. */
    private fun shortest(
        startWorld: RelayWorld,
        maxStates: Int,
        allowVault: Boolean = true,
        allowThaw: Boolean = true,
    ): List<Step>? {
        if (startWorld.allGatesOpen) return emptyList()
        val startKey = canon(startWorld)
        val worlds = hashMapOf(startKey to startWorld)
        val parent = hashMapOf<Canon, Pair<Canon, Step>?>(startKey to null)
        val queue = ArrayDeque<Canon>()
        queue.add(startKey)
        var goalKey: Canon? = null
        while (queue.isNotEmpty() && goalKey == null) {
            val key = queue.removeFirst()
            val world = worlds.getValue(key)
            for (next in transitions(world, allowVault, allowThaw)) {
                val nextKey = canon(next.world)
                if (nextKey in parent) continue
                parent[nextKey] = key to next.step
                if (parent.size > maxStates) {
                    throw AssertionError("${startWorld.level}: shortest BFS exceeded cap $maxStates")
                }
                if (next.world.allGatesOpen) {
                    goalKey = nextKey
                    break
                }
                worlds[nextKey] = next.world
                queue.add(nextKey)
            }
        }
        var cursor = goalKey ?: return null
        val steps = ArrayDeque<Step>()
        while (true) {
            val entry = parent[cursor] ?: break
            steps.addFirst(entry.second)
            cursor = entry.first
        }
        return steps.toList()
    }

    /** True if a goal state is reachable; fails if the search exceeds [cap] distinct states. */
    private fun canReachGoal(
        startWorld: RelayWorld,
        cap: Int,
        allowVault: Boolean = true,
        allowThaw: Boolean = true,
    ): Boolean {
        if (startWorld.allGatesOpen) return true
        val startKey = canon(startWorld)
        val seen = hashSetOf(startKey)
        val queue = ArrayDeque<RelayWorld>()
        queue.add(startWorld)
        while (queue.isNotEmpty()) {
            val world = queue.removeFirst()
            for (next in transitions(world, allowVault, allowThaw)) {
                if (next.world.allGatesOpen) return true
                val key = canon(next.world)
                if (seen.add(key)) {
                    if (seen.size > cap) {
                        throw AssertionError("${startWorld.level}: BFS exceeded cap $cap states")
                    }
                    queue.add(next.world)
                }
            }
        }
        return false
    }

    private fun solveByHints(startWorld: RelayWorld, maxSteps: Int = 400): Boolean {
        var world = startWorld
        var steps = 0
        while (!world.allGatesOpen && !world.won && steps < maxSteps) {
            steps++
            val hint = engine.hint(world)
            if (hint?.command != null) {
                val result = engine.execute(world, hint.command)
                if (!result.accepted) return false
                world = result.world
            } else {
                world = engine.advance(world, hint?.era ?: world.robotEra, 200L)
            }
        }
        return world.allGatesOpen || world.won
    }

    private val commandUniverse: List<RelayCommand> by lazy {
        buildList {
            for (era in Era.entries) {
                for (prop in RelayPropId.entries) {
                    for (slot in RelaySlot.entries) add(RelayCommand.MoveProp(era, prop, slot))
                    add(RelayCommand.StoreInVault(era, prop))
                }
                add(RelayCommand.PourWater(era))
                for (slot in RelaySlot.entries) add(RelayCommand.DropFromVault(era, slot))
            }
        }
    }

    @Test
    fun allCommandsCoversExactlyWhatTheEngineAccepts() {
        val samples = mutableListOf<RelayWorld>()
        for (level in RelayLevel.entries) samples += engine.start(level)
        samples += explore(engine.start(RelayLevel.TREE), 100_000).worlds.values
        for (world in samples) {
            val enumerated = allCommands(world).toSet()
            val accepted = commandUniverse.filter { engine.execute(world, it).accepted }.toSet()
            assertEquals("allCommands mismatch on ${world.level} (${world.props})", accepted, enumerated)
        }
    }

    @Test
    fun mainLevelsAreFullySolvableWithExpectedStateCountsAndDepths() {
        val expectedCounts = mapOf(
            RelayLevel.BRIDGE to 12204,
            RelayLevel.KETTLE to 534,
            RelayLevel.TREE to 430,
            RelayLevel.KEY to 2478,
        )
        val expectedDepths = mapOf(
            RelayLevel.BRIDGE to 2,
            RelayLevel.KETTLE to 3,
            RelayLevel.TREE to 3,
            RelayLevel.KEY to 5,
        )
        for (level in expectedCounts.keys) {
            val start = engine.start(level)
            val graph = explore(start, 100_000)
            assertEquals("$level reachable state count", expectedCounts.getValue(level), graph.worlds.size)

            val stuck = graph.worlds.values.filterNot { solveByHints(it, maxSteps = 40) }
            assertTrue("$level hint chains failed in ${stuck.size} states. First ${stuck.firstOrNull()}", stuck.isEmpty())

            val reverse = hashMapOf<Canon, MutableList<Canon>>()
            for ((from, successors) in graph.edges) {
                for (to in successors) reverse.getOrPut(to) { mutableListOf() }.add(from)
            }
            val alive = graph.worlds.filterValues { it.allGatesOpen }.keys.toMutableSet()
            val queue = ArrayDeque<Canon>()
            queue.addAll(alive)
            while (queue.isNotEmpty()) {
                val key = queue.removeFirst()
                for (prev in reverse[key].orEmpty()) {
                    if (alive.add(prev)) queue.add(prev)
                }
            }
            val dead = graph.worlds.keys.filter { it !in alive }
            assertTrue(
                "$level has ${dead.size} soft-lock states (first: ${dead.firstOrNull()})",
                dead.isEmpty(),
            )

            val steps = shortest(start, 100_000)
            assertNotNull("$level has no winning sequence", steps)
            assertEquals("$level shortest winning length", expectedDepths.getValue(level), steps!!.size)
        }
    }

    @Test
    fun vaultIsNecessaryForKettleTreeAndKey() {
        for (level in listOf(RelayLevel.KETTLE, RelayLevel.TREE, RelayLevel.KEY)) {
            assertFalse(
                "$level should be unsolvable without vault commands",
                canReachGoal(engine.start(level), cap = 100_000, allowVault = false, allowThaw = true),
            )
        }
    }

    @Test
    fun thawIsNecessaryForKey() {
        assertFalse(
            "KEY should be unsolvable without the thaw transition",
            canReachGoal(engine.start(RelayLevel.KEY), cap = 100_000, allowVault = true, allowThaw = false),
        )
    }

    @Test
    fun hubRandomWalksAreAlwaysSolvable() {
        var bfsFallbacks = 0
        val runs = 1000
        for (run in 0 until runs) {
            val rng = Random(500_000L + run)
            var world = engine.start(RelayLevel.HUB)
            val length = 15 + rng.nextInt(40 - 15 + 1)
            repeat(length) {
                val next = transitions(world)
                if (next.isEmpty()) throw AssertionError("HUB run $run reached a state with no accepted command")
                world = next[rng.nextInt(next.size)].world
            }
            if (world.allGatesOpen) continue
            var solved = solveByHints(world)
            if (!solved) {
                bfsFallbacks++
                solved = canReachGoal(world, cap = 200_000)
            }
            assertTrue("HUB random walk $run (seed ${500_000 + run}) was not solvable", solved)
        }
        println("HUB fuzz: $bfsFallbacks of $runs end states required the BFS fallback")
    }

    @Test
    fun shortestSequencesReplayAndTheRobotWalksOut() {
        val expectedDepths = mapOf(
            RelayLevel.BRIDGE to 2,
            RelayLevel.KETTLE to 3,
            RelayLevel.TREE to 3,
            RelayLevel.KEY to 5,
        )
        val sequences = linkedMapOf<RelayLevel, List<Step>>()
        for ((level, depth) in expectedDepths) {
            val steps = shortest(engine.start(level), 100_000)
            assertNotNull("$level shortest sequence", steps)
            assertEquals("$level shortest length", depth, steps!!.size)
            sequences[level] = steps
        }
        // HUB shortest sequence (7 transitions), per DESIGN_MECHANICS.md; its full space is not enumerated here.
        sequences[RelayLevel.HUB] = listOf(
            Step.Cmd(RelayCommand.MoveProp(Era.PAST, RelayPropId.PLANK, RelaySlot.CHASM)),
            Step.Cmd(RelayCommand.StoreInVault(Era.PRESENT, RelayPropId.KEY)),
            Step.Cmd(RelayCommand.DropFromVault(Era.PAST, RelaySlot.HEARTH)),
            Step.Thaw,
            Step.Cmd(RelayCommand.MoveProp(Era.PRESENT, RelayPropId.KEY, RelaySlot.DOOR)),
            Step.Cmd(RelayCommand.StoreInVault(Era.PAST, RelayPropId.KETTLE)),
            Step.Cmd(RelayCommand.DropFromVault(Era.FUTURE, RelaySlot.PLATE)),
        )

        for ((level, steps) in sequences) {
            var world = engine.start(level)
            for (step in steps) world = applyStep(world, step)
            assertTrue("$level shortest sequence did not open all gates", world.allGatesOpen)
            var guard = 0
            while (!world.won && guard++ < 500) {
                world = engine.advance(world, world.robotEra, 200L)
            }
            assertTrue("$level did not win after the robot walked", world.won)
        }
    }
}
