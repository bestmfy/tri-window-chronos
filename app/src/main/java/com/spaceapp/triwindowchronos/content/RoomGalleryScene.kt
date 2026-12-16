package com.spaceapp.triwindowchronos.content

import android.content.Context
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
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.PointLightComponent
import com.pico.spatial.core.ecs.TransformComponent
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
import com.spaceapp.triwindowchronos.RelayLevel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 3D Room Collection & 2x2 Jigsaw Assembly Gallery (时空藏馆 · 房间拼图):
 * Each cleared level (1..4) grants its completed miniature room tile.
 * In this spatial gallery, players physically pinch-grab each collected miniature room
 * from the front collection tray and snap it into its matching quadrant on the 2x2 Architect's
 * Jigsaw Pedestal. Assembling all 4 rooms fuses them into ONE complete panoramic mansion and
 * unlocks Hidden Finale Level 5 (《时之枢纽》)!
 */
@Composable
internal fun RoomGalleryViewport(
    modifier: Modifier,
    session: ChronosSession,
) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val collected = session.collectedRooms
    val assembled = session.assembledRooms
    val scaleMult = session.stageScaleMultiplier
    val gallery = remember { RoomGalleryScene(context, session) }

    DisposableEffect(gallery) {
        onDispose { gallery.destroy() }
    }

    LaunchedEffect(gallery) {
        var previous = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val dt = (now - previous).coerceAtMost(50_000_000L) / 1_000_000_000f
            gallery.tick(dt, session.collectedRooms, session.assembledRooms)
            previous = now
        }
    }

    BoxWithConstraints(modifier) {
        val converter = LocalPhysicalLengthConverter.current
        val depth = 1320.dp
        val halfW = converter.dpToLength(maxWidth, LengthUnit.Meters) * 0.5f
        val halfH = converter.dpToLength(maxHeight, LengthUnit.Meters) * 0.5f
        val halfD = converter.dpToLength(depth, LengthUnit.Meters) * 0.5f
        val maxSafeScale = minOf(
            (halfW * 0.90f) / 0.56f,
            (halfH * 0.90f) / 0.34f,
            (halfD * 0.88f) / 0.36f,
            1.48f,
        ).coerceAtLeast(0.35f)
        val effectiveScale = (maxSafeScale * (scaleMult / 1.18f)).coerceIn(0.35f, maxSafeScale)

        SpatialView(
            modifier = Modifier
                .fillMaxSize()
                .depth(depth)
                .pointerInput(context, gallery) {
                    detectSpatialPointerEvent(context, TargetEntity.any()) { pointers ->
                        gallery.updateHover(pointers.firstOrNull()?.targetedEntity, session.collectedRooms, session.assembledRooms)
                        false
                    }
                }
                .pointerInput(context, gallery) {
                    detectSpatialDragGesture(
                        context = context,
                        targetedToEntity = TargetEntity.any(),
                        onDragStart = { _, start ->
                            gallery.beginDrag(start.targetEntity, session.collectedRooms, session.assembledRooms)
                        },
                        onDrag = { drag ->
                            val d = drag.dragAmount
                            val mx = converter.dpToLength((d.x / density).dp, LengthUnit.Meters)
                            val my = -converter.dpToLength((d.y / density).dp, LengthUnit.Meters)
                            val mz = converter.dpToLength((d.z / density).dp, LengthUnit.Meters)
                            gallery.updateDrag(mx, my, mz)
                        },
                        onDragEnd = { gallery.endDrag(session) },
                        onDragCancel = { gallery.cancelDrag() },
                    )
                }
                .pointerInput(context, gallery) {
                    detectSpatialTapGesture(
                        context = context,
                        targetedToEntity = TargetEntity.any(),
                        onTap = { tap -> gallery.handleTap(tap.targetEntity, session) },
                    )
                },
            initial = { content, _ ->
                val prims = StagePrimitives.getOrCreate()
                content.addEntity(gallery.mount(prims))
                gallery.buildGallery()
            },
            update = { _, _ ->
                gallery.render(collected, assembled, effectiveScale)
            },
        )
    }
}

private class JigsawPieceRig(
    val level: RelayLevel,
    val trayPos: Vector3,
    val slotPos: Vector3,
    val entity: Entity,
    val hoverAura: Entity?,
    val slotTargetAura: Entity?,
) {
    var curPos: Vector3 = trayPos
    var curScale: Float = 0.62f
}

private class RoomGalleryScene(
    private val context: Context,
    private val session: ChronosSession,
) {
    private val buildMutex = Mutex()
    private var primitives: StagePrimitives? = null
    private var root: Entity? = null
    private var galleryRoot: Entity? = null
    private var built = false

    private val pieces = mutableMapOf<RelayLevel, JigsawPieceRig>()
    private val hitShapes = mutableListOf<ShapeResource>()
    private val pieceByEntity = mutableMapOf<Entity, JigsawPieceRig>()
    private var finaleCoreCrystal: Entity? = null
    private var finaleGoldAura: Entity? = null
    private val finaleOrbitRunes = mutableListOf<Entity>()
    private var finaleRuneMat: UnlitMaterial? = null
    private var unlockProgress = 0f

    private var stageScale = 1.0f
    private var previousScale: Float? = null
    private var pulsePhase = 0f

    private var hoveredPiece: JigsawPieceRig? = null
    private var draggingPiece: JigsawPieceRig? = null
    private var dragPos = Vector3(0f, 0f, 0f)
    private var totalDragDist = 0f

    fun mount(prims: StagePrimitives): Entity = Entity().also { container ->
        primitives = prims
        root = container
        val sun = Entity().apply {
            transform.setEulerAngles(EulerAngles(pitch = -38f, yaw = 22f))
            components.set(DirectionalLightComponent(Color4(1.0f, 0.95f, 0.88f, 1.0f), 3.0f))
        }
        val fill = Entity().apply {
            transform.setPosition(Vector3(0f, 0.30f, 0.68f))
            components.set(PointLightComponent(Color4(0.98f, 0.94f, 0.86f, 1.0f), 2.3f, 3.8f))
        }
        container.addChild(sun)
        container.addChild(fill)
    }

    suspend fun buildGallery() {
        buildMutex.withLock {
            val container = root ?: return
            if (built || primitives == null) return
            built = true

            val g = Entity()
            galleryRoot = g
            container.addChild(g)

            // Grand 2-Story 2x2 Architectural Dollhouse Shadowbox Frame (ZERO front/back occlusion!)
            val frameBaseY = -0.165f
            val frameZ = -0.055f
            g.placeGlb("jigsaw_pedestal.glb", 0f, frameBaseY, frameZ)

            // Central Finale Showcase Pedestal: rises with orbiting golden rune gems when all 4 rooms snap in!
            finaleCoreCrystal = g.placeGlb("chronos_crystal.glb", 0f, frameBaseY + 0.215f, frameZ + 0.145f, scale = 1.45f)
                ?.apply { enabled = false }
            finaleGoldAura = g.placeGlb("stage_aura_gold.glb", 0f, frameBaseY + 0.002f, frameZ, scale = 1.95f)
                ?.apply { enabled = false }
            val runeMat = UnlitMaterial.create().apply {
                toGlobal()
                setBaseColor(Color4(1.0f, 0.86f, 0.36f, 1.0f))
            }
            finaleRuneMat = runeMat
            val sphereMesh = checkNotNull(primitives).sphere
            repeat(4) {
                val orb = ModelEntity(sphereMesh, runeMat).apply {
                    transform.setScaleVector(Vector3(0.011f, 0.011f, 0.011f))
                    enabled = false
                }
                g.addChild(orb)
                finaleOrbitRunes += orb
            }

            // 4 open face-on 2-story mansion quadrants + 4 ergonomic front tray positions below
            val lowerY = frameBaseY + 0.022f
            val upperY = frameBaseY + 0.242f
            val layout = listOf(
                Triple(RelayLevel.BRIDGE, Vector3(-0.345f, -0.245f, 0.215f), Vector3(-0.162f, lowerY, frameZ + 0.004f)),
                Triple(RelayLevel.KETTLE, Vector3(-0.115f, -0.245f, 0.230f), Vector3(0.162f, lowerY, frameZ + 0.004f)),
                Triple(RelayLevel.TREE, Vector3(0.115f, -0.245f, 0.230f), Vector3(-0.162f, upperY, frameZ + 0.004f)),
                Triple(RelayLevel.KEY, Vector3(0.345f, -0.245f, 0.215f), Vector3(0.162f, upperY, frameZ + 0.004f)),
            )

            for ((level, trayPos, slotPos) in layout) {
                val slotAura = g.placeGlb("target_aura_green.glb", slotPos.x, slotPos.y + 0.010f, slotPos.z + 0.020f, scale = 0.26f)
                    ?.apply { enabled = false }
                val hoverAura = g.placeGlb("stage_aura_cyan.glb", trayPos.x, trayPos.y - 0.004f, trayPos.z, scale = 0.65f)
                    ?.apply { enabled = false }

                val pieceEntity = buildCompletedRoomMiniature(g, level, trayPos)
                val rig = JigsawPieceRig(
                    level = level,
                    trayPos = trayPos,
                    slotPos = slotPos,
                    entity = pieceEntity,
                    hoverAura = hoverAura,
                    slotTargetAura = slotAura,
                )
                pieces[level] = rig
                pieceByEntity[pieceEntity] = rig
            }

            render(session.collectedRooms, session.assembledRooms, stageScale)
        }
    }

    private suspend fun buildCompletedRoomMiniature(parent: Entity, level: RelayLevel, pos: Vector3): Entity {
        val room = Entity().apply {
            transform.setPosition(pos)
            transform.setScaleVector(Vector3(0.62f, 0.62f, 0.62f))
        }
        parent.addChild(room)

        // Completed iconic diorama per cleared level!
        val shell = if (level in listOf(RelayLevel.BRIDGE, RelayLevel.KETTLE, RelayLevel.KEY)) "cabin_chasm.glb" else "cabin_shell.glb"
        room.placeGlb(shell, 0f, 0f, 0f)
        room.placeGlb("wall_clock.glb", 0.088f, 0.088f, -0.072f)
        room.placeGlb("exit_door.glb", 0.138f, 0.024f, 0.020f)
        room.placeGlb("clockwork_robot.glb", 0.088f, 0.024f, 0.024f)?.apply {
            transform.setEulerAngles(EulerAngles(yaw = 90f))
        }

        when (level) {
            RelayLevel.BRIDGE -> {
                // the plank laid across the chasm, the sapling out of its pot
                room.placeGlb("bare_plank.glb", -0.049f, 0.044f, 0.036f)?.apply {
                    transform.setEulerAngles(EulerAngles(roll = -90f))
                }
                room.placeGlb("planter_pot.glb", 0.096f, 0.024f, 0.054f)
                room.placeGlb("sprout.glb", -0.062f, 0.024f, 0.014f)?.apply {
                    transform.setScaleVector(Vector3(1.8f, 1.8f, 1.8f))
                }
            }
            RelayLevel.KETTLE -> {
                // tomorrow's plate held down by the frozen full kettle
                room.placeGlb("mech_plate.glb", 0.040f, 0.024f, 0.034f)
                room.placeGlb("watering_can_ice_full.glb", 0.040f, 0.031f, 0.034f)
            }
            RelayLevel.TREE -> {
                // the tree is gone; tomorrow's plate is held down by the golden fruit
                room.placeGlb("planter_pot.glb", 0.096f, 0.024f, 0.054f)
                room.placeGlb("mech_plate.glb", 0.040f, 0.024f, 0.034f)
                room.placeGlb("golden_fruit.glb", 0.040f, 0.033f, 0.034f)
            }
            RelayLevel.KEY -> {
                // the key thawed at yesterday's fire, the lock open
                room.placeGlb("fireplace_fire.glb", -0.092f, 0.024f, -0.050f)
                room.placeGlb("hearth_grate.glb", -0.092f, 0.024f, 0.002f)
                room.placeGlb("golden_key.glb", 0.126f, 0.054f, 0.020f)
            }
            RelayLevel.HUB -> Unit // the finale is not a collectible room
        }

        // Attach hitbox + eye-gaze hover illumination directly on the miniature room
        val prims = checkNotNull(primitives)
        val shape = ShapeResource.createBox(Vector3(0.32f, 0.22f, 0.22f)).apply { toGlobal() }.also { hitShapes += it }
        room.components.set(InteractableComponent())
        room.components.set(HoverEffectComponent())
        room.components.set(CollisionComponent(collisionShape = listOf(shape), physicsMaterial = prims.physics))
        room.enabled = false
        return room
    }

    fun updateHover(hitEntity: Entity?, collected: Set<RelayLevel>, assembled: Set<RelayLevel>) {
        if (draggingPiece != null) return
        val rig = hitEntity?.let { pieceByEntity[it] }
        if (rig != null && rig.level in collected && rig.level !in assembled) {
            hoveredPiece = rig
            session.hoveredLabel = "🧩 收藏房间「${rig.level.title}」· 捏住拖到 2×2 拼图底座里它自己的格子（或轻捏自动拼入）"
        } else if (rig != null && rig.level in assembled) {
            hoveredPiece = null
            session.hoveredLabel = "✨ 已拼入「${rig.level.title}」(${assembled.size}/4)"
        } else {
            hoveredPiece = null
            session.hoveredLabel = null
        }
    }

    fun handleTap(hitEntity: Entity?, session: ChronosSession) {
        val rig = hitEntity?.let { pieceByEntity[it] } ?: return
        if (rig.level in session.collectedRooms && rig.level !in session.assembledRooms) {
            session.snapRoomIntoJigsaw(rig.level)
        }
    }

    fun beginDrag(hitEntity: Entity?, collected: Set<RelayLevel>, assembled: Set<RelayLevel>) {
        draggingPiece = null
        totalDragDist = 0f
        val rig = hitEntity?.let { pieceByEntity[it] } ?: return
        if (rig.level !in collected || rig.level in assembled) return
        draggingPiece = rig
        dragPos = rig.curPos
        rig.slotTargetAura?.enabled = true
    }

    fun updateDrag(dxMeters: Float, dyMeters: Float, dzMeters: Float) {
        val rig = draggingPiece ?: return
        val s = stageScale.coerceAtLeast(0.30f)
        val gain = 1.40f / s
        val sx = dxMeters * gain
        val sy = dyMeters * gain
        val sz = dzMeters * gain
        totalDragDist += sqrt(sx * sx + sy * sy + sz * sz)
        dragPos = Vector3(
            (dragPos.x + sx).coerceIn(-0.55f, 0.55f),
            (dragPos.y + sy).coerceIn(-0.26f, 0.30f),
            (dragPos.z + sz).coerceIn(-0.30f, 0.34f),
        )
        rig.curPos = dragPos
        rig.entity.transform.setPosition(dragPos)
    }

    fun endDrag(session: ChronosSession) {
        val rig = draggingPiece ?: return
        rig.slotTargetAura?.enabled = false
        val isQuickTap = totalDragDist < 0.015f
        val dx = dragPos.x - rig.slotPos.x
        val dy = dragPos.y - rig.slotPos.y
        val dz = dragPos.z - rig.slotPos.z
        val distToSlot = sqrt(dx * dx + dy * dy + dz * dz)
        draggingPiece = null
        // A real drag must bring the room near its own quadrant; a light pinch is the accessibility shortcut
        if (isQuickTap || distToSlot < 0.24f) {
            session.snapRoomIntoJigsaw(rig.level)
        }
    }

    fun cancelDrag() {
        draggingPiece?.slotTargetAura?.enabled = false
        draggingPiece = null
    }

    fun render(collected: Set<RelayLevel>, assembled: Set<RelayLevel>, scale: Float) {
        val container = root ?: return
        stageScale = scale
        if (previousScale != scale) {
            previousScale = scale
            container.transform.setScaleVector(Vector3(scale, scale, scale))
        }
        val allAssembled = assembled.containsAll(RelayLevel.entries)
        finaleCoreCrystal?.enabled = allAssembled
        finaleGoldAura?.enabled = allAssembled
        finaleOrbitRunes.forEach { it.enabled = allAssembled }
        for ((level, rig) in pieces) {
            rig.entity.enabled = level in collected
        }
    }

    fun tick(dt: Float, collected: Set<RelayLevel>, assembled: Set<RelayLevel>) {
        pulsePhase = (pulsePhase + dt) % 100f
        val alpha = (dt * 8.5f).coerceIn(0f, 1f)

        for ((level, rig) in pieces) {
            if (level !in collected) {
                rig.hoverAura?.enabled = false
                continue
            }
            val isAssembled = level in assembled
            if (draggingPiece != rig) {
                val targetPos = if (isAssembled) rig.slotPos else Vector3(
                    rig.trayPos.x,
                    rig.trayPos.y + 0.005f * sin(pulsePhase * 2.4f + level.ordinal),
                    rig.trayPos.z,
                )
                val targetScale = if (isAssembled) 0.94f else 0.60f
                rig.curPos = Vector3(
                    rig.curPos.x + (targetPos.x - rig.curPos.x) * alpha,
                    rig.curPos.y + (targetPos.y - rig.curPos.y) * alpha,
                    rig.curPos.z + (targetPos.z - rig.curPos.z) * alpha,
                )
                rig.curScale += (targetScale - rig.curScale) * alpha
                rig.entity.transform.setPosition(rig.curPos)
                rig.entity.transform.setScaleVector(Vector3(rig.curScale, rig.curScale, rig.curScale))
            }

            val showHover = (hoveredPiece == rig && draggingPiece == null && !isAssembled)
            rig.hoverAura?.apply {
                enabled = showHover
                if (showHover) {
                    val p = 0.68f * (1f + 0.06f * sin(pulsePhase * 4.5f))
                    transform.setScaleVector(Vector3(p, 1f, p))
                }
            }
            if (rig.slotTargetAura?.enabled == true) {
                val gp = 0.28f * (1f + 0.12f * sin(pulsePhase * 5.0f))
                rig.slotTargetAura.transform.setScaleVector(Vector3(gp, 1f, gp))
            }
        }

        if (finaleCoreCrystal?.enabled == true) {
            unlockProgress = (unlockProgress + dt * 1.4f).coerceAtMost(1f)
            val riseY = 0.015f + 0.042f * unlockProgress + 0.010f * sin(pulsePhase * 2.8f)
            val cScale = 0.40f + 1.10f * unlockProgress
            finaleCoreCrystal?.transform?.setEulerAngles(EulerAngles(yaw = pulsePhase * 58f))
            finaleCoreCrystal?.transform?.setPosition(Vector3(0f, riseY, 0.095f))
            finaleCoreCrystal?.transform?.setScaleVector(Vector3(cScale, cScale, cScale))
            val auraPulse = 1.90f * (0.94f + 0.08f * sin(pulsePhase * 3.6f))
            finaleGoldAura?.transform?.setScaleVector(Vector3(auraPulse, 1f, auraPulse))
            finaleOrbitRunes.forEachIndexed { i, orb ->
                val ang = pulsePhase * 1.8f + i * (PI.toFloat() * 0.5f)
                val r = 0.072f * unlockProgress
                orb.transform.setPosition(
                    Vector3(r * cos(ang), riseY + 0.026f + 0.014f * sin(ang * 2f), 0.095f + r * sin(ang)),
                )
            }
        } else {
            unlockProgress = 0f
        }
    }

    fun destroy() {
        galleryRoot?.destroy()
        galleryRoot = null
        root?.destroy()
        root = null
        hitShapes.forEach { runCatching { it.close() } }
        hitShapes.clear()
        runCatching { finaleRuneMat?.close() }
        finaleRuneMat = null
        finaleOrbitRunes.clear()
        pieces.clear()
        pieceByEntity.clear()
    }

    private suspend fun Entity.placeGlb(
        fileName: String,
        x: Float,
        y: Float,
        z: Float,
        scale: Float = 1.0f,
    ): Entity? {
        val model = ModelLibrary.loadInstance(context, fileName, scale) ?: return null
        model.transform.setPosition(Vector3(x, y, z))
        addChild(model)
        return model
    }
}

private val Entity.transform: TransformComponent
    get() = checkNotNull(components[TransformComponent::class.java])
