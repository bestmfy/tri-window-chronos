package com.spaceapp.triwindowchronos.content

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.DirectionalLightComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.HoverEffectComponent
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.PointLightComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.gesture.TargetEntity
import com.pico.spatial.ui.foundation.gesture.detectSpatialDragGesture
import com.pico.spatial.ui.foundation.gesture.detectSpatialPointerEvent
import com.pico.spatial.ui.foundation.gesture.detectSpatialTapGesture
import com.pico.spatial.ui.foundation.layout.depth
import com.pico.spatial.ui.platform.LengthUnit
import com.pico.spatial.ui.platform.LocalPhysicalLengthConverter
import com.spaceapp.triwindowchronos.ChronosSession
import com.spaceapp.triwindowchronos.teachBridge
import com.spaceapp.triwindowchronos.clearPath
import com.spaceapp.triwindowchronos.Era
import com.spaceapp.triwindowchronos.RelayCommand
import com.spaceapp.triwindowchronos.RelayEngine
import com.spaceapp.triwindowchronos.RelayGate
import com.spaceapp.triwindowchronos.RelayLevel
import com.spaceapp.triwindowchronos.RelayPropId
import com.spaceapp.triwindowchronos.RelaySlot
import com.spaceapp.triwindowchronos.RelayState
import com.spaceapp.triwindowchronos.RelayWorld
import com.spaceapp.triwindowchronos.SoundCue
import com.spaceapp.triwindowchronos.labelOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

internal class StagePrimitives(
    val box: MeshResource,
    val sphere: MeshResource,
    val cone: MeshResource,
    val physics: PhysicsMaterialResource,
) {
    companion object {
        private val lock = Mutex()
        @Volatile
        private var cached: StagePrimitives? = null

        suspend fun getOrCreate(): StagePrimitives {
            cached?.let { return it }
            return lock.withLock {
                cached?.let { return it }
                withContext(Dispatchers.Default) {
                    StagePrimitives(
                        box = MeshResource.createBox(Vector3(1f, 1f, 1f), 0f).apply { toGlobal() },
                        sphere = MeshResource.createSphere(1f).apply { toGlobal() },
                        cone = MeshResource.createCone(1f, 1f).apply { toGlobal() },
                        physics = PhysicsMaterialResource().apply { toGlobal() },
                    ).also { cached = it }
                }
            }
        }
    }
}

/**
 * Single-Source-of-Truth 3D representation of ONE physical prop inside ONE era (or inside the Time-Vault when
 * [era] == null). Visibility, variant and position are ALWAYS derived 1-to-1 from `world.placement(propId, era)`.
 */
private class PropRig(
    val era: Era?,
    val propId: RelayPropId?,
    val entity: Entity,
    val auraDiameter: Float,
    val variants: Map<RelayState, Entity> = emptyMap(),
) {
    var renderedLocalPos: Vector3 = Vector3(0f, StageGeometry.FLOOR_Y, 0f)
    var renderedPitch: Float = 0f
}

private class EraStageRig(
    val era: Era,
    val root: Entity,
    initialActiveEra: Era,
    initialFocusZoom: Float,
) {
    val anim = StageGeometry.computeTargetAnim(era, initialActiveEra, initialFocusZoom)
    var light: PointLightComponent? = null
    var stageSwitchCollider: Entity? = null
    var activeAura: Entity? = null
    var hoverSwitchAura: Entity? = null
    var exitDoorHinge: Entity? = null
    var robot: Entity? = null
    var doorPadlock: Entity? = null
    var plateModel: Entity? = null
    var conduitMat: UnlitMaterial? = null
    var conduitLedMat: UnlitMaterial? = null
    var potDry: Entity? = null
    var potWet: Entity? = null
    var plankLaid: Entity? = null
    var bridgeTime = 0f
    val frostFlakes = mutableListOf<Entity>()

    /** Every interactive prop in this era, keyed by [RelayPropId] (single source of truth!). */
    val propRigs = mutableMapOf<RelayPropId, PropRig>()
}

@Composable
internal fun UnifiedChronosViewport(
    modifier: Modifier,
    session: ChronosSession,
) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val world = session.world
    val activeEra = session.activeEra
    val scaleMult = session.stageScaleMultiplier
    val focusZoom = session.focusZoomMultiplier
    val scene = remember { UnifiedStageScene(context, session) }

    DisposableEffect(scene) {
        onDispose { scene.destroy() }
    }

    LaunchedEffect(scene, world.level) {
        scene.ensureLevelLoaded(world.level)
    }

    LaunchedEffect(scene, session.runId) {
        scene.resetFreePositions()
    }

    LaunchedEffect(scene) {
        var previous = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val dt = (now - previous).coerceAtMost(50_000_000L) / 1_000_000_000f
            if (session.stageReady && !session.stagePaused) {
                scene.tick(dt, session.world, session.activeEra, session.focusZoomMultiplier)
            }
            previous = now
        }
    }

    BoxWithConstraints(modifier) {
        val converter = LocalPhysicalLengthConverter.current
        val depth = 1320.dp
        val halfW = converter.dpToLength(maxWidth, LengthUnit.Meters) * 0.5f
        val halfH = converter.dpToLength(maxHeight, LengthUnit.Meters) * 0.5f
        val halfD = converter.dpToLength(depth, LengthUnit.Meters) * 0.5f

        val env = StageGeometry.computeStageEnvelope(focusZoom)
        val maxSafeScale = minOf(
            (halfW * 0.92f) / env.halfX,
            (halfH * 0.90f) / env.halfY,
            (halfD * 0.90f) / env.halfZ,
            1.65f,
        ).coerceAtLeast(0.28f)
        val desiredScale = maxSafeScale * (scaleMult / 1.18f)
        val effectiveStageScale = desiredScale.coerceIn(0.28f, maxSafeScale)

        SpatialView(
            modifier = Modifier
                .fillMaxSize()
                .depth(depth)
                .pointerInput(context, scene) {
                    detectSpatialPointerEvent(context, TargetEntity.any()) { pointers ->
                        scene.updateGazeHover(pointers.firstOrNull()?.targetedEntity, session.world, session.activeEra)
                        false
                    }
                }
                .pointerInput(context, scene) {
                    // IMPORTANT: detectSpatialDragGesture MUST precede detectSpatialTapGesture in SDK 6.1.9!
                    detectSpatialDragGesture(
                        context = context,
                        targetedToEntity = TargetEntity.any(),
                        onDragStart = { _, start ->
                            scene.beginInteraction(start.targetEntity, session)
                        },
                        onDrag = { drag ->
                            val d = drag.dragAmount
                            val mx = converter.dpToLength((d.x / density).dp, LengthUnit.Meters)
                            val my = -converter.dpToLength((d.y / density).dp, LengthUnit.Meters)
                            val mz = converter.dpToLength((d.z / density).dp, LengthUnit.Meters)
                            scene.updateDrag(mx, my, mz, session.world)
                        },
                        onDragEnd = {
                            scene.endInteraction(session)
                        },
                        onDragCancel = {
                            scene.cancelInteraction()
                        },
                    )
                }
                .pointerInput(context, scene) {
                    detectSpatialTapGesture(
                        context = context,
                        targetedToEntity = TargetEntity.any(),
                        onTap = { tap ->
                            scene.handleTap(tap.targetEntity, session)
                        },
                    )
                },
            initial = { content, _ ->
                val prims = StagePrimitives.getOrCreate()
                content.addEntity(scene.mount(prims))
                scene.ensureLevelLoaded(session.world.level)
            },
            update = { _, _ ->
                scene.render(world, activeEra, effectiveStageScale, focusZoom)
            },
        )
    }
}

// =============================================================================
// Room coordinates are owned by [StageGeometry]; these are local aliases for readability.
// =============================================================================
private const val FLOOR_Y = StageGeometry.FLOOR_Y
private const val WALL_DOOR_X = StageGeometry.WALL_DOOR_X
private const val WALL_DOOR_Z = StageGeometry.WALL_DOOR_Z
private val ROBOT_START = StageGeometry.ROBOT_START
private val POT_POS = StageGeometry.POT_POS
private val VAULT_POS = StageGeometry.VAULT_POS
private val VAULT_ITEM_POS = StageGeometry.VAULT_ITEM_POS

private val goldGlow = Color4(1.0f, 0.86f, 0.34f, 1.0f)
private val emeraldGlow = Color4(0.24f, 0.94f, 0.48f, 1.0f)
private val redOff = Color4(0.86f, 0.24f, 0.20f, 1.0f)
private val brassConduit = Color4(0.76f, 0.56f, 0.24f, 1.0f)
private val vaultViolet = Color4(0.76f, 0.50f, 1.0f, 1.0f)
private val warnRed = Color4(1.0f, 0.36f, 0.28f, 1.0f)
private val waterBlue = Color4(0.26f, 0.82f, 1.0f, 1.0f)

private const val ROBOT_WALK_MS = 2_600L

private class UnifiedStageScene(
    private val context: Context,
    private val session: ChronosSession,
) {
    private val buildMutex = Mutex()
    private val engine = RelayEngine()
    private val sharedMaterials = mutableMapOf<Color4, UnlitMaterial>()
    private val dynamicMaterials = mutableListOf<UnlitMaterial>()

    private val eraRigs = mutableMapOf<Era, EraStageRig>()
    private val stageSwitchByEntity = mutableMapOf<Entity, Era>()
    private val propRigByEntity = mutableMapOf<Entity, PropRig>()

    /** Collision shapes created for hitboxes (toGlobal resources must be closed explicitly). */
    private val hitShapes = mutableListOf<ShapeResource>()

    /** Exact 3D floor coordinates of props lying around at [RelaySlot.FLOOR] (scene-local, synced strictly forward). */
    private val freeLocalPos = mutableMapOf<Pair<RelayPropId, Era>, Vector3>()

    private var primitives: StagePrimitives? = null
    private var root: Entity? = null
    private var stageContentRoot: Entity? = null
    private var mountedLevel: RelayLevel? = null

    private var vaultDropAura: Entity? = null
    private var vaultItemHolder: Entity? = null
    private var vaultRig: PropRig? = null
    private val vaultItemModels = mutableMapOf<Pair<RelayPropId, RelayState>, Entity>()

    private val causalChevrons = mutableListOf<Entity>()
    private var causalMat: UnlitMaterial? = null

    private var gazePropAura: Entity? = null
    private var greenTargetAura: Entity? = null
    private var hintPropAura: Entity? = null
    private var hintTargetAura: Entity? = null
    private var rejectOrb: Entity? = null
    private val waterDrops = mutableListOf<Entity>()

    private var stageScale = 1.0f
    private var previousScale: Float? = null
    private var previousWorld: RelayWorld? = null
    private var previousActiveEra: Era? = null
    private var pulsePhase = 0f
    private var rewriteFlashTimer = 0f
    private var rejectTimer = 0f
    private var rejectPos = Vector3(0f, 0f, 0f)
    private var lastRewriteSerial = -1

    private var hoveredRig: PropRig? = null
    private var hoveredSwitchEra: Era? = null
    private var activeDragRig: PropRig? = null
    private var pendingSwitchEra: Era? = null
    private var dragStagePos = Vector3(0f, 0f, 0f)
    private var dragStartMs = 0L
    private var totalDragDist = 0f
    private var pouringNow = false
    private var pourOrigin = Vector3(0f, 0f, 0f)
    private var snappedSlot: RelaySlot? = null
    private var snappedEra: Era? = null
    private var hintPropStage: Vector3? = null
    private var hintTargetStage: Vector3? = null
    private var hintPropSize = 0.10f
    private var hintVaultTarget = false
    private var hintSwitchEra: Era? = null

    fun mount(prims: StagePrimitives): Entity = Entity().also { container ->
        primitives = prims
        root = container
        buildStageLighting(container)
    }

    private fun buildStageLighting(container: Entity) {
        val sun = Entity().apply {
            turn(pitch = -34f, yaw = 20f)
            components.set(DirectionalLightComponent(Color4(1.0f, 0.96f, 0.90f, 1.0f), 2.9f))
        }
        container.addChild(sun)

        val frontFill = Entity().apply {
            move(0f, 0.25f, 0.72f)
            components.set(PointLightComponent(Color4(0.96f, 0.97f, 1.0f, 1.0f), 2.2f, 4.0f))
        }
        container.addChild(frontFill)
    }

    suspend fun ensureLevelLoaded(level: RelayLevel) {
        buildMutex.withLock {
            val container = root ?: return
            if (primitives == null || session.world.level != level) return
            if (mountedLevel == level) {
                session.loadedLevel = level
                return
            }
            mountedLevel = null
            session.loadedLevel = null
            clearStageContent()

            val content = Entity()
            stageContentRoot = content
            container.addChild(content)

            Log.i("ChronosStage", "Loading ${level.name}")
            for (era in Era.entries) {
                val rigRoot = Entity()
                content.addChild(rigRoot)
                val rig = EraStageRig(
                    era = era,
                    root = rigRoot,
                    initialActiveEra = session.activeEra,
                    initialFocusZoom = session.focusZoomMultiplier,
                )
                eraRigs[era] = rig
                applyEraTransform(rig)
                buildEraDiorama(rig, level)
            }

            buildCausalConduits(content)
            buildForegroundTimeVault(content)
            buildStageOverlays(content)
            if (session.world.level != level || root !== container) return
            mountedLevel = level
            session.loadedLevel = level
            Log.i("ChronosStage", "Ready ${level.name}")

            previousWorld = null
            previousActiveEra = null
            render(session.world, session.activeEra, stageScale, session.focusZoomMultiplier)
        }
    }

    fun resetFreePositions() {
        freeLocalPos.clear()
        previousWorld = null
        render(session.world, session.activeEra, stageScale, session.focusZoomMultiplier)
    }

    private fun recordFreePosForward(propId: RelayPropId, fromEra: Era, localPos: Vector3) {
        for (e in Era.entries) {
            if (e.ordinal >= fromEra.ordinal) freeLocalPos[propId to e] = localPos
        }
        if (fromEra != Era.FUTURE) rewriteFlashTimer = 0.45f
    }

    private fun clearStageContent() {
        stageContentRoot?.destroy()
        stageContentRoot = null
        eraRigs.clear()
        stageSwitchByEntity.clear()
        propRigByEntity.clear()
        freeLocalPos.clear()
        vaultItemModels.clear()
        causalChevrons.clear()
        waterDrops.clear()
        dynamicMaterials.forEach { runCatching { it.close() } }
        dynamicMaterials.clear()

        vaultDropAura = null
        vaultItemHolder = null
        vaultRig = null
        causalMat = null
        gazePropAura = null
        greenTargetAura = null
        hintPropAura = null
        hintTargetAura = null
        rejectOrb = null

        hoveredRig = null
        hoveredSwitchEra = null
        activeDragRig = null
        session.dragInstruction = null
        pendingSwitchEra = null
        pouringNow = false
        snappedSlot = null
        snappedEra = null
        clearHintBeacons()
        hitShapes.forEach { runCatching { it.close() } }
        hitShapes.clear()
    }

    /** Builds one day's room: the engine decides which slots and props exist on that day. */
    private suspend fun buildEraDiorama(rig: EraStageRig, level: RelayLevel) {
        val era = rig.era
        val r = rig.root
        val world = engine.start(level)
        val slots = world.slots(era)

        val lightEntity = Entity().apply {
            move(0f, 0.15f, 0.14f)
            val comp = PointLightComponent(eraWarmLight(era), 1.90f, 0.88f)
            rig.light = comp
            components.set(comp)
        }
        r.addChild(lightEntity)

        rig.activeAura = r.placeGlb("stage_aura_gold.glb", 0f, -0.004f, 0f)
        rig.hoverSwitchAura = r.placeGlb("stage_aura_cyan.glb", 0f, -0.002f, 0f)?.apply { enabled = false }

        r.placeGlb(if (RelaySlot.CHASM in slots) "cabin_chasm.glb" else "cabin_shell.glb", 0f, 0f, 0f)

        val switchBox = r.group(0f, 0.110f, -0.005f).apply {
            attachHitbox(Vector3(0.34f, 0.24f, 0.24f), withHoverEffect = false)
        }
        rig.stageSwitchCollider = switchBox
        stageSwitchByEntity[switchBox] = era

        r.placeGlb("wall_clock.glb", 0.088f, 0.088f, -0.072f)
        if (era == Era.FUTURE) for (fx in listOf(-0.11f, 0f, 0.11f)) {
            r.placeGlb("snowflake.glb", fx, 0.220f, 0.036f)?.let { rig.frostFlakes += it }
        }

        // Right-wall exit door (every day). Yesterday's room is still closed on the left; today and tomorrow
        // have an open entrance there (the robot walks in from the previous day).
        rig.exitDoorHinge = r.group(WALL_DOOR_X, FLOOR_Y, WALL_DOOR_Z - 0.028f).apply {
            placeGlb("exit_door.glb", 0f, 0f, 0.028f)
        }
        if (era == Era.PAST) r.placeGlb("exit_door.glb", -WALL_DOOR_X, FLOOR_Y, WALL_DOOR_Z)

        rig.robot = r.group(ROBOT_START.x, ROBOT_START.y, ROBOT_START.z).apply {
            placeGlb("clockwork_robot.glb", 0f, 0f, 0f)?.turn(yaw = 90f)
        }

        if (RelaySlot.PLATE in slots) buildMechanicalDoorLinkage(rig, StageGeometry.platePosition(level))
        if (RelaySlot.DOOR in slots) {
            rig.doorPadlock = r.placeGlb("door_padlock.glb", WALL_DOOR_X - 0.006f, FLOOR_Y + 0.024f, WALL_DOOR_Z)
        }
        if (RelaySlot.POT in slots) {
            rig.potDry = r.placeGlb("planter_pot.glb", POT_POS.x, POT_POS.y, POT_POS.z)
            rig.potWet = r.placeGlb("planter_pot_wet.glb", POT_POS.x, POT_POS.y, POT_POS.z)?.apply { enabled = false }
        }
        // The fireplace is part of the house on every day: fire yesterday, embers today, cold ash tomorrow.
        // Only yesterday's hearth is a usable place to put things (HEARTH slot exists in yesterday only).
        if (Era.entries.any { RelaySlot.HEARTH in world.slots(it) }) {
            val hearthFile = when (era) {
                Era.PAST -> "fireplace_fire.glb"
                Era.PRESENT -> "fireplace_embers.glb"
                Era.FUTURE -> "fireplace_ash.glb"
            }
            val fireplace = StageGeometry.FIREPLACE_POS
            val grate = StageGeometry.HEARTH_GRATE_POS
            r.placeGlb(hearthFile, fireplace.x, fireplace.y, fireplace.z)
            r.placeGlb("hearth_grate.glb", grate.x, grate.y, grate.z)
        }

        for (propId in world.sceneProps) buildPropRig(rig, propId)
    }

    private suspend fun buildPropRig(rig: EraStageRig, propId: RelayPropId) {
        val variants = mutableMapOf<RelayState, Entity>()
        val (primaryFile, hitSize, aura) = when (propId) {
            RelayPropId.PLANK -> Triple("bare_plank.glb", Vector3(0.060f, 0.110f, 0.034f), 0.095f)
            RelayPropId.PLANT -> Triple("sprout.glb", Vector3(0.062f, 0.064f, 0.062f), 0.088f)
            RelayPropId.FRUIT -> Triple("green_fruit.glb", Vector3(0.058f, 0.058f, 0.058f), 0.084f)
            RelayPropId.KETTLE -> Triple("watering_can_full.glb", Vector3(0.080f, 0.070f, 0.064f), 0.105f)
            RelayPropId.KEY -> Triple("frozen_key.glb", Vector3(0.064f, 0.062f, 0.062f), 0.092f)
        }
        val primaryState = when (propId) {
            RelayPropId.PLANK -> RelayState.NONE
            RelayPropId.PLANT -> RelayState.SAPLING
            RelayPropId.FRUIT -> RelayState.GREEN
            RelayPropId.KETTLE -> RelayState.WATER_FULL
            RelayPropId.KEY -> RelayState.KEY_FROZEN
        }
        val primaryScale = if (propId == RelayPropId.PLANT) 1.8f else 1.0f
        val entity = rig.root.group(0f, FLOOR_Y, 0f).apply {
            if (propId == RelayPropId.PLANK) {
                // Center the collider on the slats, not on their bottom edge.
                variants[primaryState] = group(0f, 0.051f, 0f).apply {
                    placeGlb(primaryFile, 0f, -0.051f, 0f)
                    attachHitbox(hitSize, withHoverEffect = true)
                }
            } else {
                placeGlb(primaryFile, 0f, 0f, 0f, scale = primaryScale)?.let { variants[primaryState] = it }
                attachHitbox(hitSize, withHoverEffect = true)
            }
            val extra: List<Pair<RelayState, String>> = when (propId) {
                RelayPropId.PLANK -> emptyList()
                RelayPropId.PLANT -> listOf(RelayState.TREE to "apple_tree.glb")
                RelayPropId.FRUIT -> listOf(RelayState.GOLDEN to "golden_fruit.glb")
                RelayPropId.KETTLE -> listOf(
                    RelayState.WATER_HALF to "watering_can_half.glb",
                    RelayState.WATER_EMPTY to "watering_can_empty.glb",
                    RelayState.ICE_FULL to "watering_can_ice_full.glb",
                    RelayState.ICE_HALF to "watering_can_ice_half.glb",
                )
                RelayPropId.KEY -> listOf(RelayState.KEY_THAWED to "golden_key.glb")
            }
            for ((state, file) in extra) {
                val scale = if (state == RelayState.TREE) 0.85f else 1f
                placeGlb(file, 0f, 0f, 0f, scale)?.let { it.enabled = false; variants[state] = it }
            }
            enabled = false
        }
        val propRig = PropRig(era = rig.era, propId = propId, entity = entity, auraDiameter = aura, variants = variants)
        rig.propRigs[propId] = propRig
        propRigByEntity[entity] = propRig

        if (propId == RelayPropId.PLANK) {
            propRigByEntity[variants.getValue(primaryState)] = propRig
            // The bridge and upright plank share one position and only one active hitbox.
            rig.plankLaid = entity.group(0f, 0f, 0f).apply {
                group(0f, 0f, 0f).apply {
                    turn(pitch = 90f)
                    group(0f, 0f, 0f).apply {
                        turn(roll = -90f)
                        placeGlb("bare_plank.glb", 0f, -0.051f, 0f)
                    }
                }
                attachHitbox(Vector3(0.110f, 0.026f, 0.058f), withHoverEffect = true)
                propRigByEntity[this] = propRig
                enabled = false
            }
        }
    }

    /** Visible floor brass linkage from a weight plate to the right-wall door. */
    private suspend fun buildMechanicalDoorLinkage(rig: EraStageRig, platePos: Vector3) {
        val r = rig.root
        rig.plateModel = r.placeGlb("mech_plate.glb", platePos.x, platePos.y, platePos.z)
        val pipeMat = uniqueMat(brassConduit)
        val ledMat = uniqueMat(redOff)
        rig.conduitMat = pipeMat
        rig.conduitLedMat = ledMat

        val startX = platePos.x + 0.034f
        val endX = WALL_DOOR_X - 0.006f
        val lenX = (endX - startX).coerceAtLeast(0.02f)
        r.box(startX + lenX * 0.5f, FLOOR_Y + 0.003f, platePos.z, lenX, 0.005f, 0.007f, brassConduit).apply {
            components[ModelComponent::class.java]?.materials?.set(0, pipeMat)
        }
        val dz = WALL_DOOR_Z - platePos.z
        if (abs(dz) > 0.004f) {
            r.box(endX - 0.006f, FLOOR_Y + 0.003f, platePos.z + dz * 0.5f, 0.007f, 0.005f, abs(dz) + 0.007f, brassConduit).apply {
                components[ModelComponent::class.java]?.materials?.set(0, pipeMat)
            }
        }
        r.sphere(WALL_DOOR_X - 0.008f, FLOOR_Y + 0.090f, WALL_DOOR_Z, 0.0075f, redOff).apply {
            components[ModelComponent::class.java]?.materials?.set(0, ledMat)
        }
    }

    private fun buildCausalConduits(content: Entity) {
        val mat = uniqueMat(goldGlow)
        causalMat = mat
        for (cx in listOf(-0.22f, 0.22f)) {
            for (step in -1..1) {
                val chevron = content.cone(cx + step * 0.022f, 0.03f, -0.055f, 0.006f, 0.014f, goldGlow).apply {
                    turn(roll = -90f)
                    components[ModelComponent::class.java]?.materials?.set(0, mat)
                }
                causalChevrons += chevron
            }
        }
    }

    private suspend fun buildForegroundTimeVault(content: Entity) {
        content.placeGlb("time_vault.glb", VAULT_POS.x, VAULT_POS.y, VAULT_POS.z, scale = 0.74f)
        vaultDropAura = content.placeGlb("target_aura_violet.glb", VAULT_POS.x, VAULT_POS.y + 0.014f, VAULT_POS.z)
            ?.apply { enabled = false }

        vaultItemHolder = content.group(VAULT_ITEM_POS.x, VAULT_ITEM_POS.y, VAULT_ITEM_POS.z).apply {
            val specs = listOf(
                Triple(RelayPropId.PLANK to RelayState.NONE, "bare_plank.glb", 0.62f),
                Triple(RelayPropId.PLANT to RelayState.SAPLING, "sprout.glb", 1.8f),
                Triple(RelayPropId.FRUIT to RelayState.GREEN, "green_fruit.glb", 1.30f),
                Triple(RelayPropId.FRUIT to RelayState.GOLDEN, "golden_fruit.glb", 1.30f),
                Triple(RelayPropId.KETTLE to RelayState.WATER_FULL, "watering_can_full.glb", 0.86f),
                Triple(RelayPropId.KETTLE to RelayState.WATER_HALF, "watering_can_half.glb", 0.86f),
                Triple(RelayPropId.KETTLE to RelayState.WATER_EMPTY, "watering_can_empty.glb", 0.86f),
                Triple(RelayPropId.KETTLE to RelayState.ICE_FULL, "watering_can_ice_full.glb", 0.86f),
                Triple(RelayPropId.KETTLE to RelayState.ICE_HALF, "watering_can_ice_half.glb", 0.86f),
                Triple(RelayPropId.KEY to RelayState.KEY_FROZEN, "frozen_key.glb", 1.15f),
                Triple(RelayPropId.KEY to RelayState.KEY_THAWED, "golden_key.glb", 1.30f),
            )
            for ((key, file, sc) in specs) {
                placeGlb(file, 0f, 0f, 0f, scale = sc)?.apply {
                    enabled = false
                    vaultItemModels[key] = this
                }
            }
            attachHitbox(Vector3(0.110f, 0.110f, 0.110f), withHoverEffect = true)
            val rig = PropRig(era = null, propId = null, entity = this, auraDiameter = 0.125f).apply {
                renderedLocalPos = VAULT_ITEM_POS
            }
            vaultRig = rig
            propRigByEntity[this] = rig
            enabled = false
        }
    }

    private suspend fun buildStageOverlays(content: Entity) {
        gazePropAura = content.placeGlb("gaze_aura_cyan.glb", 0f, 0f, 0f)?.apply { enabled = false }
        greenTargetAura = content.placeGlb("target_aura_green.glb", 0f, 0f, 0f)?.apply { enabled = false }
        hintPropAura = content.placeGlb("gaze_aura_cyan.glb", 0f, 0f, 0f)?.apply { enabled = false }
        hintTargetAura = content.placeGlb("target_aura_green.glb", 0f, 0f, 0f)?.apply { enabled = false }
        rejectOrb = content.sphere(0f, 0f, 0f, 0.016f, warnRed).apply { enabled = false }
        repeat(5) {
            waterDrops += content.sphere(0f, 0f, 0f, 0.0052f, waterBlue).apply { enabled = false }
        }
    }

    private fun Entity.attachHitbox(size: Vector3, withHoverEffect: Boolean) {
        val prims = checkNotNull(primitives)
        val shape = ShapeResource.createBox(size).apply { toGlobal() }.also { hitShapes += it }
        components.set(InteractableComponent())
        if (withHoverEffect) components.set(HoverEffectComponent())
        components.set(CollisionComponent(collisionShape = listOf(shape), physicsMaterial = prims.physics))
    }

    // =========================================================================
    // Gaze hover & drag / drop (100% unified via RelayCommand!)
    // =========================================================================
    private fun hoverDescription(world: RelayWorld, era: Era, propId: RelayPropId): String {
        val p = world.placement(propId, era)
        return when (propId) {
            RelayPropId.PLANK -> "木板 · 架到断崖上就是桥，会一直留着"
            RelayPropId.PLANT -> when (p.state) {
                RelayState.TREE -> "大树扎下了根。它是什么时候长出来的？"
                else -> "幼苗 · 种在浇过水的花盆里过一夜，会长成树"
            }
            RelayPropId.FRUIT -> when (p.state) {
                RelayState.GREEN -> "青果还轻，过一夜才成熟。"
                RelayState.GOLDEN -> "金果 · 够重，能压下踏板"
                else -> "果实"
            }
            RelayPropId.KETTLE -> when (p.state) {
                RelayState.WATER_FULL -> "满满一壶水，提起来沉甸甸的。"
                RelayState.WATER_HALF -> "水只剩一半了。"
                RelayState.WATER_EMPTY -> "空水壶 · 压不动踏板"
                RelayState.ICE_FULL -> "冰满壶 · 够重，但倒不出水"
                RelayState.ICE_HALF -> "冰半壶 · 太轻"
                else -> "水壶"
            }
            RelayPropId.KEY -> when (p.state) {
                RelayState.KEY_FROZEN -> "冰封钥匙 · 只有昨天的壁炉能化开"
                else -> "金钥匙 · 拖到当天的门锁上就能开门"
            }
        }
    }

    fun updateGazeHover(hitEntity: Entity?, world: RelayWorld, activeEra: Era) {
        if (activeDragRig != null) return

        val switchEra = hitEntity?.let { stageSwitchByEntity[it] }
        if (switchEra != null && switchEra != activeEra) {
            hoveredRig = null
            hoveredSwitchEra = switchEra
            session.hoveredLabel = "切换到「${switchEra.label}」· 轻捏这间屋子"
            return
        }

        val rig = hitEntity?.let { propRigByEntity[it] }
        if (rig != null && rig.entity.enabled) {
            if (rig.era != null && rig.era != activeEra) {
                hoveredRig = null
                hoveredSwitchEra = rig.era
                session.hoveredLabel = "切换到「${rig.era.label}」· 轻捏这间屋子"
                return
            }
            if (rig.era == null) {
                val vaulted = world.vault ?: run {
                    hoveredRig = null
                    hoveredSwitchEra = null
                    session.hoveredLabel = null
                    return
                }
                hoveredRig = rig
                hoveredSwitchEra = null
                session.hoveredLabel = "保管箱里的「${labelOf(vaulted.id, vaulted.state)}」(1/1) · 拖到任意一天放下"
                return
            }
            val pid = rig.propId ?: return
            hoveredRig = rig
            hoveredSwitchEra = null
            session.hoveredLabel = hoverDescription(world, rig.era, pid)
            return
        }

        hoveredRig = null
        hoveredSwitchEra = null
        session.hoveredLabel = null
    }

    fun handleTap(hitEntity: Entity?, session: ChronosSession) {
        if (hitEntity == null || !session.stageReady) return
        val switchEra = stageSwitchByEntity[hitEntity] ?: propRigByEntity[hitEntity]?.era ?: return
        if (switchEra != session.activeEra) {
            Log.i("ChronosStage", "Pinch-tap switch era: ${session.activeEra} -> $switchEra")
            hoveredSwitchEra = null
            session.focusEra(switchEra)
        }
    }

    fun beginInteraction(hitEntity: Entity?, session: ChronosSession) {
        if (!session.stageReady || session.world.won) return
        activeDragRig = null
        session.dragInstruction = null
        pendingSwitchEra = null
        snappedSlot = null
        snappedEra = null
        totalDragDist = 0f
        pouringNow = false
        dragStartMs = SystemClock.uptimeMillis()

        val world = session.world
        val activeEra = session.activeEra

        val switchEra = hitEntity?.let { stageSwitchByEntity[it] }
        if (switchEra != null && switchEra != activeEra) {
            pendingSwitchEra = switchEra
            return
        }

        val rig = hitEntity?.let { propRigByEntity[it] } ?: return
        if (!rig.entity.enabled) return
        if (rig.era != null && rig.era != activeEra) {
            pendingSwitchEra = rig.era
            return
        }
        if (rig.era == null && world.vault == null) return

        activeDragRig = rig
        dragStagePos = if (rig.era != null) eraLocalToStage(rig.era, rig.renderedLocalPos) else VAULT_ITEM_POS

        // Show the violet Time-Vault drop aura whenever dragging ANY room prop while the Vault is empty
        if (rig.era != null && world.vault == null && !world.won) {
            vaultDropAura?.enabled = true
        }
    }

    private fun dragIdentity(world: RelayWorld, rig: PropRig): Pair<RelayPropId, RelayState>? {
        if (rig.era == null) {
            val v = world.vault ?: return null
            return v.id to v.state
        }
        val id = rig.propId ?: return null
        return id to world.placement(id, rig.era).state
    }

    /** Slots the dragged prop could snap onto in [era] right now, with where each one is. */
    private fun snapCandidates(
        world: RelayWorld,
        rig: PropRig,
        era: Era,
        propId: RelayPropId,
        state: RelayState,
    ): List<Pair<RelaySlot, Vector3>> {
        val allowed = engine.allowedSlots(propId, state)
        return world.slots(era).mapNotNull { slot ->
            if (slot == RelaySlot.FLOOR || slot !in allowed) return@mapNotNull null
            if (rig.era == null && !engine.canDrop(world, era, slot)) return@mapNotNull null
            StageGeometry.slotPosition(slot, world.level)?.let { slot to it }
        }
    }

    private fun canPourNow(world: RelayWorld, era: Era, propId: RelayPropId, state: RelayState): Boolean =
        propId == RelayPropId.KETTLE &&
            (state == RelayState.WATER_FULL || state == RelayState.WATER_HALF) &&
            world.placement(RelayPropId.PLANT, era).let { it.state == RelayState.SAPLING && it.location == RelaySlot.POT } &&
            !world.potWet[era.ordinal]

    fun updateDrag(dxMeters: Float, dyMeters: Float, dzMeters: Float, world: RelayWorld) {
        val rig = activeDragRig ?: return
        // 1:1 hand tracking: the prop moves exactly as far as the hand (container scale compensated)
        val s = stageScale.coerceAtLeast(0.25f)
        val gain = 1f / s
        val sx = dxMeters * gain
        val sy = dyMeters * gain
        val sz = dzMeters * gain
        totalDragDist += sqrt(sx * sx + sy * sy + sz * sz)

        dragStagePos = Vector3(
            (dragStagePos.x + sx).coerceIn(-0.78f, 0.78f),
            (dragStagePos.y + sy).coerceIn(-0.30f, 0.34f),
            (dragStagePos.z + sz).coerceIn(-0.22f, 0.36f),
        )

        val (propId, propState) = dragIdentity(world, rig) ?: return
        val dropEra = if (rig.era != null) rig.era else resolveVaultDropEra(session.activeEra, dragStagePos)
        val local = stageToEraLocal(dropEra, dragStagePos)
        val overVault = StageGeometry.isVaultDrop(dragStagePos)
        val snapped = if (overVault) null else StageGeometry.nearestSlot(snapCandidates(world, rig, dropEra, propId, propState), local)
        val overPour = !overVault && rig.era != null && canPourNow(world, dropEra, propId, propState) &&
            StageGeometry.dist2D(local, POT_POS) < StageGeometry.POUR_RADIUS
        snappedSlot = snapped
        snappedEra = dropEra
        pouringNow = overPour

        session.dragInstruction = when {
            overVault && rig.era == null -> "拖到小屋里，松开取出。"
            overVault && world.vault != null -> "保管箱只能留住一件物品。"
            overVault -> "松开，把${propId.label}留在时间之外。"
            overPour -> "松开，给幼苗浇水。"
            snapped == RelaySlot.CHASM -> "松开，让小人过桥。"
            snapped != null -> "松开，放到这里。"
            world.teachBridge && propId == RelayPropId.PLANK -> "把木板拖到河上的绿圈。"
            else -> null
        }
        val targetLocal: Vector3? = when {
            overVault && rig.era != null && world.vault == null -> stageToEraLocal(dropEra, VAULT_ITEM_POS)
            overPour -> Vector3(POT_POS.x + 0.030f, FLOOR_Y + 0.062f, POT_POS.z)
            snapped != null -> StageGeometry.slotPosition(snapped, world.level)
            else -> null
        }
        if (propId == RelayPropId.PLANK && rig.era != null) {
            val laid = snapped == RelaySlot.CHASM
            eraRigs[rig.era]?.plankLaid?.enabled = laid
            rig.variants[RelayState.NONE]?.enabled = !laid
        }

        if (rig.era != null) {
            if (targetLocal != null) {
                rig.entity.move(targetLocal.x, targetLocal.y, targetLocal.z)
            } else {
                rig.entity.move(
                    local.x.coerceIn(-0.26f, 0.26f),
                    local.y.coerceAtLeast(-0.24f),
                    local.z.coerceIn(-0.08f, 0.34f),
                )
            }
        } else if (targetLocal != null) {
            val stageTarget = eraLocalToStage(dropEra, targetLocal)
            rig.entity.move(stageTarget.x, stageTarget.y, stageTarget.z)
        } else {
            rig.entity.move(dragStagePos.x, dragStagePos.y, dragStagePos.z)
        }
        rig.entity.turn(roll = if (overPour) 42f else 0f)

        greenTargetAura?.apply {
            enabled = snapped != null && targetLocal != null
            if (snapped != null && targetLocal != null) {
                val p = eraLocalToStage(dropEra, targetLocal)
                move(p.x, p.y, p.z)
            }
        }
        if (overPour && targetLocal != null) pourOrigin = eraLocalToStage(dropEra, targetLocal)
    }

    fun endInteraction(session: ChronosSession) {
        val switchEra = pendingSwitchEra
        if (switchEra != null) {
            pendingSwitchEra = null
            session.focusEra(switchEra)
            return
        }

        val rig = activeDragRig ?: return
        val world = session.world
        val activeEra = session.activeEra
        val isQuickTap = StageGeometry.isQuickTap(totalDragDist, SystemClock.uptimeMillis() - dragStartMs)
        val snapped = snappedSlot
        val targetEra = snappedEra ?: activeEra
        val releasedAt = dragStagePos

        if (isQuickTap) {
            clearActiveDragOverlays()
            handleTap(rig.entity, session)
            forceRerender(session)
            return
        }

        // Case A: dragging a room prop
        if (rig.era != null && rig.propId != null) {
            val era = rig.era
            val pid = rig.propId
            clearActiveDragOverlays()

            if (StageGeometry.isVaultDrop(dragStagePos) && !world.won) {
                val res = session.execute(RelayCommand.StoreInVault(era, pid))
                if (!res.accepted) flashReject(VAULT_ITEM_POS)
                forceRerender(session)
                return
            }

            val local = stageToEraLocal(era, dragStagePos)
            val state = world.placement(pid, era).state
            if (canPourNow(world, era, pid, state) && StageGeometry.dist2D(local, POT_POS) < StageGeometry.POUR_RADIUS) {
                val res = session.execute(RelayCommand.PourWater(era))
                if (!res.accepted) flashReject(releasedAt)
                forceRerender(session)
                return
            }
            if (snapped != null) {
                val res = session.execute(RelayCommand.MoveProp(era, pid, snapped))
                if (!res.accepted) flashReject(releasedAt)
            } else {
                val settled = StageGeometry.settleFreeDrop(
                    pid, local, obstaclesIn(world, era), RelaySlot.CHASM in world.slots(era), occupiedFloorPositions(world, era, pid),
                )
                val res = session.execute(RelayCommand.MoveProp(era, pid, RelaySlot.FLOOR))
                if (res.accepted) recordFreePosForward(pid, era, settled) else flashReject(releasedAt)
            }
            forceRerender(session)
            return
        }

        // Case B: dragging the vaulted item OUT of the Time-Vault into a room
        val vaulted = world.vault
        if (rig.era == null && vaulted != null) {
            if (StageGeometry.isVaultDrop(dragStagePos)) {
                cancelInteraction()
                return
            }
            clearActiveDragOverlays()
            val local = stageToEraLocal(targetEra, dragStagePos)
            if (snapped != null) {
                val res = session.execute(RelayCommand.DropFromVault(targetEra, snapped))
                if (!res.accepted) flashReject(releasedAt)
            } else {
                val settled = StageGeometry.settleFreeDrop(
                    vaulted.id, local, obstaclesIn(world, targetEra), RelaySlot.CHASM in world.slots(targetEra),
                    occupiedFloorPositions(world, targetEra, vaulted.id),
                )
                val res = session.execute(RelayCommand.DropFromVault(targetEra, RelaySlot.FLOOR))
                if (res.accepted) recordFreePosForward(vaulted.id, targetEra, settled) else flashReject(releasedAt)
            }
            forceRerender(session)
            return
        }

        cancelInteraction()
    }

    private fun obstaclesIn(world: RelayWorld, era: Era): List<StageObstacle> = buildList {
        add(StageObstacle(ROBOT_START.x, ROBOT_START.z, 0.030f))
        val slots = world.slots(era)
        if (RelaySlot.POT in slots) add(StageObstacle(POT_POS.x, POT_POS.z, 0.026f))
        if (RelaySlot.PLATE in slots) {
            val plate = StageGeometry.platePosition(world.level)
            add(StageObstacle(plate.x, plate.z, 0.034f))
        }
        if (Era.entries.any { RelaySlot.HEARTH in world.slots(it) }) {
            val fireplace = StageGeometry.FIREPLACE_POS
            add(StageObstacle(fireplace.x, fireplace.z + 0.004f, 0.046f))
        }
    }

    /** Floor spots already taken by other props lying around in [era]. */
    private fun occupiedFloorPositions(world: RelayWorld, era: Era, exclude: RelayPropId): List<Vector3> =
        world.props.keys.mapNotNull { id ->
            if (id == exclude) return@mapNotNull null
            if (world.placement(id, era).location == RelaySlot.FLOOR) {
                freeLocalPos[id to era] ?: StageGeometry.defaultRestPos(world.level, id)
            } else {
                null
            }
        }

    /** Red "not here" pulse at [stagePos] whenever a command is refused. */
    private fun flashReject(stagePos: Vector3) {
        rejectPos = stagePos
        rejectTimer = 0.55f
    }

    fun cancelInteraction() {
        val rig = activeDragRig
        if (rig != null) {
            rig.entity.move(rig.renderedLocalPos.x, rig.renderedLocalPos.y, rig.renderedLocalPos.z)
            rig.entity.turn(pitch = rig.renderedPitch, roll = 0f)
        }
        clearActiveDragOverlays()
        if (rig != null) forceRerender(session)
    }

    private fun clearActiveDragOverlays() {
        activeDragRig = null
        session.dragInstruction = null
        pendingSwitchEra = null
        pouringNow = false
        snappedSlot = null
        snappedEra = null
        greenTargetAura?.enabled = false
        vaultDropAura?.enabled = false
        waterDrops.forEach { it.enabled = false }
    }

    private fun forceRerender(session: ChronosSession) {
        previousWorld = null
        render(session.world, session.activeEra, stageScale, session.focusZoomMultiplier)
    }

    private fun resolveVaultDropEra(activeEra: Era, stagePos: Vector3): Era =
        StageGeometry.resolveVaultDropEra(activeEra, stagePos, Era.entries.associateWith { eraCenterInStage(it) })

    private fun eraCenterInStage(era: Era): Vector3 =
        StageGeometry.eraCenterInStage(eraRigs[era]?.anim ?: StageGeometry.computeTargetAnim(era, Era.PAST, 1.55f))

    // =========================================================================
    // Pure Single-Source-of-Truth Render Loop
    // =========================================================================
    fun render(
        world: RelayWorld,
        activeEra: Era,
        scale: Float,
        focusZoom: Float,
    ) {
        val container = root ?: return
        stageScale = scale
        if (previousScale != scale) {
            previousScale = scale
            container.transform.setScaleVector(Vector3(scale, scale, scale))
        }
        if (mountedLevel != world.level) return

        val snd = world.lastSound
        if (snd != null && snd.cue == SoundCue.REWRITE && snd.serial != lastRewriteSerial) {
            lastRewriteSerial = snd.serial
            rewriteFlashTimer = 0.85f
        }

        if (previousWorld == world && previousActiveEra == activeEra) return
        previousWorld = world
        previousActiveEra = activeEra

        // 1. Foreground Time-Vault strictly from `world.vault`
        val vaulted = world.vault
        vaultItemHolder?.apply {
            enabled = vaulted != null
            if (activeDragRig?.entity != this) {
                move(VAULT_ITEM_POS.x, VAULT_ITEM_POS.y, VAULT_ITEM_POS.z)
                turn(pitch = 0f, yaw = 0f, roll = 0f)
            }
        }
        val activeVaultKey = vaulted?.let { it.id to it.state }
        for ((key, model) in vaultItemModels) {
            model.enabled = (key == activeVaultKey)
        }

        // 2. Render ALL 3 days strictly from `world`
        for (era in Era.entries) {
            val rig = eraRigs[era] ?: continue
            val isActive = era == activeEra
            rig.activeAura?.enabled = isActive
            rig.stageSwitchCollider?.enabled = !isActive
            rig.light?.apply {
                color = eraWarmLight(era)
                intensity = if (isActive) 1.95f else 1.12f
            }

            for ((propId, propRig) in rig.propRigs) {
                renderPropRig(rig, propRig, propId, world)
            }

            // Room furniture that depends on the world
            val slots = world.slots(era)
            rig.potDry?.enabled = RelaySlot.POT in slots && !world.potWet[era.ordinal]
            rig.potWet?.enabled = RelaySlot.POT in slots && world.potWet[era.ordinal]
            if (RelaySlot.PLATE in slots) {
                val weighted = world.isGateOpen(RelayGate.PLATE, era)
                val plate = StageGeometry.platePosition(world.level)
                rig.plateModel?.move(plate.x, if (weighted) FLOOR_Y - 0.004f else FLOOR_Y, plate.z)
                rig.conduitMat?.setBaseColor(if (weighted) emeraldGlow else brassConduit)
                rig.conduitLedMat?.setBaseColor(if (weighted) emeraldGlow else redOff)
            }
            rig.doorPadlock?.enabled = RelaySlot.DOOR in slots && world.placement(RelayPropId.KEY, era).location != RelaySlot.DOOR

            // The robot stands in the earliest day it has not passed; that day's door swings open as it leaves
            val robotHere = era == world.robotEra && !world.won
            rig.robot?.enabled = robotHere
            if (robotHere) {
                val walk = (world.robotWalkMs.toFloat() / ROBOT_WALK_MS).coerceIn(0f, 1f)
                val door = StageGeometry.ROBOT_DOOR
                rig.robot?.move(
                    ROBOT_START.x + (door.x - ROBOT_START.x) * walk,
                    ROBOT_START.y + 0.003f * sin(walk * 12f * PI.toFloat()),
                    ROBOT_START.z + (door.z - ROBOT_START.z) * walk,
                )
            }
            val passed = world.won || world.robotEra.ordinal > era.ordinal
            rig.exitDoorHinge?.turn(yaw = if (passed) -98f else 0f)
        }
    }

    private fun renderPropRig(
        eraRig: EraStageRig,
        propRig: PropRig,
        propId: RelayPropId,
        world: RelayWorld,
    ) {
        val era = eraRig.era
        val p = world.placement(propId, era)
        val visible = p.isPresent
        propRig.entity.enabled = visible
        if (activeDragRig == propRig) return
        val laid = propId == RelayPropId.PLANK && p.location == RelaySlot.CHASM
        if (propId == RelayPropId.PLANK) {
            val bridge = eraRig.plankLaid
            if (laid && bridge?.enabled == false) {
                eraRig.bridgeTime = 0.24f + era.ordinal * 0.18f
            } else if (!laid) {
                eraRig.bridgeTime = 0f
                bridge?.turn()
                bridge?.move(0f, 0f, 0f)
            }
            bridge?.enabled = laid
        }
        if (!visible) return

        val free = freeLocalPos[propId to era]
        val pos = StageGeometry.computeLocalPosition(world.level, propId, p, free)
        val pitch = if (propId == RelayPropId.PLANK && p.location == RelaySlot.FLOOR && free == null && !StageGeometry.hasFireplace(world.level)) {
            StageGeometry.PLANK_LEAN_PITCH
        } else {
            0f
        }
        propRig.renderedLocalPos = pos
        propRig.renderedPitch = pitch

        if (activeDragRig != propRig) {
            propRig.entity.move(pos.x, pos.y, pos.z)
            propRig.entity.turn(pitch = pitch, roll = 0f)
        }
        for ((variantState, child) in propRig.variants) {
            child.enabled = !laid && variantState == p.state
        }
    }

    fun tick(
        dt: Float,
        world: RelayWorld,
        activeEra: Era,
        focusZoom: Float,
    ) {
        pulsePhase = (pulsePhase + dt) % 100f
        updateHintBeacons(world, activeEra)
        if (activeDragRig == null) vaultDropAura?.enabled = hintVaultTarget

        val lerpAlpha = (dt * 9.5f).coerceIn(0f, 1f)
        for (era in Era.entries) {
            val rig = eraRigs[era] ?: continue
            val target = StageGeometry.computeTargetAnim(era, activeEra, focusZoom)
            rig.anim.x += (target.x - rig.anim.x) * lerpAlpha
            rig.anim.y += (target.y - rig.anim.y) * lerpAlpha
            rig.anim.z += (target.z - rig.anim.z) * lerpAlpha
            rig.anim.yaw += (target.yaw - rig.anim.yaw) * lerpAlpha
            rig.anim.scale += (target.scale - rig.anim.scale) * lerpAlpha
            applyEraTransform(rig)

            val showSwitchHover = ((hoveredSwitchEra == era || hintSwitchEra == era) && era != activeEra && activeDragRig == null)
            rig.hoverSwitchAura?.apply {
                enabled = showSwitchHover
                if (showSwitchHover) {
                    val pulse = 1.0f + 0.045f * sin(pulsePhase * 4.5f)
                    transform.setScaleVector(Vector3(pulse, 1f, pulse))
                }
            }
            if (rig.bridgeTime > 0f) {
                rig.bridgeTime = (rig.bridgeTime - dt).coerceAtLeast(0f)
                val tilt = (rig.bridgeTime / 0.24f).coerceAtMost(1f)
                rig.plankLaid?.turn(roll = 82f * tilt)
                rig.plankLaid?.move(0f, 0.051f * sin(tilt * 1.43f), 0f)
            }
            if (era == Era.FUTURE) {
                rig.frostFlakes.forEachIndexed { i, flake -> flake.turn(yaw = pulsePhase * (18f + i * 8f)) }
            }
        }

        if (world.vault != null && activeDragRig?.entity != vaultItemHolder) {
            vaultItemHolder?.move(
                VAULT_ITEM_POS.x,
                VAULT_ITEM_POS.y + 0.004f * sin(pulsePhase * 2.6f),
                VAULT_ITEM_POS.z,
            )
            vaultItemHolder?.turn(yaw = pulsePhase * 42f)
        }

        if (rejectTimer > 0f) {
            rejectTimer = (rejectTimer - dt).coerceAtLeast(0f)
            val s = 0.012f + 0.010f * abs(sin(pulsePhase * 14f))
            rejectOrb?.apply {
                enabled = true
                move(rejectPos.x, rejectPos.y, rejectPos.z)
                transform.setScaleVector(Vector3(s, s, s))
            }
        } else {
            rejectOrb?.enabled = false
        }

        if (rewriteFlashTimer > 0f) {
            rewriteFlashTimer = (rewriteFlashTimer - dt).coerceAtLeast(0f)
            causalMat?.setBaseColor(vaultViolet)
        } else {
            causalMat?.setBaseColor(goldGlow)
        }
        causalChevrons.forEachIndexed { idx, chev ->
            val wave = 0.85f + 0.25f * sin(pulsePhase * 4.2f - idx * 0.8f)
            chev.transform.setScaleVector(Vector3(0.006f * wave, 0.014f * wave, 0.006f * wave))
        }

        val hr = hoveredRig
        if (hr != null && activeDragRig == null && hr.entity.enabled) {
            val baseStage = if (hr.era != null) {
                eraLocalToStage(hr.era, Vector3(hr.renderedLocalPos.x, hr.renderedLocalPos.y + 0.002f, hr.renderedLocalPos.z))
            } else {
                Vector3(VAULT_ITEM_POS.x, VAULT_ITEM_POS.y - 0.004f, VAULT_ITEM_POS.z)
            }
            val eraScale = if (hr.era != null) (eraRigs[hr.era]?.anim?.scale ?: 1f) else 1f
            val pulse = hr.auraDiameter * eraScale * (1.0f + 0.08f * sin(pulsePhase * 4.8f))
            gazePropAura?.apply {
                enabled = true
                move(baseStage.x, baseStage.y, baseStage.z)
                transform.setScaleVector(Vector3(pulse, 1f, pulse))
            }
        } else {
            gazePropAura?.enabled = false
        }

        if (greenTargetAura?.enabled == true) {
            val gp = 0.140f * (1.0f + 0.12f * sin(pulsePhase * 5.2f))
            greenTargetAura?.transform?.setScaleVector(Vector3(gp, 1f, gp))
        }
        if (vaultDropAura?.enabled == true) {
            val vp = 0.185f * (1.0f + 0.10f * sin(pulsePhase * 5.0f))
            vaultDropAura?.transform?.setScaleVector(Vector3(vp, 1f, vp))
        }

        hintPropAura?.apply {
            val p = hintPropStage
            enabled = p != null
            if (p != null) {
                move(p.x, p.y + 0.002f, p.z)
                val s = hintPropSize * (1.0f + 0.10f * sin(pulsePhase * 4.8f))
                transform.setScaleVector(Vector3(s, 1f, s))
            }
        }
        hintTargetAura?.apply {
            val p = hintTargetStage
            enabled = p != null
            if (p != null) {
                move(p.x, p.y, p.z)
                val s = 0.140f * (1.0f + 0.12f * sin(pulsePhase * 5.2f))
                transform.setScaleVector(Vector3(s, 1f, s))
            }
        }

        if (pouringNow && activeDragRig != null) {
            waterDrops.forEachIndexed { idx, drop ->
                drop.enabled = true
                val cyc = (pulsePhase * 2.8f + idx * 0.20f) % 1f
                drop.move(
                    pourOrigin.x - 0.032f + (idx - 2f) * 0.004f,
                    pourOrigin.y + 0.024f - cyc * 0.072f,
                    pourOrigin.z,
                )
            }
        } else {
            waterDrops.forEach { it.enabled = false }
        }
    }

    private fun clearHintBeacons() {
        hintPropStage = null
        hintTargetStage = null
        hintVaultTarget = false
        hintSwitchEra = null
    }

    /**
     * Guide rings for the single next step, for the opening gesture or after pressing 「提示」: cyan = the prop to
     * take, green = where it goes, violet = the Time-Vault; a pulsing side cabin means "that step is on that day".
     */
    private fun updateHintBeacons(world: RelayWorld, activeEra: Era) {
        clearHintBeacons()
        if ((!session.hintVisible && !world.teachBridge) || world.won || world.clearPath) return
        if (activeDragRig != null) {
            if (world.teachBridge && activeDragRig?.propId == RelayPropId.PLANK &&
                activeDragRig?.era == Era.PAST && snappedSlot == null && !StageGeometry.isVaultDrop(dragStagePos)
            ) {
                hintTargetStage = eraLocalToStage(Era.PAST, StageGeometry.CHASM_BRIDGE_TARGET)
            }
            return
        }
        val command = session.hint?.command ?: return
        fun propStage(era: Era, propId: RelayPropId): Vector3? {
            val rig = eraRigs[era]?.propRigs[propId] ?: return null
            if (!rig.entity.enabled) return null
            hintPropSize = rig.auraDiameter * (eraRigs[era]?.anim?.scale ?: 1f)
            return eraLocalToStage(era, rig.renderedLocalPos)
        }
        when (command) {
            is RelayCommand.MoveProp -> {
                hintPropStage = propStage(command.era, command.propId)
                val local = StageGeometry.slotPosition(command.slot, world.level) ?: StageGeometry.defaultRestPos(world.level, command.propId)
                hintTargetStage = eraLocalToStage(command.era, local)
                hintSwitchEra = command.era
            }
            is RelayCommand.StoreInVault -> {
                hintPropStage = propStage(command.era, command.propId)
                hintVaultTarget = true
                hintSwitchEra = command.era
            }
            is RelayCommand.DropFromVault -> {
                hintPropStage = VAULT_ITEM_POS
                hintPropSize = 0.125f
                val local = StageGeometry.slotPosition(command.slot, world.level)
                    ?: StageGeometry.defaultRestPos(world.level, world.vault?.id ?: return)
                hintTargetStage = eraLocalToStage(command.era, local)
                hintSwitchEra = command.era
            }
            is RelayCommand.PourWater -> {
                hintPropStage = propStage(command.era, RelayPropId.KETTLE)
                hintTargetStage = eraLocalToStage(command.era, Vector3(POT_POS.x, FLOOR_Y + 0.036f, POT_POS.z))
                hintSwitchEra = command.era
            }
        }
        if (hintSwitchEra == activeEra) hintSwitchEra = null
    }

    private fun applyEraTransform(rig: EraStageRig) {
        val s = rig.anim.scale
        rig.root.move(rig.anim.x, rig.anim.y, rig.anim.z)
        rig.root.turn(yaw = rig.anim.yaw)
        rig.root.transform.setScaleVector(Vector3(s, s, s))
    }

    private fun eraLocalToStage(era: Era, local: Vector3): Vector3 =
        StageGeometry.localToStage(eraRigs[era]?.anim ?: StageGeometry.computeTargetAnim(era, Era.PAST, 1.55f), local)

    private fun stageToEraLocal(era: Era, stage: Vector3): Vector3 =
        StageGeometry.stageToLocal(eraRigs[era]?.anim ?: StageGeometry.computeTargetAnim(era, Era.PAST, 1.55f), stage)

    fun destroy() {
        clearStageContent()
        sharedMaterials.values.forEach { runCatching { it.close() } }
        sharedMaterials.clear()
        root?.destroy()
        root = null
    }

    private fun uniqueMat(color: Color4): UnlitMaterial =
        UnlitMaterial.create().apply {
            toGlobal()
            setBaseColor(color)
            dynamicMaterials += this
        }

    private suspend fun Entity.placeGlb(
        fileName: String,
        x: Float,
        y: Float,
        z: Float,
        scale: Float = 1.0f,
    ): Entity? {
        val model = ModelLibrary.loadInstance(context, fileName, scale) ?: return null
        model.move(x, y, z)
        addChild(model)
        return model
    }

    private fun Entity.group(x: Float, y: Float, z: Float): Entity =
        Entity().also { it.move(x, y, z); addChild(it) }

    private fun Entity.box(
        x: Float, y: Float, z: Float,
        w: Float, h: Float, d: Float,
        color: Color4,
    ): ModelEntity = primModel(checkNotNull(primitives).box, color, x, y, z, w, h, d)

    private fun Entity.sphere(
        x: Float, y: Float, z: Float,
        radius: Float, color: Color4,
    ): ModelEntity = primModel(checkNotNull(primitives).sphere, color, x, y, z, radius, radius, radius)

    private fun Entity.cone(
        x: Float, y: Float, z: Float,
        radius: Float, height: Float, color: Color4,
    ): ModelEntity = primModel(checkNotNull(primitives).cone, color, x, y, z, radius, height, radius)

    private fun Entity.primModel(
        mesh: MeshResource,
        color: Color4,
        x: Float, y: Float, z: Float,
        sx: Float, sy: Float, sz: Float,
    ): ModelEntity {
        val paint = sharedMaterials.getOrPut(color) {
            UnlitMaterial.create().apply {
                toGlobal()
                setBaseColor(color)
            }
        }
        return ModelEntity(mesh, paint).also { entity ->
            entity.move(x, y, z)
            entity.transform.setScaleVector(Vector3(sx, sy, sz))
            addChild(entity)
        }
    }
}

private fun eraWarmLight(era: Era): Color4 = when (era) {
    Era.PAST -> Color4(1.0f, 0.80f, 0.46f, 1.0f)
    Era.PRESENT -> Color4(1.0f, 0.98f, 0.90f, 1.0f)
    Era.FUTURE -> Color4(0.54f, 0.90f, 1.0f, 1.0f)
}

private val Entity.transform: TransformComponent
    get() = checkNotNull(components[TransformComponent::class.java])

private fun Entity.move(x: Float, y: Float, z: Float) {
    transform.setPosition(Vector3(x, y, z))
}

private fun Entity.turn(pitch: Float = 0f, yaw: Float = 0f, roll: Float = 0f) {
    transform.setEulerAngles(EulerAngles(pitch = pitch, yaw = yaw, roll = roll))
}
