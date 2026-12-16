package com.spaceapp.triwindowchronos.content

import com.pico.spatial.core.math.Vector3
import com.spaceapp.triwindowchronos.Era
import com.spaceapp.triwindowchronos.RelayPlacement
import com.spaceapp.triwindowchronos.RelayLevel
import com.spaceapp.triwindowchronos.RelayPropId
import com.spaceapp.triwindowchronos.RelaySlot
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

internal data class StageEnvelope(val halfX: Float, val halfY: Float, val halfZ: Float)

internal data class EraAnimState(
    var x: Float,
    var y: Float,
    var z: Float,
    var yaw: Float,
    var scale: Float,
)

/** A round keep-out footprint (furniture) on a room floor. */
internal data class StageObstacle(val x: Float, val z: Float, val r: Float)

/**
 * Pure, unit-testable geometry of the 3-era relay stage:
 * room coordinates, era layout, stage<->room transforms, drop zones, magnetic slot snapping and
 * collision-aware free-drop settling. No ECS / Android / Compose types in here.
 *
 * Coordinates: "local" = inside one era cabin (meters, cabin floor center at origin);
 * "stage" = the shared stage space before the container scale is applied.
 *
 * One layout serves every level: the engine decides which slots exist on which day, this module only says
 * where a slot is. Everything sits on the two ledges of the chasm cabin, so the same coordinates are valid
 * with and without a chasm.
 */
internal object StageGeometry {
    const val FLOOR_Y = 0.024f

    // Era layout (focused cabin zooms in, the other two slide outward)
    const val SIDE_SCALE = 0.68f
    const val ACTIVE_Y = -0.055f
    const val SIDE_Y = -0.040f
    const val ACTIVE_Z = 0.060f
    const val SIDE_Z = -0.095f

    // Right-wall exit door (every day) and left-wall entrance (today / tomorrow)
    const val WALL_DOOR_X = 0.138f
    const val WALL_DOOR_Z = 0.020f
    val ROBOT_START = Vector3(-0.126f, FLOOR_Y, 0.062f)
    val ROBOT_DOOR = Vector3(WALL_DOOR_X - 0.010f, FLOOR_Y, WALL_DOOR_Z)

    // Semantic slots
    val CHASM_BRIDGE_TARGET = Vector3(0.002f, FLOOR_Y + 0.006f, 0.036f)
    // Floor furniture stays on the right ledge (x >= 0.052); the chasm has no floor to stand on.
    val PLATE_POS = Vector3(0.088f, FLOOR_Y, -0.044f)
    private val TREE_PLATE = Vector3(-0.057f, FLOOR_Y, 0.027f)
    fun platePosition(level: RelayLevel): Vector3 = if (level == RelayLevel.TREE) TREE_PLATE else PLATE_POS
    val POT_POS = Vector3(0.081f, FLOOR_Y, 0.047f)
    val FIREPLACE_POS = Vector3(-0.092f, FLOOR_Y, -0.050f)
    val HEARTH_GRATE_POS = Vector3(-0.092f, FLOOR_Y, 0.002f)
    val DOOR_LOCK_POS = Vector3(WALL_DOOR_X - 0.012f, FLOOR_Y + 0.030f, WALL_DOOR_Z)
    val FRUIT_ON_TREE = Vector3(0.053f, FLOOR_Y + 0.054f, 0.072f)

    // Resting spots on the floor
    /** Leaning against the back wall, on the free left ledge (levels without a fireplace). */
    val PLANK_REST = Vector3(-0.092f, FLOOR_Y, -0.056f)
    /** Standing at the front-left when the fireplace occupies the back-left corner. */
    val PLANK_REST_WITH_FIRE = Vector3(-0.080f, FLOOR_Y, 0.056f)
    const val PLANK_LEAN_PITCH = -11f
    // Keep the unweighted plate visible in the future, even before the kettle moves.
    val KETTLE_REST = Vector3(0.084f, FLOOR_Y, 0.061f)
    val KEY_REST = Vector3(0.126f, FLOOR_Y, 0.050f)
    val FRUIT_REST = Vector3(-0.068f, FLOOR_Y, 0.056f)
    val SAPLING_REST = Vector3(-0.064f, FLOOR_Y, 0.038f)

    // Foreground Time-Vault
    val VAULT_POS = Vector3(0.0f, -0.255f, 0.235f)
    val VAULT_ITEM_POS = Vector3(VAULT_POS.x, VAULT_POS.y + 0.084f, VAULT_POS.z)

    // Walkable floor rectangle for free drops
    const val FLOOR_MIN_X = -0.118f
    const val FLOOR_MAX_X = 0.118f
    const val FLOOR_MIN_Z = -0.058f
    const val FLOOR_MAX_Z = 0.070f

    // Chasm band (x range with no floor): only the plank may rest over it
    const val CHASM_MIN_X = -0.048f
    const val CHASM_MAX_X = 0.052f

    // Interaction tuning
    /** A dragged prop released within this distance of a valid slot snaps onto it. */
    const val SNAP_RADIUS = 0.105f
    const val POUR_RADIUS = 0.090f
    const val PROP_RADIUS = 0.018f
    const val PROP_SPACING = 0.044f

    /** Time-Vault drop zone: below & in front of the cabins (never overlapping a cabin floor). */
    const val VAULT_ZONE_MAX_Y = -0.120f
    // A ray drag may change only X and Y. Accept the rear edge of the focused room as well.
    const val VAULT_ZONE_MIN_Z = -0.060f
    const val VAULT_CORE_RADIUS = 0.130f

    // Quick-tap (pinch without dragging) recognition: tiny motion always counts; a little jitter
    // still counts when the pinch was short.
    const val QUICK_TAP_DIST = 0.012f
    const val QUICK_TAP_FAST_DIST = 0.035f
    const val QUICK_TAP_FAST_MS = 400L

    private const val GRID_STEP = 0.005f

    fun dist(a: Vector3, b: Vector3): Float {
        val dx = a.x - b.x
        val dy = a.y - b.y
        val dz = a.z - b.z
        return sqrt(dx * dx + dy * dy + dz * dz)
    }

    fun dist2D(a: Vector3, b: Vector3): Float {
        val dx = a.x - b.x
        val dz = a.z - b.z
        return sqrt(dx * dx + dz * dz)
    }

    fun computeStageEnvelope(focusScale: Float): StageEnvelope {
        val halfActive = 0.165f * focusScale
        val halfSide = 0.165f * SIDE_SCALE
        val pairDist = halfActive + halfSide + 0.072f
        val sideDist = 0.330f * SIDE_SCALE + 0.064f
        val totalSpan = (pairDist + sideDist) + halfActive + halfSide
        val halfX = max(pairDist + halfSide, totalSpan * 0.54f) + 0.045f
        val topY = ACTIVE_Y + 0.222f * focusScale
        val bottomY = VAULT_POS.y - 0.015f
        val halfY = max(abs(topY), abs(bottomY)) + 0.035f
        return StageEnvelope(halfX = halfX, halfY = halfY, halfZ = 0.36f)
    }

    fun computeTargetAnim(era: Era, activeEra: Era, focusScale: Float): EraAnimState {
        val halfActive = 0.165f * focusScale
        val halfSide = 0.165f * SIDE_SCALE
        val pairDist = halfActive + halfSide + 0.072f
        val sideDist = 0.330f * SIDE_SCALE + 0.064f

        val (xPast, xPresent, xFuture) = when (activeEra) {
            Era.PRESENT -> Triple(-pairDist, 0f, pairDist)
            Era.PAST -> {
                val total = pairDist + sideDist
                val left = -total * 0.5f + (halfActive - halfSide) * 0.35f
                Triple(left, left + pairDist, left + pairDist + sideDist)
            }
            Era.FUTURE -> {
                val total = pairDist + sideDist
                val right = total * 0.5f - (halfActive - halfSide) * 0.35f
                Triple(right - pairDist - sideDist, right - pairDist, right)
            }
        }

        val isActive = era == activeEra
        val x = when (era) {
            Era.PAST -> xPast
            Era.PRESENT -> xPresent
            Era.FUTURE -> xFuture
        }
        val yaw = when {
            isActive -> 0f
            era == Era.PAST -> 16f
            era == Era.FUTURE -> -16f
            else -> if (activeEra == Era.PAST) -11f else 11f
        }
        return EraAnimState(
            x = x,
            y = if (isActive) ACTIVE_Y else SIDE_Y,
            z = if (isActive) ACTIVE_Z else SIDE_Z,
            yaw = yaw,
            scale = if (isActive) focusScale else SIDE_SCALE,
        )
    }

    fun localToStage(a: EraAnimState, local: Vector3): Vector3 {
        val rad = a.yaw * (PI.toFloat() / 180f)
        val c = cos(rad)
        val s = sin(rad)
        val rx = (local.x * c + local.z * s) * a.scale
        val rz = (-local.x * s + local.z * c) * a.scale
        return Vector3(a.x + rx, a.y + local.y * a.scale, a.z + rz)
    }

    fun stageToLocal(a: EraAnimState, stage: Vector3): Vector3 {
        val dx = (stage.x - a.x) / a.scale.coerceAtLeast(0.1f)
        val dy = (stage.y - a.y) / a.scale.coerceAtLeast(0.1f)
        val dz = (stage.z - a.z) / a.scale.coerceAtLeast(0.1f)
        val rad = -a.yaw * (PI.toFloat() / 180f)
        val c = cos(rad)
        val s = sin(rad)
        return Vector3(dx * c + dz * s, dy, -dx * s + dz * c)
    }

    /** Center of an era cabin in stage space (used to decide which cabin a vaulted item was dropped into). */
    fun eraCenterInStage(a: EraAnimState): Vector3 = Vector3(a.x, a.y + 0.075f * a.scale, a.z)

    /** True when a prop released at [stagePos] was clearly pulled down & forward into the Time-Vault. */
    fun isVaultDrop(stagePos: Vector3): Boolean =
        stagePos.y < VAULT_ZONE_MAX_Y && abs(stagePos.x - VAULT_POS.x) < VAULT_CORE_RADIUS &&
            stagePos.z > VAULT_ZONE_MIN_Z

    fun isQuickTap(totalDragDist: Float, durationMs: Long): Boolean =
        totalDragDist <= QUICK_TAP_DIST ||
            (totalDragDist < QUICK_TAP_FAST_DIST && durationMs < QUICK_TAP_FAST_MS)

    /** If a vaulted item is dragged right onto one of the side cabins, it drops into that era instead. */
    fun resolveVaultDropEra(activeEra: Era, stagePos: Vector3, centers: Map<Era, Vector3>): Era {
        var bestEra = activeEra
        val activeCenter = centers[activeEra] ?: return activeEra
        var bestDist = dist(stagePos, activeCenter)
        for (era in Era.entries) {
            if (era == activeEra) continue
            val center = centers[era] ?: continue
            val d = dist(stagePos, center)
            if (d < 0.17f && d + 0.04f < bestDist) {
                bestDist = d
                bestEra = era
            }
        }
        return bestEra
    }

    /** Room-local position of a semantic slot, or null for free / absent placements. */
    fun slotPosition(slot: RelaySlot, level: RelayLevel = RelayLevel.BRIDGE): Vector3? = when (slot) {
        RelaySlot.POT -> Vector3(POT_POS.x, FLOOR_Y + 0.031f, POT_POS.z)
        RelaySlot.CHASM -> CHASM_BRIDGE_TARGET
        RelaySlot.PLATE -> platePosition(level).let { Vector3(it.x, FLOOR_Y + 0.007f, it.z) }
        RelaySlot.HEARTH -> Vector3(HEARTH_GRATE_POS.x, FLOOR_Y + 0.012f, HEARTH_GRATE_POS.z)
        RelaySlot.DOOR -> DOOR_LOCK_POS
        else -> null
    }

    /** True when the level has a fireplace (the fireplace occupies the back-left corner on every day). */
    fun hasFireplace(level: RelayLevel): Boolean = level == RelayLevel.KEY || level == RelayLevel.HUB

    fun plankRestPosition(level: RelayLevel): Vector3 = if (hasFireplace(level)) PLANK_REST_WITH_FIRE else PLANK_REST

    fun defaultRestPos(level: RelayLevel, propId: RelayPropId): Vector3 = when (propId) {
        RelayPropId.PLANK -> plankRestPosition(level)
        RelayPropId.KETTLE -> if (level == RelayLevel.HUB) Vector3(-0.070f, FLOOR_Y, -0.001f) else KETTLE_REST
        RelayPropId.KEY -> if (level == RelayLevel.HUB) Vector3(0.129f, FLOOR_Y, -0.004f) else KEY_REST
        RelayPropId.FRUIT -> FRUIT_REST
        RelayPropId.PLANT -> SAPLING_REST
    }

    /** The single source of truth for where a prop is drawn inside an era room. */
    fun computeLocalPosition(level: RelayLevel, propId: RelayPropId, placement: RelayPlacement, freePos: Vector3?): Vector3 =
        when (placement.location) {
            RelaySlot.FLOOR -> freePos ?: defaultRestPos(level, propId)
            RelaySlot.ON_TREE -> FRUIT_ON_TREE
            RelaySlot.ABSENT -> defaultRestPos(level, propId)
            else -> slotPosition(placement.location, level) ?: defaultRestPos(level, propId)
        }

    /** Nearest semantic slot within [SNAP_RADIUS] of [local], or null for a free floor drop. */
    fun nearestSlot(candidates: List<Pair<RelaySlot, Vector3>>, local: Vector3): RelaySlot? {
        var best: RelaySlot? = null
        var bestDist = SNAP_RADIUS
        for ((slot, pos) in candidates) {
            val d = dist2D(local, pos)
            if (d < bestDist) {
                bestDist = d
                best = slot
            }
        }
        return best
    }

    /**
     * Settles a free (non-slot) drop: clamps to the floor and pushes the prop out of furniture, the chasm
     * (unless it is the plank) and [others] (already placed props). Takes the nearest free cell on a fine
     * grid, so clamping at the border can never leave a prop inside furniture or on top of another prop.
     */
    fun settleFreeDrop(
        propId: RelayPropId,
        local: Vector3,
        obstacles: List<StageObstacle>,
        avoidChasm: Boolean,
        others: List<Vector3>,
    ): Vector3 {
        val x = local.x.coerceIn(FLOOR_MIN_X, FLOOR_MAX_X)
        val z = local.z.coerceIn(FLOOR_MIN_Z, FLOOR_MAX_Z)
        val keepOffChasm = avoidChasm && propId != RelayPropId.PLANK

        fun isFree(px: Float, pz: Float): Boolean {
            for (o in obstacles) {
                val dx = px - o.x
                val dz = pz - o.z
                val minD = o.r + PROP_RADIUS
                if (dx * dx + dz * dz < minD * minD) return false
            }
            if (keepOffChasm && px > CHASM_MIN_X - PROP_RADIUS && px < CHASM_MAX_X + PROP_RADIUS) return false
            for (other in others) {
                val dx = px - other.x
                val dz = pz - other.z
                if (dx * dx + dz * dz < PROP_SPACING * PROP_SPACING) return false
            }
            return true
        }

        if (isFree(x, z)) return Vector3(x, FLOOR_Y, z)
        var bestX = x
        var bestZ = z
        var bestD2 = Float.MAX_VALUE
        var gx = FLOOR_MIN_X
        while (gx <= FLOOR_MAX_X + 1e-6f) {
            var gz = FLOOR_MIN_Z
            while (gz <= FLOOR_MAX_Z + 1e-6f) {
                if (isFree(gx, gz)) {
                    val d2 = (gx - x) * (gx - x) + (gz - z) * (gz - z)
                    if (d2 < bestD2) {
                        bestD2 = d2
                        bestX = gx
                        bestZ = gz
                    }
                }
                gz += GRID_STEP
            }
            gx += GRID_STEP
        }
        return Vector3(bestX, FLOOR_Y, bestZ)
    }
}
