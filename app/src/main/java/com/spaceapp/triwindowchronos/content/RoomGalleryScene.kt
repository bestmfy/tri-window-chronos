package com.spaceapp.triwindowchronos.content

import android.content.Context
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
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
import com.spaceapp.triwindowchronos.completesMansion
import com.spaceapp.triwindowchronos.Era
import com.spaceapp.triwindowchronos.RelayLevel
import com.spaceapp.triwindowchronos.StageMode
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * 3D Room Collection & 2x2 Jigsaw Assembly Gallery (时空藏馆 · 房间拼图):
 * Each cleared level (1..4) grants its completed miniature room tile.
 * In this spatial gallery, players physically pinch-grab each collected miniature room
 * from the front collection tray and snap it into its matching quadrant on the 2x2 Architect's
 * Jigsaw Pedestal. Assembling all 4 rooms fuses them into ONE complete panoramic mansion and
 * unlocks Hidden Finale Level 5 (《把冬天带回家》)!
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

    LaunchedEffect(gallery, session.inputPaused) {
        if (session.inputPaused) gallery.cancelDrag()
    }

    LaunchedEffect(gallery, session.sceneReady, session.inputPaused) {
        runStageClock(visible = { session.sceneReady && !session.inputPaused }) { elapsed ->
            gallery.tick(elapsed / 1000f, session.collectedRooms, session.assembledRooms)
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
            (halfH * .645f) / 0.383f,
            (halfD * 0.88f) / 0.36f,
            1.12f,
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
    var curScale: Float = 0.54f

    fun positionFromBase() {
        entity.transform.setPosition(Vector3(curPos.x, curPos.y + 0.106f * curScale, curPos.z))
    }
}

private class RoomGalleryScene(
    context: Context,
    private val session: ChronosSession,
) : CabinScene(context) {
    private val buildMutex = Mutex()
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
    private var touchingCore = false
    private val shadowSlots = mutableMapOf<RelayLevel, Entity>()
    private val litTracks = mutableMapOf<RelayLevel, Entity>()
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
            session.preparedParts = 0
            fun current() = root === container && session.stageMode == StageMode.ROOM_GALLERY
            prepareStage(container,null,CabinModels.gallery, session, ::current)
            if (!current()) return
            val g = Entity().apply { enabled = false }
            galleryRoot = g
            container.addChild(g)

            // The clock and the two open shelves stay behind the draggable miniatures.
            val frameBaseY = StageGeometry.GALLERY_BASE
            val frameZ = StageGeometry.GALLERY_Z
            buildClockStand(g, frameBaseY, frameZ)
            if (!current()) return

            // Central Finale Showcase Pedestal: rises with orbiting golden rune gems when all 4 rooms snap in!
            finaleCoreCrystal = g.group(0f, StageGeometry.GALLERY_CENTER, 0.128f).apply {
                placeGlb("chronos_crystal.glb", 0f, -0.025f, 0f)
                attachGrip(StageGeometry.CORE_HIT_SIZE)
                enabled = false
            }
            finaleGoldAura = g.placeGlb("stage_aura_gold.glb", 0f, frameBaseY + 0.002f, frameZ)
                ?.apply { enabled = false }
            val runeMat = UnlitMaterial.create().apply {
                toGlobal()
                setBaseColor(Color4(1.0f, 0.86f, 0.36f, 1.0f))
            }
            finaleRuneMat = runeMat
            val sphereMesh = checkNotNull(primitives).sphere
            repeat(4) {
                val orb = ModelEntity(sphereMesh, runeMat).apply {
                    transform.setScaleVector(Vector3(0.006f))
                    enabled = false
                }
                g.addChild(orb)
                finaleOrbitRunes += orb
            }

            for (level in RelayLevel.mainRooms) {
                val slotPos = StageGeometry.gallerySlot(level)
                val trayPos = StageGeometry.galleryTray(level)
                buildSocket(g, level, slotPos)
                if (!current()) return
                val slotAura = g.placeGlb("target_aura_green.glb", slotPos.x, slotPos.y + 0.105f, slotPos.z + 0.030f)
                    ?.apply {
                        transform.setEulerAngles(EulerAngles(pitch = 78f))
                        enabled = false
                    }
                val hoverAura = g.placeGlb("stage_aura_cyan.glb", trayPos.x, trayPos.y - 0.004f, trayPos.z)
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
                if (!current()) return
                pieces[level] = rig
                pieceByEntity[pieceEntity] = rig
                if (level.number < RelayLevel.mainRooms.size) session.preparedParts = level.number
            }

            if (container !== root) return
            built = true
            render(session.collectedRooms, session.assembledRooms, stageScale)
            g.enabled = true
            session.preparedParts = RelayLevel.mainRooms.size
        }
    }

    private suspend fun buildClockStand(g: Entity, base: Float, z: Float) {
        val centre = StageGeometry.GALLERY_CENTER
        // A narrow brass spine and a turned foot leave the four gables open to the room.
        g.box(0f,base+.222f,z-.078f,.040f,.454f,.032f,timber)
        g.box(0f,base+.221f,z-.060f,.008f,.447f,.004f,brassConduit)
        g.box(0f,base-.002f,z,.638f,.017f,.152f,timber)
        g.box(0f,base+.006f,z,.650f,.004f,.158f,brassConduit)
        for (side in listOf(-1f,1f)) {
            g.box(.242f*side,base-.018f,z,.074f,.016f,.110f,holly)
            g.box(.242f*side,base-.026f,z,.079f,.004f,.114f,brassConduit)
            for (height in listOf(base+.011f,centre-.005f)) {
                g.box(side*.162f,height,z,.282f,.007f,.149f,timber)
                g.box(side*.162f,height+.001f,z+.075f,.281f,.003f,.003f,honey)
            }
            // Struts sit behind the clock and outside the drag plane.
            g.box(side*.083f,centre-.040f,z-.064f,.177f,.012f,.017f,holly).turn(roll=side*20f)
            g.box(side*.079f,centre+.157f,z-.064f,.173f,.012f,.017f,holly).turn(roll=-side*25f)
        }
        val crown = centre + .201f
        disc(g,0f,crown,z-.041f,.049f,timber)
        disc(g,0f,crown,z-.031f,.045f,brassConduit)
        g.placeGlb("wall_clock.glb",0f,crown-.041f,z-.015f,1.71f)
        g.box(-.009f,crown+.006f,z+.001f,.023f,.0032f,.002f,midnight).turn(roll=-34f)
        g.box(.008f,crown+.012f,z+.002f,.030f,.0025f,.002f,midnight).turn(roll=56f)
        g.sphere(0f,crown,z+.004f,.0034f,honey)
        star(g,0f,crown+.055f,z-.038f,.012f,candle)
        disc(g,0f,centre,.046f,.037f,brassConduit)
        disc(g,0f,centre,.054f,.031f,holly)
        star(g,0f,centre,.064f,.021f,honey)
    }

    /** Matching landscape, brass dots and gable mark each missing keepsake.
     * Once seated, the actual model takes its place and lights a spoke of the clock. */
    private suspend fun buildSocket(g: Entity, level: RelayLevel, p: Vector3) {
        val trim = when (level) {
            RelayLevel.ORCHARD -> cranberry
            RelayLevel.SNOW -> holly
            RelayLevel.GEAR -> midnight
            else -> iris
        }
        val holder = g.group(p.x,p.y,p.z-.061f)
        shadowSlots[level] = holder
        with(holder) {
            box(0f,-.001f,.018f,.216f,.016f,.045f,timber)
            box(0f,.005f,.041f,.218f,.003f,.004f,brassConduit)
            box(0f,.080f,0f,.222f,.147f,.023f,timber)
            box(0f,.081f,.012f,.212f,.134f,.010f,holly)
            val frame = group(0f,-.035f,.099f).apply { size(1.34f) }
            portrait(frame,level)
            for (s in listOf(-1f,1f)) {
                box(s*.107f,.079f,.022f,.013f,.147f,.027f,brassConduit)
                box(s*.107f,.079f,.025f,.009f,.126f,.029f,timber)
                val eave = group(s*.063f,.173f,.015f).apply { turn(roll=-s*21f) }
                eave.box(0f,0f,0f,.143f,.018f,.082f,trim)
                eave.box(0f,.009f,0f,.143f,.006f,.085f,snow)
                eave.box(0f,-.006f,.042f,.144f,.003f,.004f,brassConduit)
                eave.sphere(s*.054f,-.014f,.040f,.0045f,candle)
            }
            disc(this,0f,.156f,.030f,.022f,brassConduit)
            disc(this,0f,.156f,.035f,.018f,trim)
            star(this,0f,.156f,.041f,.011f,honey)
            box(0f,.020f,.025f,.213f,.029f,.030f,trim)
            repeat(level.number) { i ->
                val x = (i-(level.number-1)*.5f)*.024f
                box(x,.020f,.042f,.011f,.011f,.004f,honey).turn(roll=45f)
            }
        }
        val side = if (p.x < 0f) -1f else 1f
        val row = if (p.y < 0f) -1f else 1f
        litTracks[level] = g.group(0f,StageGeometry.GALLERY_CENTER,.035f).apply {
            box(side*.099f,row*.009f,0f,.137f,.004f,.004f,brassConduit)
            repeat(4) { i -> sphere(side*(.049f+.035f*i),row*.009f,.004f,.004f,candle) }
            enabled = false
        }
    }

    private suspend fun buildCompletedRoomMiniature(parent: Entity, level: RelayLevel, pos: Vector3): Entity {
        val piece = Entity().apply {
            transform.setPosition(pos)
            transform.setScaleVector(Vector3(0.54f, 0.54f, 0.54f))
        }
        parent.addChild(piece)
        val room = Entity().apply { transform.setPosition(Vector3(0f, -0.106f, 0f)) }
        piece.addChild(room)

        RoomDetails(this).souvenir(room,level)
        piece.attachGrip(Vector3(0.32f, 0.22f, 0.22f))
        piece.enabled = false
        return piece
    }

    private fun Entity.attachGrip(size: Vector3) {
        val shape = ShapeResource.createBox(size).apply { toGlobal() }.also { hitShapes += it }
        components.set(InteractableComponent())
        components.set(HoverEffectComponent())
        components.set(CollisionComponent(collisionShape = listOf(shape), physicsMaterial = checkNotNull(primitives).physics))
    }

    private fun isCore(hit: Entity?) = hit != null && hit == finaleCoreCrystal && session.finaleShowcaseUnlocked

    fun updateHover(hitEntity: Entity?, collected: Set<RelayLevel>, assembled: Set<RelayLevel>) {
        if (session.inputPaused || draggingPiece != null) return
        if (isCore(hitEntity)) {
            hoveredPiece = null
            session.hoveredLabel = "轻捏晶核，展开终极试炼。"
            return
        }
        val rig = hitEntity?.let { pieceByEntity[it] }
        if (rig != null && rig.level in collected && rig.level !in assembled) {
            hoveredPiece = rig
            session.hoveredLabel = "「${rig.level.title}」拖到绿圈，或轻捏归位。"
        } else if (rig != null && rig.level in assembled) {
            hoveredPiece = null
            session.hoveredLabel = "已拼入「${rig.level.title}」(${assembled.size}/4)"
        } else {
            hoveredPiece = null
            session.hoveredLabel = null
        }
    }

    fun handleTap(hitEntity: Entity?, session: ChronosSession) {
        if (session.inputPaused || session.stageMode != StageMode.ROOM_GALLERY) return
        if (isCore(hitEntity)) {
            session.startFinale()
            return
        }
        val rig = hitEntity?.let { pieceByEntity[it] } ?: return
        if (rig.level in session.collectedRooms && rig.level !in session.assembledRooms) {
            session.snapRoomIntoJigsaw(rig.level)
        }
    }

    fun beginDrag(hitEntity: Entity?, collected: Set<RelayLevel>, assembled: Set<RelayLevel>) {
        if (session.inputPaused) return
        draggingPiece = null
        touchingCore = isCore(hitEntity)
        totalDragDist = 0f
        val rig = hitEntity?.let { pieceByEntity[it] } ?: return
        if (rig.level !in collected || rig.level in assembled) return
        draggingPiece = rig
        dragPos = rig.curPos
        rig.slotTargetAura?.enabled = true
    }

    fun updateDrag(dxMeters: Float, dyMeters: Float, dzMeters: Float) {
        val rig = draggingPiece ?: return
        val next = StageGeometry.dragMiniature(dragPos, Vector3(dxMeters, dyMeters, dzMeters), stageScale)
        totalDragDist += StageGeometry.dist(next, dragPos)
        dragPos = next
        rig.curPos = dragPos
        rig.positionFromBase()
    }

    fun endDrag(session: ChronosSession) {
        if (session.inputPaused) return cancelDrag()
        if (touchingCore) {
            touchingCore = false
            if (session.stageMode == StageMode.ROOM_GALLERY) session.startFinale()
            return
        }
        val rig = draggingPiece ?: return
        rig.slotTargetAura?.enabled = false
        val isQuickTap = totalDragDist < 0.015f
        draggingPiece = null
        // A real drag must bring the room near its own quadrant; a light pinch is the accessibility shortcut
        if (isQuickTap || StageGeometry.fitsGallerySlot(dragPos, rig.slotPos)) {
            session.snapRoomIntoJigsaw(rig.level)
        }
    }

    fun cancelDrag() {
        touchingCore = false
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
        val allAssembled = assembled.completesMansion()
        finaleCoreCrystal?.enabled = allAssembled
        finaleGoldAura?.enabled = allAssembled
        finaleOrbitRunes.forEach { it.enabled = allAssembled }
        for ((level, rig) in pieces) {
            rig.entity.enabled = level in collected
            shadowSlots[level]?.enabled = level !in assembled
            litTracks[level]?.enabled = level in assembled
        }
    }

    fun tick(dt: Float, collected: Set<RelayLevel>, assembled: Set<RelayLevel>) {
        if (!built) return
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
                val targetScale = if (isAssembled) 0.94f else 0.54f
                rig.curPos = Vector3(
                    rig.curPos.x + (targetPos.x - rig.curPos.x) * alpha,
                    rig.curPos.y + (targetPos.y - rig.curPos.y) * alpha,
                    rig.curPos.z + (targetPos.z - rig.curPos.z) * alpha,
                )
                rig.curScale += (targetScale - rig.curScale) * alpha
                rig.positionFromBase()
                rig.entity.transform.setScaleVector(Vector3(rig.curScale, rig.curScale, rig.curScale))
            }

            val showHover = (hoveredPiece == rig && draggingPiece == null && !isAssembled)
            rig.hoverAura?.apply {
                enabled = !isAssembled && draggingPiece != rig
                if (enabled) {
                    val p = (if (showHover) 0.69f else 0.55f) * (1f + 0.06f * sin(pulsePhase * 4.5f))
                    transform.setScaleVector(Vector3(p, 1f, p))
                }
            }
            rig.slotTargetAura?.enabled = !isAssembled && (draggingPiece == rig || showHover)
            if (rig.slotTargetAura?.enabled == true) {
                val gp = 0.177f * (1f + 0.12f * sin(pulsePhase * 5.0f))
                rig.slotTargetAura.transform.setScaleVector(Vector3(gp, 1f, gp))
            }
        }

        if (finaleCoreCrystal?.enabled == true) {
            unlockProgress = (unlockProgress + dt * 1.4f).coerceAtMost(1f)
            val riseY = StageGeometry.GALLERY_CENTER - 0.068f * (1f - unlockProgress) + 0.005f * sin(pulsePhase * 2.8f)
            val cScale = 0.40f + 1.10f * unlockProgress
            finaleCoreCrystal?.transform?.setEulerAngles(EulerAngles(yaw = pulsePhase * 58f))
            finaleCoreCrystal?.transform?.setPosition(Vector3(0f, riseY, 0.128f))
            finaleCoreCrystal?.transform?.setScaleVector(Vector3(cScale, cScale, cScale))
            val auraPulse = 1.90f * (0.94f + 0.08f * sin(pulsePhase * 3.6f))
            finaleGoldAura?.transform?.setScaleVector(Vector3(auraPulse, 1f, auraPulse))
            finaleOrbitRunes.forEachIndexed { i, orb ->
                val ang = pulsePhase * 1.8f + i * (PI.toFloat() * 0.5f)
                val r = 0.054f * unlockProgress
                orb.transform.setPosition(
                    Vector3(r * cos(ang), riseY + 0.046f * sin(ang), 0.127f + 0.022f * sin(ang * 2f)),
                )
            }
        } else {
            unlockProgress = 0f
        }
    }

    fun destroy() {
        built = false
        shadowSlots.clear()
        litTracks.clear()
        galleryRoot?.releaseBranch()
        galleryRoot = null
        root?.destroy()
        root = null
        hitShapes.forEach { runCatching { it.close() } }
        hitShapes.clear()
        runCatching { finaleRuneMat?.close() }
        finaleRuneMat = null
        releaseCabinArt()
        finaleOrbitRunes.clear()
        pieces.clear()
        pieceByEntity.clear()
    }
}
