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
import com.pico.spatial.core.ecs.PointLightComponent
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.gesture.TargetEntity
import com.pico.spatial.ui.foundation.gesture.detectSpatialDragGesture
import com.pico.spatial.ui.foundation.gesture.detectSpatialPointerEvent
import com.pico.spatial.ui.foundation.gesture.detectSpatialTapGesture
import com.pico.spatial.ui.foundation.layout.depth
import com.pico.spatial.ui.platform.LengthUnit
import com.pico.spatial.ui.platform.LocalPhysicalLengthConverter
import com.spaceapp.triwindowchronos.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.*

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

@Composable
internal fun UnifiedChronosViewport(
    modifier: Modifier,
    session: ChronosSession,
) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val world = session.world
    val scaleMult = session.stageScaleMultiplier
    val focusZoom = if (session.opening!=null && session.opening!=Opening.READY) 1f else session.focusZoomMultiplier
    val scene = remember { UnifiedStageScene(context, session) }

    DisposableEffect(scene) {
        onDispose { scene.destroy() }
    }

    LaunchedEffect(scene, world.level, session.galleryShow) {
        scene.ensureLevelLoaded(world.level)
    }

    LaunchedEffect(scene, session.inputPaused) {
        if (session.inputPaused) scene.cancelInteraction()
    }

    LaunchedEffect(scene, session.help) {
        if (session.help != Help.OFF) scene.cancelInteraction()
    }

    LaunchedEffect(scene, session.runId) {
        scene.refreshRun()
    }

    LaunchedEffect(scene, session.runId, session.stageReady, session.inputPaused) {
        runStageClock(visible = { session.stageReady && !session.inputPaused }) { elapsed ->
            session.tick(elapsed)
            scene.tick(elapsed / 1000f, session.world, session.activeEra, session.focusZoomMultiplier)
        }
    }

    BoxWithConstraints(modifier) {
        val converter = LocalPhysicalLengthConverter.current
        val volume = if (world.finale) StageGeometry.towerVolume else StageGeometry.rowVolume
        val depth = volume.viewportDepth.dp
        val effectiveStageScale = StageGeometry.stageScale(
            world.level,focusZoom,scaleMult,maxWidth.value,maxHeight.value,
            converter.dpToLength(1.dp,LengthUnit.Meters),
        )

        SpatialView(
            modifier = Modifier
                .fillMaxSize()
                .depth(depth)
                .pointerInput(context, scene) {
                    detectSpatialPointerEvent(context, TargetEntity.any()) { pointers ->
                        scene.updateGazeHover(pointers.firstOrNull()?.targetedEntity, session.world)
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
                scene.render(session.world,session.activeEra,effectiveStageScale,focusZoom)
                scene.ensureLevelLoaded(session.world.level)
            },
            update = { _, _ ->
                scene.render(session.world, session.activeEra, effectiveStageScale, focusZoom)
            },
        )
    }
}

private class UnifiedStageScene(
    context: Context,
    private val session: ChronosSession,
) : CabinScene(context) {
    private val buildMutex = Mutex()

    private val g = StageGeometry
    private var root: Entity? = null
    private var content: Entity? = null
    private var mounted: RelayLevel? = null
    private var workshop: WorkshopScene? = null
    private var tower: ClockhouseScene? = null
    private var prologue: OrchardOpening? = null
    private var toys: ToyPlayground? = null
    private var cast: CabinCast? = null
    private val bench = Workbench()
    private val traySeats = mutableMapOf<Entity,Int>()
    private var trayPreview: TrayMove? = null
    private var gaze: Entity? = null
    private var chosen: Entity? = null
    private var regrip = false
    private var target: Entity? = null
    private var hintSource: Entity? = null
    private val hitShapes = mutableListOf<ShapeResource>()
    private val grips = mutableMapOf<Entity,Pick>()
    private val seats = mutableMapOf<Entity,Seat>()
    private val rooms = mutableMapOf<Era,EraAnimState>()
    private val cabins = mutableMapOf<Era,Entity>()
    private var scale = 1f
    private var requested = 1f
    private var awaitingBounds = false
    private var clock = 0f
    private val activeRings = mutableMapOf<Era,Entity>()
    private var underPointer: Entity? = null
    private var loss: Pick? = null
    private var hovered: Pick? = null
    private var selected: Pick? = null
    private var pinched: Entity? = null
    private var held: Pick? = null
    private var pressed = 0L
    private var released = -500L
    private var previousGrip: Entity? = null
    private var distance = 0f
    private var hand: Vector3? = null
    private var preview: Landing? = null
    private var lastRooms: List<Room>? = null
    private var lastFocus: Era? = null
    private var lastZoom = 0f
    private var changing = true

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

    private fun Entity.attachHitbox(size: Vector3, withHoverEffect: Boolean) {
        val prims = checkNotNull(primitives)
        val shape = ShapeResource.createBox(size).apply { toGlobal() }.also { hitShapes += it }
        components.set(InteractableComponent())
        if (withHoverEffect) components.set(HoverEffectComponent())
        components.set(CollisionComponent(collisionShape = listOf(shape), physicsMaterial = prims.physics))
    }

    private fun bind(pick: Pick, entity: Entity) {
        entity.attachHitbox(g.hitSize(pick.id), true)
        grips[entity] = pick
    }

    suspend fun ensureLevelLoaded(level: RelayLevel) {
        buildMutex.withLock {
            val container = root ?: return
            fun current() = root === container && session.stageMode == StageMode.LEVEL_PLAY && session.world.level == level
            if (!current()) return
            if (mounted == level) {
                session.loadedLevel = level
                return
            }
            session.loadedLevel = null
            session.preparedParts = 0
            clearStageContent()
            val world = session.world
            Log.i("ChronosStage", "Loading ${level.name}")
            prepareStage(container,level,CabinModels.stage(world),session,::current)
            if (!current()) return
            val stage = container.group(0f,0f,0f).apply { enabled = false }
            content = stage
            stage.size(scale)
            val mechanical = WorkshopScene(this,::bind)
            workshop = mechanical
            val intro = if (level==RelayLevel.ORCHARD) OrchardOpening(this) else null
            prologue = intro
            for (d in Era.entries) {
                val room = stage.group(0f,0f,0f)
                cabins[d] = room
                rooms[d] = g.computeTargetAnim(d,session.activeEra,session.focusZoomMultiplier,level)
                val house = RoomDetails(this).shell(room,d,level)
                if (!current()) return
                intro?.bind(d,house)
                mechanical.build(room,d,world,house)
                if (!current()) return
                if (!world.finale) {
                    room.placeGlb("stage_aura_gold.glb",0f,-.002f,g.TRAY_Z*.24f,.96f)?.let {
                        it.transform.setScaleVector(Vector3(1f,1f,.73f))
                        activeRings[d]=it
                    }
                }
                session.preparedParts = d.ordinal+1
            }
            if (world.finale) {
                val house = ClockhouseScene(this)
                tower = house
                house.build(stage,cabins)
                if (!current()) return
                house.core.attachHitbox(g.CLOCK_GRIP,true)
            }
            val live = intro?.build(stage) ?: stage
            if (!current()) return
            val play = ToyPlayground(this,session,rooms,bench,mechanical::bounce)
            toys = play
            play.build(live,level) { e,s -> e.attachHitbox(s,true) }
            for (i in 0..1) {
                val e = stage.group(0f,0f,0f)
                e.at(g.trayCentre(i,level))
                e.attachHitbox(g.trayHitSize(level),false)
                e.enabled = false
                traySeats[e] = i
            }
            if (!current()) return
            val actors = CabinCast(this,rooms,bench)
            cast = actors
            actors.build(live,world,::bind)
            if (!current()) return
            // Optional two-tap placement. Invisible landing boxes are disabled throughout normal play.
            fun accept(seat: Seat, size: Vector3) {
                val e = stage.group(0f,0f,0f)
                e.attachHitbox(size,false)
                e.enabled = false
                seats[e] = seat
            }
            accept(Seat(Era.PAST,Site.VAULT),g.seatSize(Site.VAULT))
            for (d in Era.entries) {
                val sites = SeasonMechanisms.controls(level,d).flatMap { SeasonMechanisms.sites(level,d,it) }.distinct()
                for (site in sites) accept(Seat(d,site),g.seatSize(site))
            }
            suspend fun ring(asset: String) = stage.placeGlb(asset,0f,0f,0f)?.apply {
                enabled = false
                turn(pitch=78f)
            }
            gaze = ring("gaze_aura_cyan.glb")
            chosen = ring("stage_aura_gold.glb")
            target = ring("target_aura_green.glb")
            hintSource = ring("gaze_aura_cyan.glb")
            if (!current()) return
            mounted = level
            changing = true
            stage.enabled = true
            tick(0f,session.world,session.activeEra,session.focusZoomMultiplier)
            fitContent(level,session.focusZoomMultiplier)
            session.preparedParts = 4
            session.loadedLevel = level
            Log.i("ChronosStage", "Ready ${level.name}  grips=${grips.size}  targets=${seats.size}")
        }
    }

    fun refreshRun() {
        cancelInteraction()
        // Undo restores a neutral rest, never a second physical copy.
        bench.clear()
        workshop?.reset()
        tower?.reset()
        cast?.reset()
        changing = true
        tick(0f,session.world,session.activeEra,session.focusZoomMultiplier)
    }

    private fun clearStageContent() {
        cancelInteraction()
        mounted = null
        content?.releaseBranch()
        joinery.release()
        content = null
        workshop = null
        tower = null
        prologue = null
        toys = null
        cast = null
        gaze = null
        chosen = null
        target = null
        hintSource = null
        previousGrip = null
        lastRooms = null
        lastFocus = null
        cabins.clear()
        rooms.clear()
        grips.clear()
        seats.clear()
        bench.clear()
        traySeats.clear()
        activeRings.clear()
        hitShapes.forEach { runCatching { it.close() } }
        hitShapes.clear()
    }

    fun destroy() {
        clearStageContent()
        releaseCabinArt()
        root?.destroy()
        root = null
    }

    private fun fitContent(level:RelayLevel,zoom:Float) {
        val owner = root ?: return
        val scene = content ?: return
        if (!scene.enabled) return
        val bounds = scene.getVisualBounds(relativeTo=owner,recursive=true,enabledOnly=true)
        awaitingBounds=bounds.isEmpty()
        if (awaitingBounds) return
        val next = g.fitScale(requested,scale,g.displayEnvelope(zoom,level),bounds.min,bounds.max)
        if (kotlin.math.abs(scale-next)>.0001f) {
            scale=next
            scene.size(scale)
            // Re-read the applied transform on the next frame, after ECS sync.
            awaitingBounds=true
        }
        Log.d("ChronosStage","Fit $level $scale / $requested, bounds ${bounds.min} to ${bounds.max}")
    }

    fun render(world: RelayWorld, active: Era, effective: Float, zoom: Float) {
        if (requested!=effective) {
            requested=effective
            if (world.level==mounted) fitContent(world.level,zoom)
        }
        if (world.level == mounted && (active != lastFocus || zoom != lastZoom)) changing = true
    }

    private fun position(w: RelayWorld, active: Era, zoom: Float, dt: Float) {
        if (dt > 0 && (pinched != null || !changing && active == lastFocus && zoom == lastZoom)) return
        lastFocus = active
        lastZoom = zoom
        changing = false
        val rate = if (dt <= 0) 1f else (dt*12f).coerceAtMost(1f)
        fun ease(a: Float,b: Float): Float {
            if (abs(a-b)<.00008f || rate == 1f) return b
            changing = true
            return g.mix(a,b,rate)
        }
        for ((d,r) in rooms) {
            val next = g.computeTargetAnim(d,active,zoom,w.level)
            r.scale = ease(r.scale,next.scale)
            r.x = ease(r.x,next.x)
            r.y = ease(r.y,next.y)
            r.z = ease(r.z,next.z)
            val cabin = cabins.getValue(d)
            cabin.move(r.x,r.y,r.z)
            cabin.size(r.scale)
            cabin.turn(pitch=g.TABLE_PITCH,yaw=r.yaw)
        }
        cast?.layTracks(w.level)
        if (dt>0f && !changing) fitContent(w.level,zoom)
        if (selected != null) showSeats(w)
    }

    private fun Entity?.light(at: Vector3?, radius: Float) {
        this ?: return
        if (enabled != (at != null)) enabled = at != null
        if (at != null) {
            move(at.x,at.y,at.z+.018f)
            size(radius)
        }
    }

    fun tick(dt: Float, w: RelayWorld, active: Era, zoom: Float) {
        if (w.level != mounted) return
        val intro = prologue
        val beat = session.opening
        if (intro!=null && beat!=null && beat!=Opening.READY) {
            val ms = session.openingMs
            if (lastZoom!=1f || lastFocus!=Era.PAST || changing) {
                position(OpeningMotion.orchard,Era.PAST,1f,0f)
                workshop?.tick(OpeningMotion.orchard,0f,clock)
            }
            intro.show(ms)
            for ((d,ring) in activeRings) ring.enabled = d==beat.day
            val pulse = .10f+.009f*sin(ms*.005f)
            hintSource.light(OpeningMotion.focus(ms),if (beat==Opening.TREE) .148f else pulse)
            val dest = OpeningMotion.destination(ms)
            target.light(dest,if (beat==Opening.STORE) .15f else pulse)
            gaze?.enabled = false
            chosen?.enabled = false
            return
        }
        if (intro?.hide()==true) {
            position(w,active,zoom,0f)
            workshop?.reset()
            workshop?.tick(w,0f,clock)
            fitContent(w.level,zoom)
        }
        clock += dt
        if (awaitingBounds && dt>0f) fitContent(w.level,zoom)
        position(w,active,zoom,dt)
        if (w.rooms !== lastRooms || w.won) {
            if (lastRooms != null && (selected != null || held != null)) cancelInteraction()
            hovered = null
            underPointer = null
            session.hoveredLabel = null
            lastRooms = w.rooms
        }
        bench.reconcile(w)
        workshop?.tick(w,dt,clock)
        tower?.tick(w,dt,clock,session.homecomingMs)
        toys?.tick(dt,clock)
        cast?.tick(w,dt,clock,session.homecomingMs,held,hand)
        for ((d,ring) in activeRings) ring.enabled = !w.won && d == active
        val picked = held ?: selected
        val focus = loss ?: hovered?.takeIf { it!=picked && held==null && preview==null }
        val step = if (session.hintVisible && toys?.dragging!=true && held == null && selected == null) session.hint?.command else null
        val pulse = .090f+sin(clock*5f)*.009f
        fun centre(pick: Pick) = cast?.rendered(pick) ?: PropDrop.source(w,pick,rooms)
        fun sizeOf(pick: Pick?) = pulse * (pick?.day?.let { rooms[it]?.scale } ?: 1.21f) *
            if (pick?.id?.mirror == true) .65f else 1f
        val toy = if (pinched==null && focus==null && !w.won) toys?.centre(underPointer) else null
        gaze.light(focus?.let(::centre) ?: toy, sizeOf(focus) *
            if (loss==null) 1f else 1.17f+.19f*sin(9f*clock))
        // Looking remains cyan. A selected piece keeps a gold halo when the eyes
        // move to the next socket. The destination alone turns green.
        val marked = toys?.heldPose?.centre ?: picked?.takeUnless { held!=null && preview!=null }?.let(::centre)
        chosen?.apply {
            enabled = marked!=null
            if (marked!=null) {
                val p = marked
                val r = toys?.heldDiameter ?: sizeOf(picked)
                move(p.x,p.y,p.z+.014f)
                transform.setScaleVector(Vector3(r/.39f,1f,r/.29f))
            }
        }
        val start = step?.let { Pick(it.source,it.id) }
        hintSource.light(start?.let(::centre),sizeOf(start))
        val aim = toys?.preview ?: trayPreview?.let { g.trayPoint(it.slot,it.local.id,w.level) }
            ?: preview?.point ?: step?.takeUnless { it.id.switch || it.target == Site.SPIN }
            ?.let { PropDrop.aim(w,it,rooms) }
        val to = preview?.command ?: step
        target.light(aim,if (to?.stores == true) .144f else if (to?.id?.mirror == true) pulse*.63f else pulse)
    }

    private fun choose(w: RelayWorld, pick: Pick?) {
        selected = pick
        preview = null
        trayPreview = null
        loss = null
        showSeats(w)
        session.dragInstruction = if (pick == null) null else
            "已拿起${label(w,pick)} · 轻捏落点，再捏原物放回"
    }

    private fun showSeats(w: RelayWorld) {
        val pick = selected
        for ((entity,i) in traySeats) {
            entity.enabled = pick != null && bench.slot(pick)!=i && !(w.finale && pick.id.mirror)
        }
        for ((entity,seat) in seats) {
            val command = pick?.let { PropDrop.command(it,seat) }
            val active = command != null && when {
                command.stores -> command.id.portable && !(w.finale && command.id.mirror)
                command.target !in SeasonMechanisms.sites(w.level,command.era,command.id) -> false
                else -> command.unbox || bench.isReturn(command) || w.item(command.id,command.era).site != command.target
            }
            entity.enabled = active
            if (active) {
                entity.at(PropDrop.aim(w,checkNotNull(command),rooms))
                entity.size(if (command.stores) 1f else rooms.getValue(command.era).scale)
            }
        }
    }

    private fun label(w: RelayWorld, pick: Pick): String =
        (pick.day?.let { w.item(pick.id,it) } ?: w.vault?.item)?.label(pick.id) ?: pick.id.title

    private fun available() = session.stageReady && session.opening==null &&
        mounted == session.world.level && !session.inputPaused

    fun updateGazeHover(hit: Entity?, w: RelayWorld) {
        if (!available() || pinched != null || w.won) return
        val pick = grips[hit]
        val seat = seats[hit] ?: toys?.bowl(hit)
        underPointer = hit
        hovered = pick
        val carrying = selected
        if (carrying!=null) {
            val socket = seat ?: pick?.day?.takeIf { carrying.id.mirror && pick.id.mirror && carrying!=pick }
                ?.let { Seat(it,w.item(pick.id,it).site) }
            val cmd = socket?.let { PropDrop.command(carrying,it) }
            val landing = cmd?.let { Landing(it,PropDrop.aim(w,it,rooms),0f) }
            val peg = traySeats[hit] ?: toys?.peg(hit)
            if (peg!=null) indicateTray(w,carrying,peg,false)
            else indicate(w,carrying,landing,holding=false)
        }
        session.hoveredLabel = when {
            pick?.day != null && bench.slot(pick)!=null -> if (pick.id==Piece.SEED) "${w.location(pick.day)} · 树苗　轻捏种回花盆"
                else "右架 · ${w.location(pick.day)}的${label(w,pick)}　拖回原屋或紫箱"
            pick?.day != null -> w.describe(pick.id,pick.day)
            pick != null -> "保管箱 · ${label(w,pick)}　捏住拖到另一间屋"
            seat != null && selected != null -> seat.site.title
            hit != null && hit == tower?.core -> "钟摆 · 捏住左右摇动"
            else -> toys?.hover(hit)
        }
    }

    private fun startGesture():Boolean {
        // The final invitation already shows the real board. A first pinch can go straight to play.
        if (session.opening==Opening.READY && session.stageReady && !session.inputPaused)
            session.finishOpening()
        return available()
    }

    fun beginInteraction(hit: Entity?, session: ChronosSession) {
        if (hit == null || !startGesture()) return
        if (pinched != null) cancelInteraction()
        session.hoveredLabel = null
        regrip = false
        pressed = SystemClock.uptimeMillis()
        pinched = hit
        distance = 0f
        if (tower?.core == hit) {
            tower?.grip()
            return
        }
        if (selected!=null && (toys?.bowl(hit)!=null || toys?.peg(hit)!=null)) return
        if (toys?.start(hit) == true) {
            if (selected != null) choose(session.world,null)
            return
        }
        if (session.world.won) return
        val pick = grips[hit] ?: return
        if (selected!=null) {
            if (selected!=pick) return
            // A player who picked by tapping can still drag the same physical piece.
            regrip = true
            choose(session.world,null)
        }
        if (pick.id.switch || frozen(session.world,pick)) return
        held = pick
        hand = cast?.rendered(pick) ?: PropDrop.source(session.world,pick,rooms)
        session.dragInstruction = label(session.world,pick)
    }

    private fun frozen(w: RelayWorld, pick: Pick) = w.finale && pick.id == Piece.COG &&
        pick.day != null && w.item(pick.id,pick.day).frozen

    fun updateDrag(dx: Float, dy: Float, dz: Float, w: RelayWorld) {
        if (pinched == null || !available()) return
        val change = Vector3(dx/scale,dy/scale,dz/scale)
        distance += sqrt(change.x*change.x+change.y*change.y+change.z*change.z)
        if (tower?.holding == true) {
            tower?.swingBy(change.x)
            return
        }
        if (toys?.dragging == true) {
            toys?.drag(change)
            return
        }
        val pick = held ?: return
        val p = g.dragProp(hand ?: return,change,w.level,session.focusZoomMultiplier)
        hand = p
        val peg = trayTarget(w,pick,p)
        if (peg!=null) indicateTray(w,pick,peg,true)
        else indicate(w,pick,PropDrop.find(w,pick,rooms,p,bench.slot(pick)),holding=true)
    }

    private fun trayTarget(w: RelayWorld, pick: Pick, p: Vector3): Int? {
        if (w.finale && pick.id.mirror) return null
        val current = bench.slot(pick)
        val from = current?.let { g.trayPoint(it,pick.id,w.level) } ?: PropDrop.source(w,pick,rooms)
        return g.trayTarget(p,from,current,w.level)
    }

    private fun trayPlan(w: RelayWorld, pick: Pick, i: Int) =
        bench.plan(w,pick,i) { toys?.hasToy(it)==true }

    private fun trayBlocked(w: RelayWorld) = if (w.onMove) "小人停稳后才能整理右架。" else "右架已满，先拿走一件。"

    private fun indicateTray(w: RelayWorld, pick: Pick, i: Int, holding: Boolean) {
        val move = trayPlan(w,pick,i)
        val result = move?.command?.let(session::preview)
        trayPreview = move?.takeIf { result?.accepted != false }
        preview = null
        loss = null
        val action = if (holding) "松手" else "轻捏"
        session.dragInstruction = when {
            move == null -> trayBlocked(w)
            result?.accepted == false -> result.message ?: "这里放不下。"
            pick.id==Piece.SEED && w.planted && w.rooms.any { it.fruit.exists } -> "${action}拔苗放上右架，箱外的金果会消失"
            w.finale -> "${action}放上右架 · 来自${w.location(checkNotNull(move.local.day))}"
            else -> "${action}放上右架 · 仍是${move.local.day?.label}的物件，会随过去改变"
        }
    }

    private fun putOnTray(w: RelayWorld, pick: Pick, i: Int) {
        choose(w,null)
        val move = trayPlan(w,pick,i)
        if (move==null) {
            session.feedback(trayBlocked(w),true)
            return
        }
        val command = move.command
        if (command != null && !session.execute(command).accepted) return
        toys?.freePeg(move.slot)
        bench.place(session.world,move)
        if (command==null) session.playEffect(SoundCue.KNOCK)
        val origin = w.location(checkNotNull(move.local.day))
        val rule = if (w.finale) "换房间需经过紫箱。" else "只有紫箱能跨天。"
        session.feedback("右架 · ${origin}的${label(session.world,move.local)}　$rule")
    }

    /** Hovering a seat and releasing a drag use the very same rule check. No glow for a rejection. */
    private fun indicate(w:RelayWorld, pick:Pick, landing:Landing?, holding:Boolean) {
        val cmd = landing?.command
        trayPreview = null
        val result = cmd?.let { if (bench.isReturn(it)) RelayResult(w,true) else session.preview(it) }
        preview = landing?.takeIf { result?.accepted == true }
        val atRisk = result?.accepted==true && pick.id==Piece.SEED &&
            w.rooms.any { it.fruit.exists } && result.world.rooms.none { it.fruit.exists }
        loss = if (atRisk) Pick(Era.entries.first { w[it].fruit.exists },Piece.APPLE) else null
        val name = label(w,pick)
        val action = if (holding) "松手" else "轻捏"
        session.dragInstruction = when {
            cmd==null -> if (holding) name else "已选中$name · 轻捏落点，再捏原物放回"
            result?.accepted!=true -> result?.message ?: "这里放不下$name"
            atRisk -> "${action}拔苗，箱外的金果会一同消失"
            pick.id == Piece.SEED -> if (w.planted) "${action}拔苗，移到浅碟" else "${action}种回花盆"
            cmd.stores -> "${action}保管 · $name"
            else -> "$name　→　${w.location(cmd.era)}的${cmd.target.title}"
        }
    }

    private fun perform(c: RelayCommand) {
        choose(session.world,null)
        if (bench.isReturn(c)) {
            bench.remove(Pick(c.era,c.id))
            session.playEffect(SoundCue.KNOCK,c.era)
            session.feedback("已放回${session.world.location(c.era)}的${c.target.title}。")
            return
        }
        val result = session.execute(c)
        if (!result.accepted) {
            session.playEffect(SoundCue.WOBBLE,c.era)
            if (result.message == null) session.feedback("它还在原处。")
            if (c.target == Site.LOAD || c.target == Site.BASKET || c.id==Piece.WHEEL) workshop?.bounce(c.era)
        } else if (c.target == Site.LOAD && !result.world[c.era].jug.wet) workshop?.bounce(c.era)
        hovered = null
    }

    private fun tap(hit: Entity) {
        val w = session.world
        if (hit == tower?.core) {
            tower?.release()
            if (w.won && session.homecoming == Homecoming.DONE) session.replayHomecoming()
            else session.playEffect(SoundCue.BELL)
            return
        }
        val active = selected
        if (active!=null) {
            val peg = traySeats[hit] ?: toys?.peg(hit)
            if (peg!=null) return putOnTray(w,active,peg)
            toys?.bowl(hit)?.let { seat ->
                PropDrop.command(active,seat)?.let { return perform(it) }
            }
        }
        if (toys?.tap(hit) == true || w.won) return
        val pick = grips[hit]
        if (active != null) {
            val slot = seats[hit] ?: pick?.day?.let { d ->
                if (pick.id.mirror && active.id.mirror && pick != active) Seat(d,w.item(pick.id,d).site) else null
            }
            val cmd = slot?.let { PropDrop.command(active,it) }
            choose(w,null)
            if (cmd != null) {
                perform(cmd)
                return
            }
            if (pick == active) return
        }
        if (pick == null) return
        when {
            frozen(w,pick) -> {
                session.feedback("齿轮冻在底座上了。")
                session.playEffect(SoundCue.KNOCK)
            }
            pick.id == Piece.SEED -> perform(PropDrop.transplant(w))
            pick.id.switch -> perform(RelayCommand(checkNotNull(pick.day),pick.id,Site.PRESS))
            pick.id.mirror && pick.day != null && bench.slot(pick)==null -> perform(RelayCommand(pick.day,pick.id,Site.SPIN))
            else -> {
                choose(w,pick)
                session.playEffect(SoundCue.INTERACT)
            }
        }
    }

    fun endInteraction(session: ChronosSession) {
        if (!available()) {
            cancelInteraction()
            return
        }
        val hit = pinched ?: return
        val pick = held
        val p = hand
        val now = SystemClock.uptimeMillis()
        val peg = if (pick != null && p != null) trayTarget(session.world,pick,p) else null
        val landing = if (pick != null && p != null && peg==null)
            PropDrop.find(session.world,pick,rooms,p,bench.slot(pick)) else null
        // A highlighted socket in two-pinch mode is a tap target, never a dragged object.
        val quick = g.quickRelease(distance,now-pressed,pick!=null && (preview!=null || trayPreview!=null))
        val putBack = regrip && quick
        regrip = false
        released = now
        previousGrip = hit
        val w = session.world
        pinched = null
        hand = null
        held = null
        preview = null
        trayPreview = null
        loss = null
        session.dragInstruction = null
        when {
            toys?.dragging == true -> toys?.finish()
            tower?.holding == true && !quick -> {
                tower?.release()
                session.playEffect(SoundCue.BELL)
            }
            putBack -> choose(w,null)
            quick && pick?.id?.mirror==true && now-pressed>=430 -> choose(w,pick)
            quick -> tap(hit)
            pick == null || p == null -> {
                if (selected!=null) choose(w,selected)
                else if (g.canFlick(grips[hit]?.id,distance)) tap(hit)
            }
            else -> {
                if (peg != null) putOnTray(w,pick,peg)
                else if (landing != null) perform(landing.command)
                else {
                    val room = g.vaultDestination(p,rooms)
                    session.playEffect(SoundCue.WOBBLE,room ?: session.activeEra)
                    session.feedback(when {
                        pick.id==Piece.SEED -> if (w.planted) "树苗不用装箱，拉出花盆或轻捏即可。" else "轻捏树苗就能种回去。"
                        pick.day != null && room != null && room != pick.day -> if (w.finale)
                            "换房间要先把物品放进紫色保管箱。" else "跨天要先把物品放进紫色保管箱。"
                        pick.day == null -> "物品还在保管箱里。靠近落点再松手。"
                        else -> "没放稳，${label(w,pick)}回到了原处。"
                    })
                }
            }
        }
    }

    fun handleTap(hit: Entity?, session: ChronosSession) {
        if (hit == null || !startGesture() || pinched != null) return
        // Some SDK builds also deliver a tap immediately after dragEnd for the same pinch.
        if (hit == previousGrip && SystemClock.uptimeMillis()-released < 135L) return
        tap(hit)
    }

    fun cancelInteraction() {
        regrip = false
        pinched = null
        hand = null
        held = null
        hovered = null
        preview = null
        selected = null
        loss = null
        underPointer = null
        trayPreview = null
        traySeats.keys.forEach { it.enabled = false }
        seats.keys.forEach { it.enabled = false }
        if (tower?.holding == true) tower?.release()
        toys?.cancel()
        session.dragInstruction = null
        session.hoveredLabel = null
    }
}
