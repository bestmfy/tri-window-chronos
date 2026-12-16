package com.spaceapp.triwindowchronos

/**
 * v2 "relay" rules — see DESIGN_MECHANICS.md.
 *
 * A direct port of the verified reference model `tools/rules_model.py` (L1–L4 exhaustively checked:
 * minimum solutions 2 / 3 / 3 / 5 actions, 0 soft-locks). The three rooms are three consecutive days of the
 * same house; the clockwork robot starts in yesterday's room and must pass today's and tomorrow's door.
 * Time only flows forward: an action changes the day it happens on and every later day, and each night the
 * touched things undergo their natural change (growth, evaporation, freezing, ripening).
 *
 * This file coexists with the legacy ChronosEngine.kt until the scene and window are migrated to it.
 */

/** The three days of the same house. */
enum class Era(val label: String) {
    PAST("昨天"),
    PRESENT("今天"),
    FUTURE("明天"),
}

enum class SoundCue {
    INTERACT,
    STAGE_COMPLETE,
    TRANSFER,
    REWRITE,
    WARNING,
    VICTORY,
    SPLASH,
    KNOCK,
    STEAM,
    ICE_CRACK,
    BELL,
    WOBBLE,
    GROW,
    DOOR_OPEN,
}

data class SoundEvent(val cue: SoundCue, val era: Era, val serial: Int)

private const val RELAY_THAW_MS = 1_500L
private const val RELAY_WALK_MS = 2_600L

enum class RelayPropId(val label: String) {
    PLANK("木板"),
    PLANT("幼苗"),
    FRUIT("果实"),
    KETTLE("水壶"),
    KEY("钥匙"),
}

enum class RelaySlot { ABSENT, FLOOR, POT, CHASM, PLATE, HEARTH, DOOR, ON_TREE }

enum class RelayState {
    NONE,
    SAPLING, TREE,
    GREEN, GOLDEN,
    WATER_FULL, WATER_HALF, WATER_EMPTY, ICE_FULL, ICE_HALF,
    KEY_FROZEN, KEY_THAWED,
}

data class RelayPlacement(
    val location: RelaySlot = RelaySlot.ABSENT,
    val state: RelayState = RelayState.NONE,
) {
    val isPresent: Boolean get() = location != RelaySlot.ABSENT
}

/** The single item held outside time, with the day it was taken from (it may always be put back there). */
data class RelayVaulted(val id: RelayPropId, val state: RelayState, val sourceEra: Era)

enum class RelayGate { CHASM, TREE, PLATE, PADLOCK }

enum class RelayLevel(val number: Int, val title: String, val goal: String) {
    BRIDGE(1, "断崖与木板", "帮发条小人走出明天的门"),
    KETTLE(2, "不干的水壶", "明天的踏板需要一壶满满的水"),
    TREE(3, "反悔的巨树", "让树消失，留下明天的金果"),
    KEY(4, "冰封的钥匙", "今天的门锁等着一把冻住的钥匙"),
    HUB(5, "时之枢纽", "最后一次，陪它走过三天");

    val isMainRoom: Boolean get() = this != HUB

    fun next(): RelayLevel {
        if (this == HUB) return BRIDGE
        val mains = mainRooms
        return mains[(mains.indexOf(this) + 1) % mains.size]
    }

    companion object {
        val mainRooms: List<RelayLevel> = entries.filter { it.isMainRoom }
    }
}

sealed interface RelayCommand {
    data class MoveProp(val era: Era, val propId: RelayPropId, val slot: RelaySlot) : RelayCommand
    data class StoreInVault(val era: Era, val propId: RelayPropId) : RelayCommand
    data class DropFromVault(val era: Era, val slot: RelaySlot) : RelayCommand
    data class PourWater(val era: Era) : RelayCommand
}

data class RelayResult(val world: RelayWorld, val accepted: Boolean, val message: String? = null)

/** [command] == null means "nothing to do but be in [era] and wait" (e.g. ice melting at yesterday's fire). */
data class RelayHint(val label: String, val command: RelayCommand?, val era: Era? = null)

// -------------------------------------------------------------------------------------------------------------
// Level definitions: which gates guard each day's door, which slots exist on each day, and the settled
// initial state (already including every overnight change that happened before the player arrived).
// -------------------------------------------------------------------------------------------------------------

private data class RelayLevelSpec(
    val gates: Map<Era, Set<RelayGate>>,
    val slots: Map<Era, Set<RelaySlot>>,
    val props: Map<RelayPropId, List<RelayPlacement>>,
    val potWet: List<Boolean> = listOf(false, false, false),
)

private object RelayLevels {
    private val F = RelayPlacement(RelaySlot.FLOOR)
    private val floor3 = listOf(F, F, F)
    private val potSapling3 = List(3) { RelayPlacement(RelaySlot.POT, RelayState.SAPLING) }
    private val kettle3 = listOf(
        RelayPlacement(RelaySlot.FLOOR, RelayState.WATER_FULL),
        RelayPlacement(RelaySlot.FLOOR, RelayState.WATER_HALF),
        RelayPlacement(RelaySlot.FLOOR, RelayState.ICE_HALF),
    )
    private val frozenKeyFromToday = listOf(
        RelayPlacement(),
        RelayPlacement(RelaySlot.FLOOR, RelayState.KEY_FROZEN),
        RelayPlacement(RelaySlot.FLOOR, RelayState.KEY_FROZEN),
    )

    val specs: Map<RelayLevel, RelayLevelSpec> = mapOf(
        // One house, three days: the chasm is part of the house and exists on every day; the pot and its
        // sapling exist on every day too. Yesterday's pot is dry (today still has a sapling); today's pot is
        // wet (left alone, the sapling grows into a tree in tomorrow's doorway).
        RelayLevel.BRIDGE to RelayLevelSpec(
            gates = mapOf(
                Era.PAST to setOf(RelayGate.CHASM),
                Era.PRESENT to setOf(RelayGate.CHASM),
                Era.FUTURE to setOf(RelayGate.CHASM, RelayGate.TREE),
            ),
            slots = mapOf(
                Era.PAST to setOf(RelaySlot.FLOOR, RelaySlot.CHASM, RelaySlot.POT),
                Era.PRESENT to setOf(RelaySlot.FLOOR, RelaySlot.CHASM, RelaySlot.POT),
                Era.FUTURE to setOf(RelaySlot.FLOOR, RelaySlot.CHASM, RelaySlot.POT),
            ),
            props = mapOf(
                RelayPropId.PLANK to floor3,
                RelayPropId.PLANT to listOf(
                    RelayPlacement(RelaySlot.POT, RelayState.SAPLING),
                    RelayPlacement(RelaySlot.POT, RelayState.SAPLING),
                    RelayPlacement(RelaySlot.POT, RelayState.TREE),
                ),
                RelayPropId.FRUIT to listOf(RelayPlacement(), RelayPlacement(), RelayPlacement(RelaySlot.ON_TREE, RelayState.GREEN)),
            ),
            potWet = listOf(false, true, false),
        ),
        RelayLevel.KETTLE to RelayLevelSpec(
            gates = mapOf(
                Era.PAST to setOf(RelayGate.CHASM),
                Era.PRESENT to setOf(RelayGate.CHASM),
                Era.FUTURE to setOf(RelayGate.CHASM, RelayGate.PLATE),
            ),
            slots = mapOf(
                Era.PAST to setOf(RelaySlot.FLOOR, RelaySlot.CHASM),
                Era.PRESENT to setOf(RelaySlot.FLOOR, RelaySlot.CHASM),
                Era.FUTURE to setOf(RelaySlot.FLOOR, RelaySlot.CHASM, RelaySlot.PLATE),
            ),
            props = mapOf(RelayPropId.PLANK to floor3, RelayPropId.KETTLE to kettle3),
        ),
        RelayLevel.TREE to RelayLevelSpec(
            gates = mapOf(Era.PRESENT to setOf(RelayGate.TREE), Era.FUTURE to setOf(RelayGate.TREE, RelayGate.PLATE)),
            slots = mapOf(
                Era.PAST to setOf(RelaySlot.FLOOR, RelaySlot.POT),
                Era.PRESENT to setOf(RelaySlot.FLOOR, RelaySlot.POT),
                Era.FUTURE to setOf(RelaySlot.FLOOR, RelaySlot.POT, RelaySlot.PLATE),
            ),
            // Yesterday's watered sapling is already a tree today (green fruit) and tomorrow (golden fruit).
            props = mapOf(
                RelayPropId.PLANT to listOf(
                    RelayPlacement(RelaySlot.POT, RelayState.SAPLING),
                    RelayPlacement(RelaySlot.POT, RelayState.TREE),
                    RelayPlacement(RelaySlot.POT, RelayState.TREE),
                ),
                RelayPropId.FRUIT to listOf(
                    RelayPlacement(),
                    RelayPlacement(RelaySlot.ON_TREE, RelayState.GREEN),
                    RelayPlacement(RelaySlot.ON_TREE, RelayState.GOLDEN),
                ),
            ),
            potWet = listOf(true, false, false),
        ),
        RelayLevel.KEY to RelayLevelSpec(
            gates = mapOf(
                Era.PAST to setOf(RelayGate.CHASM),
                Era.PRESENT to setOf(RelayGate.CHASM, RelayGate.PADLOCK),
                Era.FUTURE to setOf(RelayGate.CHASM),
            ),
            slots = mapOf(
                Era.PAST to setOf(RelaySlot.FLOOR, RelaySlot.CHASM, RelaySlot.HEARTH),
                Era.PRESENT to setOf(RelaySlot.FLOOR, RelaySlot.CHASM, RelaySlot.DOOR),
                Era.FUTURE to setOf(RelaySlot.FLOOR, RelaySlot.CHASM),
            ),
            props = mapOf(RelayPropId.PLANK to floor3, RelayPropId.KEY to frozenKeyFromToday),
        ),
        RelayLevel.HUB to RelayLevelSpec(
            gates = mapOf(
                Era.PAST to setOf(RelayGate.CHASM),
                Era.PRESENT to setOf(RelayGate.CHASM, RelayGate.PADLOCK, RelayGate.TREE),
                Era.FUTURE to setOf(RelayGate.CHASM, RelayGate.TREE, RelayGate.PLATE),
            ),
            slots = mapOf(
                Era.PAST to setOf(RelaySlot.FLOOR, RelaySlot.CHASM, RelaySlot.POT, RelaySlot.HEARTH),
                Era.PRESENT to setOf(RelaySlot.FLOOR, RelaySlot.CHASM, RelaySlot.POT, RelaySlot.DOOR),
                Era.FUTURE to setOf(RelaySlot.FLOOR, RelaySlot.CHASM, RelaySlot.POT, RelaySlot.PLATE),
            ),
            props = mapOf(
                RelayPropId.PLANK to floor3,
                RelayPropId.PLANT to potSapling3,
                RelayPropId.KETTLE to kettle3,
                RelayPropId.KEY to frozenKeyFromToday,
            ),
        ),
    )
}

data class RelayWorld internal constructor(
    val level: RelayLevel,
    /** Per-prop placement on each day; index = [Era.ordinal]. */
    val props: Map<RelayPropId, List<RelayPlacement>>,
    /** Whether the soil pot is wet on each day (watering belongs to the pot, not to the plant). */
    val potWet: List<Boolean>,
    val vault: RelayVaulted? = null,
    /** The day whose room the robot is standing in (it always stands in the earliest day it has not passed). */
    val robotEra: Era = Era.PAST,
    val robotWalkMs: Long = 0L,
    val thawMs: Long = 0L,
    val won: Boolean = false,
    val lastSound: SoundEvent? = null,
) {
    fun placement(id: RelayPropId, era: Era): RelayPlacement = props[id]?.get(era.ordinal) ?: RelayPlacement()

    fun isPresent(id: RelayPropId, era: Era): Boolean = placement(id, era).isPresent

    // A dry pot can grow its first fruit after the scene has been built.
    val sceneProps: Set<RelayPropId>
        get() = if (RelayPropId.PLANT in props) props.keys + RelayPropId.FRUIT else props.keys

    val gates: Map<Era, Set<RelayGate>> get() = RelayLevels.specs.getValue(level).gates

    fun slots(era: Era): Set<RelaySlot> = RelayLevels.specs.getValue(level).slots[era].orEmpty()

    fun isGateOpen(gate: RelayGate, era: Era): Boolean = when (gate) {
        RelayGate.CHASM -> placement(RelayPropId.PLANK, era).location == RelaySlot.CHASM
        RelayGate.TREE -> placement(RelayPropId.PLANT, era).state != RelayState.TREE
        RelayGate.PLATE -> isHeavyAt(era)
        RelayGate.PADLOCK -> placement(RelayPropId.KEY, era).location == RelaySlot.DOOR
    }

    fun isDayOpen(era: Era): Boolean = gates[era].orEmpty().all { isGateOpen(it, era) }

    /** True once every day's door is passable (the robot still has to walk through them). */
    val allGatesOpen: Boolean get() = Era.entries.all { isDayOpen(it) }

    private fun isHeavyAt(era: Era): Boolean {
        val kettle = placement(RelayPropId.KETTLE, era)
        if (kettle.location == RelaySlot.PLATE &&
            (kettle.state == RelayState.WATER_FULL || kettle.state == RelayState.ICE_FULL)
        ) {
            return true
        }
        val fruit = placement(RelayPropId.FRUIT, era)
        return fruit.location == RelaySlot.PLATE && fruit.state == RelayState.GOLDEN
    }
}

class RelayEngine {

    fun start(level: RelayLevel): RelayWorld {
        val spec = RelayLevels.specs.getValue(level)
        return RelayWorld(level = level, props = spec.props, potWet = spec.potWet)
    }

    fun execute(world: RelayWorld, command: RelayCommand): RelayResult {
        if (world.won) return RelayResult(world, accepted = false)
        return when (command) {
            is RelayCommand.MoveProp -> move(world, command.era, command.propId, command.slot)
            is RelayCommand.StoreInVault -> store(world, command.era, command.propId)
            is RelayCommand.DropFromVault -> drop(world, command.era, command.slot)
            is RelayCommand.PourWater -> pour(world, command.era)
        }
    }

    /** May [propId] (as it is on [era]) be placed on [slot] that day? */
    fun canMove(world: RelayWorld, era: Era, propId: RelayPropId, slot: RelaySlot): Boolean {
        val current = world.placement(propId, era)
        return current.isPresent && current.location != slot && slot in world.slots(era) &&
            targetAllowed(propId, current.state, slot)
    }

    /** Slots a prop in [state] may ever be placed on (before checking whether the slot exists that day). */
    fun allowedSlots(propId: RelayPropId, state: RelayState): Set<RelaySlot> = when (propId) {
        RelayPropId.PLANK -> setOf(RelaySlot.FLOOR, RelaySlot.CHASM)
        RelayPropId.KETTLE -> setOf(RelaySlot.FLOOR, RelaySlot.PLATE)
        RelayPropId.KEY -> setOf(RelaySlot.FLOOR, RelaySlot.HEARTH) +
            if (state == RelayState.KEY_THAWED) setOf(RelaySlot.DOOR) else emptySet()
        RelayPropId.PLANT -> if (state == RelayState.SAPLING) setOf(RelaySlot.FLOOR, RelaySlot.POT) else emptySet()
        RelayPropId.FRUIT -> setOf(RelaySlot.FLOOR, RelaySlot.PLATE)
    }

    /** May the vaulted item be placed on [slot] on [era] right now? */
    fun canDrop(world: RelayWorld, era: Era, slot: RelaySlot): Boolean {
        val vaulted = world.vault ?: return false
        if (world.isPresent(vaulted.id, era) && era != vaulted.sourceEra) return false
        val state = stateOnDrop(vaulted, era)
        return slot in world.slots(era) && targetAllowed(vaulted.id, state, slot)
    }

    /**
     * Advances the only two things that take time: the instant reaction (ice melting at yesterday's fire) and
     * the robot walking through a day whose door is open.
     */
    fun advance(world: RelayWorld, activeEra: Era?, elapsedMs: Long): RelayWorld {
        if (world.won || activeEra == null || elapsedMs <= 0L) return world
        var w = world

        val key = w.placement(RelayPropId.KEY, activeEra)
        if (activeEra == Era.PAST && key.location == RelaySlot.HEARTH && key.state == RelayState.KEY_FROZEN) {
            val thaw = w.thawMs + elapsedMs
            w = if (thaw >= RELAY_THAW_MS) {
                val list = w.props.getValue(RelayPropId.KEY).toMutableList()
                list[Era.PAST.ordinal] = key.copy(state = RelayState.KEY_THAWED)
                w.copy(props = w.props + (RelayPropId.KEY to list), thawMs = 0L)
                    .forward(setOf(RelayPropId.KEY), Era.PAST)
                    .sound(SoundCue.ICE_CRACK, Era.PAST)
            } else {
                w.copy(thawMs = thaw)
            }
        } else if (w.thawMs != 0L) {
            w = w.copy(thawMs = 0L)
        }

        if (w.isDayOpen(w.robotEra)) {
            val walk = w.robotWalkMs + elapsedMs
            w = when {
                walk < RELAY_WALK_MS -> w.copy(robotWalkMs = walk)
                w.robotEra == Era.FUTURE -> w.copy(robotWalkMs = RELAY_WALK_MS, won = true).sound(SoundCue.VICTORY, Era.FUTURE)
                else -> {
                    val nextDay = Era.entries[w.robotEra.ordinal + 1]
                    w.copy(robotEra = nextDay, robotWalkMs = 0L).sound(SoundCue.DOOR_OPEN, nextDay)
                }
            }
        } else if (w.robotWalkMs != 0L) {
            w = w.copy(robotWalkMs = 0L)
        }
        return w
    }

    // ---------------------------------------------------------------------------------------------------------
    // Commands
    // ---------------------------------------------------------------------------------------------------------

    private fun move(world: RelayWorld, era: Era, propId: RelayPropId, slot: RelaySlot): RelayResult {
        val current = world.placement(propId, era)
        if (!current.isPresent || current.location == slot) return RelayResult(world, accepted = false)
        if (!canMove(world, era, propId, slot)) {
            return RelayResult(world.sound(SoundCue.WARNING, era), false, rejectionFor(propId, current.state, slot, era))
        }
        val list = world.props.getValue(propId).toMutableList()
        list[era.ordinal] = current.copy(location = slot)
        val next = world.copy(props = world.props + (propId to list)).forward(setOf(propId), era)
        val rewrite = propId == RelayPropId.PLANT && current.location == RelaySlot.POT
        val cue = when {
            rewrite -> SoundCue.REWRITE
            slot == RelaySlot.CHASM || slot == RelaySlot.DOOR || (slot == RelaySlot.PLATE && next.isGateOpen(RelayGate.PLATE, era)) ->
                SoundCue.STAGE_COMPLETE
            else -> SoundCue.INTERACT
        }
        val message = when {
            rewrite && next.vault?.id == RelayPropId.FRUIT -> "树消失了。保管箱里的果实还在。"
            rewrite && world.level == RelayLevel.TREE -> "树消失了，果实也消失了。把幼苗种回去就能再试。"
            rewrite -> "幼苗离开了花盆，明天的门前再也没有树了。"
            slot == RelaySlot.CHASM && era == Era.PAST -> "你只搭了一座桥，三天都有了路。"
            slot == RelaySlot.CHASM -> "木板架上了断崖，桥会一直留在这里。"
            slot == RelaySlot.DOOR -> "锁开了，之后的日子门都开着。"
            slot == RelaySlot.PLATE && next.isGateOpen(RelayGate.PLATE, era) -> "够重，踏板压下去了。"
            slot == RelaySlot.PLATE -> "太轻了，踏板纹丝不动。"
            else -> null
        }
        return RelayResult(next.sound(cue, era), true, message)
    }

    private fun store(world: RelayWorld, era: Era, propId: RelayPropId): RelayResult {
        val current = world.placement(propId, era)
        if (!current.isPresent) return RelayResult(world, accepted = false)
        if (propId == RelayPropId.PLANT && current.state != RelayState.SAPLING) {
            return RelayResult(world.sound(SoundCue.WARNING, era), false, "树已经长成，挪不动了。")
        }
        val existing = world.vault
        if (existing != null) {
            return RelayResult(
                world.sound(SoundCue.WARNING, era),
                false,
                "保管箱里已经有「${existing.id.label}」了，先把它放回「${existing.sourceEra.label}」或别的日子。",
            )
        }
        val list = world.props.getValue(propId).toMutableList()
        for (e in era.ordinal..2) list[e] = RelayPlacement()
        val next = world
            .copy(props = world.props + (propId to list), vault = RelayVaulted(propId, current.state, era))
            .settleFruit(era, plantTouched = propId == RelayPropId.PLANT)
        return RelayResult(
            next.sound(SoundCue.TRANSFER, era),
            true,
            "「${labelOf(propId, current.state)}」存进了保管箱（1/1），它不再随时间变化。",
        )
    }

    private fun drop(world: RelayWorld, era: Era, slot: RelaySlot): RelayResult {
        val vaulted = world.vault ?: return RelayResult(world, accepted = false)
        if (!canDrop(world, era, slot)) {
            val message = if (world.isPresent(vaulted.id, era) && era != vaulted.sourceEra) {
                "「${era.label}」已经有一件「${vaulted.id.label}」了，放不进去——每个日子同一件东西只有一份。" +
                    "放回「${vaulted.sourceEra.label}」，或放到还没有它的日子。"
            } else {
                rejectionFor(vaulted.id, stateOnDrop(vaulted, era), slot, era)
            }
            return RelayResult(world.sound(SoundCue.WARNING, era), false, message)
        }
        val state = stateOnDrop(vaulted, era)
        val list = world.props.getValue(vaulted.id).toMutableList()
        list[era.ordinal] = RelayPlacement(slot, state)
        val next = world.copy(props = world.props + (vaulted.id to list), vault = null).forward(setOf(vaulted.id), era)
        val cue = when {
            slot == RelaySlot.CHASM || slot == RelaySlot.DOOR || (slot == RelaySlot.PLATE && next.isGateOpen(RelayGate.PLATE, era)) ->
                SoundCue.STAGE_COMPLETE
            else -> SoundCue.TRANSFER
        }
        return RelayResult(next.sound(cue, era), true, "「${labelOf(vaulted.id, state)}」放进了「${era.label}」。")
    }

    private fun pour(world: RelayWorld, era: Era): RelayResult {
        val kettle = world.placement(RelayPropId.KETTLE, era)
        if (!kettle.isPresent || waterOf(kettle.state) == 0 || kettle.state == RelayState.ICE_FULL || kettle.state == RelayState.ICE_HALF) {
            return RelayResult(world.sound(SoundCue.WARNING, era), false, "水壶里没有能倒出来的水（明天的水是冻住的）。")
        }
        val plant = world.placement(RelayPropId.PLANT, era)
        if (plant.state != RelayState.SAPLING || plant.location != RelaySlot.POT) {
            return RelayResult(
                world.sound(SoundCue.WARNING, era),
                false,
                "这里没有要浇水的东西——把水壶拎到有幼苗的花盆上方。",
            )
        }
        if (world.potWet[era.ordinal]) {
            return RelayResult(world.sound(SoundCue.WARNING, era), false, "花盆已经浇过水了，等它过夜长成。")
        }
        val left = waterOf(kettle.state) - 1
        val list = world.props.getValue(RelayPropId.KETTLE).toMutableList()
        list[era.ordinal] = kettle.copy(state = kettleState(left, frozen = false))
        val wet = world.potWet.toMutableList().also { it[era.ordinal] = true }
        val next = world
            .copy(props = world.props + (RelayPropId.KETTLE to list), potWet = wet)
            .forward(setOf(RelayPropId.KETTLE, RelayPropId.PLANT), era)
        val message = if (left == 1) "花盆浇湿了；水壶里还剩半壶水。" else "花盆浇湿了；水壶空了。"
        return RelayResult(next.sound(SoundCue.SPLASH, era), true, message)
    }

    // ---------------------------------------------------------------------------------------------------------
    // Forward causality
    // ---------------------------------------------------------------------------------------------------------

    /**
     * Propagates ONLY the props touched by an action on [fromEra] to later days (every other prop keeps its
     * settled state), applying each night's natural change, then re-derives the fruit.
     */
    private fun RelayWorld.forward(propIds: Set<RelayPropId>, fromEra: Era): RelayWorld {
        var lists = props
        for (e in fromEra.ordinal + 1..2) {
            for (id in propIds) {
                val list = lists[id] ?: continue
                val previous = list[e - 1]
                val raw = when (id) {
                    RelayPropId.PLANK, RelayPropId.KEY, RelayPropId.FRUIT -> previous
                    RelayPropId.KETTLE -> previous.copy(state = kettleState(overnightWater(waterOf(previous.state), e), frozen = e == 2 && waterOf(previous.state) > 0))
                    RelayPropId.PLANT -> if (previous.state == RelayState.SAPLING && previous.location == RelaySlot.POT && potWet[e - 1]) {
                        previous.copy(state = RelayState.TREE)
                    } else {
                        previous
                    }
                }
                // The hearth exists only in yesterday: anything left on it lies on the floor in later days
                val next = if (raw.location == RelaySlot.HEARTH && e != Era.PAST.ordinal) {
                    raw.copy(location = RelaySlot.FLOOR)
                } else {
                    raw
                }
                if (next != list[e]) {
                    lists = lists + (id to list.toMutableList().also { it[e] = next })
                }
            }
        }
        return copy(props = lists).settleFruit(fromEra, plantTouched = RelayPropId.PLANT in propIds)
    }

    /**
     * Fruit state from [fromEra] on.
     * - A plant action is a REWRITE: fruit on later days without a tree is erased (unless it sits in the Vault).
     * - Other actions never erase a picked fruit; they only keep the on-tree fruit consistent and let a tree bear
     *   a new fruit when no fruit exists anywhere else.
     */
    private fun RelayWorld.settleFruit(fromEra: Era, plantTouched: Boolean): RelayWorld {
        val plant = props[RelayPropId.PLANT] ?: return this
        val fruit = (props[RelayPropId.FRUIT] ?: List(3) { RelayPlacement() }).toMutableList()
        fun existsElsewhere(e: Int): Boolean =
            vault?.id == RelayPropId.FRUIT || (0..2).any { it != e && fruit[it].isPresent }
        for (e in fromEra.ordinal..2) {
            val tree = plant[e].state == RelayState.TREE
            val location = fruit[e].location
            when {
                !tree -> if (location == RelaySlot.ON_TREE || plantTouched) fruit[e] = RelayPlacement()
                e > fromEra.ordinal && fruit[e - 1].location == RelaySlot.ON_TREE -> {
                    val ripeness = if (fruit[e - 1].state == RelayState.GREEN) RelayState.GOLDEN else fruit[e - 1].state
                    fruit[e] = RelayPlacement(RelaySlot.ON_TREE, ripeness)
                }
                location == RelaySlot.ON_TREE -> Unit
                location == RelaySlot.ABSENT && !existsElsewhere(e) -> fruit[e] = RelayPlacement(RelaySlot.ON_TREE, RelayState.GREEN)
            }
        }
        return copy(props = props + (RelayPropId.FRUIT to fruit))
    }

    // ---------------------------------------------------------------------------------------------------------
    // Hints (the "提示" button and the fuzz test's constructive solver — never shown automatically)
    // ---------------------------------------------------------------------------------------------------------

    /** The single next step worth trying, or null when the player only has to wait (robot walking, ice melting). */
    fun hint(world: RelayWorld): RelayHint? {
        if (world.won || world.allGatesOpen) return null
        val vaulted = world.vault
        if (vaulted != null) {
            // A vaulted fruit is there to survive the coming rewrite: deal with the tree before taking it out
            if (vaulted.id == RelayPropId.FRUIT && treeBlocks(world)) return uprootSapling(world)
            vaultHint(world, vaulted)?.let { return it }
            return RelayHint(
                "把保管箱里的「${vaulted.id.label}」放回「${vaulted.sourceEra.label}」",
                RelayCommand.DropFromVault(vaulted.sourceEra, RelaySlot.FLOOR),
            )
        }
        return when (world.level) {
            RelayLevel.BRIDGE -> hintBridge(world)
            RelayLevel.KETTLE -> hintKettle(world)
            RelayLevel.TREE -> hintTree(world)
            RelayLevel.KEY -> hintKey(world)
            RelayLevel.HUB -> hintHub(world)
        }
    }

    private fun vaultHint(world: RelayWorld, v: RelayVaulted): RelayHint? = when (v.id) {
        RelayPropId.PLANK -> {
            val day = Era.entries.firstOrNull { era ->
                RelayGate.CHASM in world.gates[era].orEmpty() && !world.isGateOpen(RelayGate.CHASM, era) &&
                    !world.isPresent(RelayPropId.PLANK, era) && RelaySlot.CHASM in world.slots(era)
            }
            day?.let { RelayHint("把木板架上「${it.label}」的断崖", RelayCommand.DropFromVault(it, RelaySlot.CHASM)) }
        }
        RelayPropId.KETTLE -> vaultKettleHint(world, v)
        RelayPropId.FRUIT -> {
            val day = listOf(Era.FUTURE, Era.PRESENT).firstOrNull { era ->
                RelayGate.PLATE in world.gates[era].orEmpty() && !world.isGateOpen(RelayGate.PLATE, era) &&
                    !world.isPresent(RelayPropId.FRUIT, era) && RelaySlot.PLATE in world.slots(era)
            }
            if (day != null && v.state == RelayState.GOLDEN) {
                RelayHint("把金果压上「${day.label}」的踏板", RelayCommand.DropFromVault(day, RelaySlot.PLATE))
            } else {
                null
            }
        }
        RelayPropId.KEY -> when {
            v.state == RelayState.KEY_FROZEN && !world.isPresent(RelayPropId.KEY, Era.PAST) &&
                RelaySlot.HEARTH in world.slots(Era.PAST) ->
                RelayHint("把冰封钥匙放到昨天的烤架上", RelayCommand.DropFromVault(Era.PAST, RelaySlot.HEARTH))
            v.state == RelayState.KEY_THAWED -> {
                val day = listOf(Era.PRESENT, Era.FUTURE).firstOrNull { era ->
                    RelayGate.PADLOCK in world.gates[era].orEmpty() && !world.isGateOpen(RelayGate.PADLOCK, era) &&
                        !world.isPresent(RelayPropId.KEY, era) && RelaySlot.DOOR in world.slots(era)
                }
                day?.let { RelayHint("用金钥匙开「${it.label}」的门锁", RelayCommand.DropFromVault(it, RelaySlot.DOOR)) }
            }
            else -> null
        }
        RelayPropId.PLANT -> vaultPlantHint(world, v)
    }

    /**
     * Where to drop a vaulted kettle: on a weight plate if it is full and a plate is still open;
     * otherwise bring water to yesterday's pot when the pot is dry and has a sapling waiting.
     */
    private fun vaultKettleHint(world: RelayWorld, v: RelayVaulted): RelayHint? {
        if (isHeavyKettle(v.state)) {
            val day = listOf(Era.FUTURE, Era.PRESENT).firstOrNull { era ->
                RelayGate.PLATE in world.gates[era].orEmpty() && !world.isGateOpen(RelayGate.PLATE, era) &&
                    !world.isPresent(RelayPropId.KETTLE, era) && RelaySlot.PLATE in world.slots(era)
            }
            if (day != null) return RelayHint("把满水壶压上「${day.label}」的踏板", RelayCommand.DropFromVault(day, RelaySlot.PLATE))
        }
        // Any water counts, even frozen: dropped into yesterday it thaws into liquid water
        if (waterOf(v.state) > 0 &&
            !world.isPresent(RelayPropId.KETTLE, Era.PAST) && RelaySlot.POT in world.slots(Era.PAST) &&
            !world.potWet[Era.PAST.ordinal] && hasSaplingInPot(world, Era.PAST)
        ) {
            return RelayHint("把水壶带到昨天，浇昨天的花盆", RelayCommand.DropFromVault(Era.PAST, RelaySlot.FLOOR))
        }
        return null
    }

    /** Where to drop a vaulted sapling: into yesterday's pot when yesterday has none, else on today's floor. */
    private fun vaultPlantHint(world: RelayWorld, v: RelayVaulted): RelayHint? {
        if (RelaySlot.POT in world.slots(Era.PAST) && !world.isPresent(RelayPropId.PLANT, Era.PAST)) {
            return RelayHint("把幼苗种回昨天的花盆", RelayCommand.DropFromVault(Era.PAST, RelaySlot.POT))
        }
        val day = listOf(Era.PRESENT, Era.FUTURE).firstOrNull { era -> !world.isPresent(RelayPropId.PLANT, era) }
        if (day != null) {
            val slot = if (RelaySlot.POT in world.slots(day) && !world.potWet[day.ordinal]) RelaySlot.POT else RelaySlot.FLOOR
            if (engineCanDrop(world, day, slot)) {
                return RelayHint("把幼苗放进「${day.label}」", RelayCommand.DropFromVault(day, slot))
            }
        }
        return null
    }

    private fun engineCanDrop(world: RelayWorld, era: Era, slot: RelaySlot): Boolean = canDrop(world, era, slot)

    private fun hasSaplingInPot(world: RelayWorld, era: Era): Boolean =
        world.placement(RelayPropId.PLANT, era).let { it.state == RelayState.SAPLING && it.location == RelaySlot.POT }

    private fun isHeavyKettle(state: RelayState): Boolean = state == RelayState.WATER_FULL || state == RelayState.ICE_FULL

    private fun isLiquidWater(state: RelayState): Boolean = state == RelayState.WATER_FULL || state == RelayState.WATER_HALF

    private fun hasFullKettle(world: RelayWorld): Boolean =
        Era.entries.any { isHeavyKettle(world.placement(RelayPropId.KETTLE, it).state) }

    private fun hintBridge(world: RelayWorld): RelayHint? {
        layPlankForClosedChasm(world)?.let { return it }
        if (!world.isGateOpen(RelayGate.TREE, Era.FUTURE)) {
            val plant = world.placement(RelayPropId.PLANT, Era.PRESENT)
            if (plant.state == RelayState.SAPLING && plant.location == RelaySlot.POT) {
                return RelayHint("把幼苗挪出花盆，别让它明早长成树", RelayCommand.MoveProp(Era.PRESENT, RelayPropId.PLANT, RelaySlot.FLOOR))
            }
            val yesterday = world.placement(RelayPropId.PLANT, Era.PAST)
            if (yesterday.state == RelayState.SAPLING && yesterday.location == RelaySlot.POT) {
                return RelayHint("把昨天的幼苗挪出花盆，别让它明早长成树", RelayCommand.MoveProp(Era.PAST, RelayPropId.PLANT, RelaySlot.FLOOR))
            }
        }
        return null
    }

    private fun hintKettle(world: RelayWorld): RelayHint? {
        layPlankForClosedChasm(world)?.let { return it }
        if (!world.isGateOpen(RelayGate.PLATE, Era.FUTURE)) {
            val kettle = world.placement(RelayPropId.KETTLE, Era.FUTURE)
            return when {
                kettle.location == RelaySlot.PLATE ->
                    RelayHint("把压着踏板的水壶拿开", RelayCommand.MoveProp(Era.FUTURE, RelayPropId.KETTLE, RelaySlot.FLOOR))
                isHeavyKettle(kettle.state) ->
                    RelayHint("把满水壶压上明天的踏板", RelayCommand.MoveProp(Era.FUTURE, RelayPropId.KETTLE, RelaySlot.PLATE))
                else -> fetchHeavy(world)
            }
        }
        return null
    }

    /** Is a tree standing in a doorway on any day? */
    private fun treeBlocks(world: RelayWorld): Boolean =
        listOf(Era.PRESENT, Era.FUTURE).any { RelayGate.TREE in world.gates[it].orEmpty() && !world.isGateOpen(RelayGate.TREE, it) }

    private fun hintTree(world: RelayWorld): RelayHint? {
        val fruitTomorrow = world.placement(RelayPropId.FRUIT, Era.FUTURE)
        if (treeBlocks(world)) {
            // The fruit has to be safe BEFORE the tree is removed, or the rewrite erases it.
            if (fruitTomorrow.isPresent && fruitTomorrow.state == RelayState.GOLDEN) {
                return RelayHint("先把明天的金果存进保管箱", RelayCommand.StoreInVault(Era.FUTURE, RelayPropId.FRUIT))
            }
            uprootSapling(world)?.let { return it }
            return null
        }
        if (!world.isGateOpen(RelayGate.PLATE, Era.FUTURE)) {
            if (fruitTomorrow.isPresent && fruitTomorrow.state == RelayState.GOLDEN) {
                return RelayHint("把金果放到明天的踏板上", RelayCommand.MoveProp(Era.FUTURE, RelayPropId.FRUIT, RelaySlot.PLATE))
            }
            return goldenFruitPlan(world)
        }
        return null
    }

    private fun hintKey(world: RelayWorld): RelayHint? {
        openPadlock(world)?.let { return it }
        layPlankForClosedChasm(world)?.let { return it }
        return null
    }

    private fun hintHub(world: RelayWorld): RelayHint? {
        layPlankForClosedChasm(world)?.let { return it }
        openPadlock(world)?.let { return it }
        if (treeBlocks(world)) {
            val fruitTomorrow = world.placement(RelayPropId.FRUIT, Era.FUTURE)
            val canWeigh = hasFullKettle(world)
            // Keep tomorrow's golden fruit only if it is the only way left to weigh the plate
            if (!canWeigh && fruitTomorrow.isPresent && fruitTomorrow.state == RelayState.GOLDEN) {
                return RelayHint("先把明天的金果存进保管箱", RelayCommand.StoreInVault(Era.FUTURE, RelayPropId.FRUIT))
            }
            // Without a full kettle the golden fruit is still needed: grow it before removing the tree
            if (!canWeigh) goldenFruitPlan(world)?.let { return it }
            uprootSapling(world)?.let { return it }
        }
        if (!world.isGateOpen(RelayGate.PLATE, Era.FUTURE)) {
            val kettle = world.placement(RelayPropId.KETTLE, Era.FUTURE)
            val fruit = world.placement(RelayPropId.FRUIT, Era.FUTURE)
            when {
                kettle.location == RelaySlot.PLATE ->
                    return RelayHint("把压着踏板的水壶拿开", RelayCommand.MoveProp(Era.FUTURE, RelayPropId.KETTLE, RelaySlot.FLOOR))
                fruit.location == RelaySlot.PLATE ->
                    return RelayHint("把压着踏板的青果拿开", RelayCommand.MoveProp(Era.FUTURE, RelayPropId.FRUIT, RelaySlot.FLOOR))
            }
            if (isHeavyKettle(kettle.state)) {
                return RelayHint("把满水壶压上明天的踏板", RelayCommand.MoveProp(Era.FUTURE, RelayPropId.KETTLE, RelaySlot.PLATE))
            }
            if (fruit.isPresent && fruit.state == RelayState.GOLDEN) {
                return RelayHint("把金果压上明天的踏板", RelayCommand.MoveProp(Era.FUTURE, RelayPropId.FRUIT, RelaySlot.PLATE))
            }
            for (era in listOf(Era.PAST, Era.PRESENT)) {
                val k = world.placement(RelayPropId.KETTLE, era)
                if (k.isPresent && isHeavyKettle(k.state)) {
                    return RelayHint("把「${era.label}」的满水壶存进保管箱", RelayCommand.StoreInVault(era, RelayPropId.KETTLE))
                }
            }
            for (era in listOf(Era.PAST, Era.PRESENT)) {
                val f = world.placement(RelayPropId.FRUIT, era)
                if (f.isPresent && f.state == RelayState.GOLDEN) {
                    return RelayHint("把「${era.label}」的金果存进保管箱", RelayCommand.StoreInVault(era, RelayPropId.FRUIT))
                }
            }
            return goldenFruitPlan(world)
        }
        return null
    }

    /**
     * No heavy object exists any more: grow a golden fruit. A tree only bears a golden fruit when it grew
     * from a wet pot in yesterday, so first put a sapling in yesterday's pot, then water yesterday's pot.
     */
    private fun goldenFruitPlan(world: RelayWorld): RelayHint? {
        val inPast = world.placement(RelayPropId.PLANT, Era.PAST)
        if (!(inPast.state == RelayState.SAPLING && inPast.location == RelaySlot.POT)) {
            if (inPast.isPresent && inPast.state == RelayState.SAPLING && RelaySlot.POT in world.slots(Era.PAST)) {
                return RelayHint("把昨天的幼苗种回花盆", RelayCommand.MoveProp(Era.PAST, RelayPropId.PLANT, RelaySlot.POT))
            }
            val source = Era.entries.firstOrNull { era ->
                world.placement(RelayPropId.PLANT, era).let { it.isPresent && it.state == RelayState.SAPLING }
            }
            if (source != null && RelaySlot.POT in world.slots(Era.PAST)) {
                return RelayHint("把「${source.label}」的幼苗存进保管箱", RelayCommand.StoreInVault(source, RelayPropId.PLANT))
            }
            return null
        }
        if (!world.potWet[Era.PAST.ordinal]) {
            val kettle = world.placement(RelayPropId.KETTLE, Era.PAST)
            if (kettle.isPresent && isLiquidWater(kettle.state)) {
                return RelayHint("用昨天的水壶给花盆浇水", RelayCommand.PourWater(Era.PAST))
            }
            val source = Era.entries.firstOrNull { era ->
                era != Era.PAST && world.placement(RelayPropId.KETTLE, era).let { it.isPresent && waterOf(it.state) > 0 }
            } ?: return null
            return RelayHint("把「${source.label}」的水壶存进保管箱", RelayCommand.StoreInVault(source, RelayPropId.KETTLE))
        }
        // A wet pot with a sapling only grows when the plant is carried across a night again: store and replant it.
        return RelayHint("把昨天的幼苗存进保管箱，再种回花盆让它长成树", RelayCommand.StoreInVault(Era.PAST, RelayPropId.PLANT))
    }

    /** Lays the plank on the earliest day whose chasm is still open (so the bridge carries forward to later days). */
    private fun layPlankForClosedChasm(world: RelayWorld): RelayHint? {
        val day = Era.entries.firstOrNull { era ->
            RelayGate.CHASM in world.gates[era].orEmpty() && !world.isGateOpen(RelayGate.CHASM, era) &&
                RelaySlot.CHASM in world.slots(era)
        } ?: return null
        return layPlank(world, day)
    }

    /** Lays the plank on [day]'s chasm if the plank is in that room, otherwise fetches it into the Vault. */
    private fun layPlank(world: RelayWorld, day: Era): RelayHint? {
        val plank = world.placement(RelayPropId.PLANK, day)
        if (plank.isPresent && RelaySlot.CHASM in world.slots(day)) {
            return RelayHint("把木板架上「${day.label}」的断崖", RelayCommand.MoveProp(day, RelayPropId.PLANK, RelaySlot.CHASM))
        }
        val source = Era.entries.firstOrNull { world.isPresent(RelayPropId.PLANK, it) } ?: return null
        return RelayHint("先把木板存进保管箱", RelayCommand.StoreInVault(source, RelayPropId.PLANK))
    }

    /** Moves the sapling out of the pot on the earliest day it is still a sapling. */
    private fun uprootSapling(world: RelayWorld): RelayHint? {
        val day = Era.entries.firstOrNull { era ->
            world.placement(RelayPropId.PLANT, era).let { it.state == RelayState.SAPLING && it.location == RelaySlot.POT }
        } ?: return null
        return RelayHint("把「${day.label}」的幼苗移出花盆", RelayCommand.MoveProp(day, RelayPropId.PLANT, RelaySlot.FLOOR))
    }

    private fun fetchHeavy(world: RelayWorld): RelayHint? {
        val kettleDay = Era.entries.firstOrNull { era ->
            world.placement(RelayPropId.KETTLE, era).state == RelayState.WATER_FULL
        }
        if (kettleDay != null) {
            return RelayHint("把「${kettleDay.label}」的满水壶存进保管箱", RelayCommand.StoreInVault(kettleDay, RelayPropId.KETTLE))
        }
        return null
    }

    private fun openPadlock(world: RelayWorld): RelayHint? {
        if (world.isGateOpen(RelayGate.PADLOCK, Era.PRESENT)) return null
        val yesterday = world.placement(RelayPropId.KEY, Era.PAST)
        val today = world.placement(RelayPropId.KEY, Era.PRESENT)
        val tomorrow = world.placement(RelayPropId.KEY, Era.FUTURE)
        return when {
            today.isPresent && today.state == RelayState.KEY_THAWED && today.location != RelaySlot.DOOR ->
                RelayHint("用金钥匙开今天的门锁", RelayCommand.MoveProp(Era.PRESENT, RelayPropId.KEY, RelaySlot.DOOR))
            yesterday.location == RelaySlot.HEARTH && yesterday.state == RelayState.KEY_FROZEN ->
                RelayHint("切到「昨天」，等壁炉把冰化开", command = null, era = Era.PAST)
            yesterday.isPresent && yesterday.state == RelayState.KEY_FROZEN ->
                RelayHint("把钥匙放到昨天的烤架上", RelayCommand.MoveProp(Era.PAST, RelayPropId.KEY, RelaySlot.HEARTH))
            yesterday.isPresent && yesterday.state == RelayState.KEY_THAWED ->
                RelayHint("把昨天化开的金钥匙存进保管箱", RelayCommand.StoreInVault(Era.PAST, RelayPropId.KEY))
            today.isPresent && today.state == RelayState.KEY_FROZEN ->
                RelayHint("把今天的冰封钥匙存进保管箱", RelayCommand.StoreInVault(Era.PRESENT, RelayPropId.KEY))
            tomorrow.isPresent ->
                RelayHint("把明天的钥匙存进保管箱", RelayCommand.StoreInVault(Era.FUTURE, RelayPropId.KEY))
            else -> null
        }
    }

    // ---------------------------------------------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------------------------------------------

    private fun targetAllowed(propId: RelayPropId, state: RelayState, slot: RelaySlot): Boolean =
        slot in allowedSlots(propId, state)

    /** Water freezes only on the cold day: a frozen kettle carried back to an earlier day thaws out (ice is water again). */
    private fun stateOnDrop(vaulted: RelayVaulted, era: Era): RelayState =
        if (vaulted.id == RelayPropId.KETTLE) {
            val water = waterOf(vaulted.state)
            kettleState(water, frozen = era == Era.FUTURE && water > 0)
        } else {
            vaulted.state
        }

    private fun rejectionFor(propId: RelayPropId, state: RelayState, slot: RelaySlot, era: Era): String = when {
        propId == RelayPropId.KEY && slot == RelaySlot.DOOR && state == RelayState.KEY_FROZEN ->
            "钥匙还冻在冰里，插不进锁孔——只有昨天的壁炉有火。"
        propId == RelayPropId.KEY && slot == RelaySlot.HEARTH -> "只有昨天的壁炉有火。"
        propId == RelayPropId.PLANT && state == RelayState.TREE -> "树已经长成，挪不动了。"
        propId == RelayPropId.PLANK && slot == RelaySlot.CHASM -> "「${era.label}」没有断崖要架。"
        slot == RelaySlot.PLATE -> "「${era.label}」没有踏板。"
        else -> "「${propId.label}」放不到这里。"
    }

    private fun RelayWorld.sound(cue: SoundCue, era: Era): RelayWorld =
        copy(lastSound = SoundEvent(cue, era, (lastSound?.serial ?: 0) + 1))
}

internal fun waterOf(state: RelayState): Int = when (state) {
    RelayState.WATER_FULL, RelayState.ICE_FULL -> 2
    RelayState.WATER_HALF, RelayState.ICE_HALF -> 1
    else -> 0
}

internal fun kettleState(water: Int, frozen: Boolean): RelayState = when {
    water >= 2 -> if (frozen) RelayState.ICE_FULL else RelayState.WATER_FULL
    water == 1 -> if (frozen) RelayState.ICE_HALF else RelayState.WATER_HALF
    else -> RelayState.WATER_EMPTY
}

/** Yesterday → today evaporates one step; today → tomorrow is the cold snap (same water, frozen). */
private fun overnightWater(water: Int, eraIndex: Int): Int = if (eraIndex == 1) (water - 1).coerceAtLeast(0) else water

internal fun labelOf(propId: RelayPropId, state: RelayState): String = when (state) {
    RelayState.WATER_FULL -> "满水壶"
    RelayState.WATER_HALF -> "半壶水"
    RelayState.WATER_EMPTY -> "空水壶"
    RelayState.ICE_FULL -> "冰满壶"
    RelayState.ICE_HALF -> "冰半壶"
    RelayState.KEY_FROZEN -> "冰封钥匙"
    RelayState.KEY_THAWED -> "金钥匙"
    RelayState.GREEN -> "青果"
    RelayState.GOLDEN -> "金果"
    RelayState.TREE -> "树"
    else -> propId.label
}
