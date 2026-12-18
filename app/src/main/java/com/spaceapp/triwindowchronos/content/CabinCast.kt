package com.spaceapp.triwindowchronos.content

import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.math.Vector3
import com.spaceapp.triwindowchronos.*
import com.spaceapp.triwindowchronos.Era.*
import com.spaceapp.triwindowchronos.Piece.*
import com.spaceapp.triwindowchronos.Site.*
import kotlin.math.*

/** A grip is centred on a visible mesh, including the object above the vault.
 * Only one hand or resting place owns a given grip at a time. */
internal class CabinCast(
    private val a: CabinScene,
    private val rooms: Map<Era,EraAnimState>,
    private val bench: Workbench,
) {
    private val g = StageGeometry

    private class Rig(val pick: Pick, val root: Entity, val model: Entity) {
        var full: Entity? = null
        var empty: Entity? = null
        var ice: Entity? = null
        var previous: Item? = null
        var p: Vector3? = null
        var start: Vector3? = null
        var fraction = 1f
        var scale = 0f
        var angle = 0f
        var moving = false
        var peg: Int? = null
    }

    private val props = mutableListOf<Rig>()
    private var violet: Entity? = null
    private var robot: Entity? = null
    private var ribbon: Entity? = null
    private val tracks = mutableListOf<Entity>()
    private lateinit var lid: Entity
    private var opening = 0f
    private val limbs = mutableListOf<Pair<Entity, Int>>()
    fun rendered(pick: Pick): Vector3? = props.firstOrNull { it.pick==pick }?.p
    private val flakes = mutableListOf<Entity>()
    private var award: Entity? = null
    private var look = 12f

    suspend fun build(stage: Entity, world: RelayWorld, register: (Pick,Entity) -> Unit) = with(a) {
        val portable = linkedSetOf<Piece>()
        for (d in Era.entries) for (id in SeasonMechanisms.controls(world.level,d)) {
            if (id.switch) continue
            if (id.portable && !(world.finale && id.mirror)) portable += id
            add(stage,Pick(d,id),register)
        }
        for (id in portable) add(stage,Pick(null,id),register)
        val v = g.vaultPos(world.level)
        val safe = joinery.piece(stage,"safe")
        safe.root.at(v)
        lid = safe["lid"]
        violet = stage.placeGlb("target_aura_violet.glb",v.x,v.y+.049f,v.z,.140f)
        if (world.finale) return@with
        repeat(2) { tracks += joinery.piece(stage,"link").root }
        robot = joinery.piece(stage,"actor").root.apply {
            for (side in listOf(-1,1)) for (part in listOf("Arm","Hand","Leg","Foot")) {
                findEntity("${part}_$side")?.let { limbs += it to if (part=="Leg" || part=="Foot") side else -side }
            }
            box(0f,.035f,0f,.023f,.0048f,.021f,cranberry)
            ribbon = box(-.011f,.029f,.009f,.006f,.016f,.003f,cherry)
        }
        // A solid little room rises at the end of a chapter and reappears in the four-piece gallery.
        award = stage.group(0f,0f,0f).apply {
            RoomDetails(a).souvenir(this,world.level)
            box(0f,-.012f,0f,.33f,.016f,.221f,brassConduit)
            enabled = false
        }
        repeat(18) { i ->
            val paint = when (i%3) { 0 -> honey; 1 -> snow; else -> trimFor(Era.entries[i%3]) }
            flakes += stage.group(0f,0f,0f).apply {
                box(0f,0f,0f,.015f,.004f,.004f,paint)
                box(0f,0f,0f,.004f,.019f,.004f,paint)
                enabled = false
            }
        }
    }

    private suspend fun add(stage: Entity, pick: Pick, register: (Pick,Entity) -> Unit) = with(a) {
        val grip = stage.group(0f,0f,0f)
        val body = grip.group(0f,0f,0f)
        val rig = Rig(pick,grip,body)
        when (pick.id) {
            SEED -> joinery.piece(body,"seed").root.units(0f,-.277f,0f)
            APPLE -> joinery.piece(body,"apple").root.units(0f,-.259f,0f)
            JUG -> {
                val cup = joinery.piece(body,"cup")
                cup.root.units(0f,-.333f,0f)
                rig.full = cup["fill"]
            }
            COG -> {
                rig.empty = joinery.piece(body,"gear").root
                rig.ice = joinery.piece(body,"ice").root.apply { units(0f,-.345f,0f) }
            }
            BRASS, GLASS -> joinery.piece(body,if (pick.id==BRASS) "mirror" else "blue").root.size(.795f)
            else -> error("Fixed handles belong to the mechanism")
        }
        register(pick,grip)
        props += rig
        grip.enabled = false
    }

    fun reset() {
        for (rig in props) {
            rig.root.enabled = false
            rig.p = null
            rig.previous = null
            rig.fraction = 1f
            rig.moving = false
            rig.peg = null
        }
        look = 12f
    }

    fun layTracks(level: RelayLevel) {
        for ((i,track) in tracks.withIndex()) {
            val d = Era.entries[i]
            val next = Era.entries[i+1]
            val a = CabinPath.lip(level,d,rooms.getValue(d),true)
            val b = CabinPath.lip(level,next,rooms.getValue(next),false)
            val avg = .5f*(rooms.getValue(d).scale+rooms.getValue(next).scale)
            track.at(g.lerp(a,b,.5f))
            track.turn(pitch=g.TABLE_PITCH,roll=atan2(b.y-a.y,b.x-a.x)*57.29578f)
            track.transform.setScaleVector(Vector3(g.dist(a,b)/(.61f*g.UNIT),avg,avg))
        }
    }

    fun tick(w: RelayWorld, dt: Float, time: Float, showMs: Long, held: Pick?, hand: Vector3?) {
        if (!w.finale) traveler(w,dt,time,showMs)
        val busy = held?.id?.portable == true || w.vault != null
        val degree = if (w.vault!=null) -81.3f else -109.61f
        opening = if (dt<=0f) degree else opening+(degree-opening).coerceIn(-dt*120f,dt*120f)
        lid.turn(pitch=opening)
        violet?.enabled = busy
        if (busy) violet?.size(.128f+.012f*sin(time*4f))
        // When a grip crosses the lip of the vault keep following that physical instance.
        // Take the snapshot before hiding the old grip, independent of list iteration order.
        val leaving = props.firstOrNull { it.pick.day==null && it.previous!=null && w.vault?.id!=it.pick.id }
        val returning = leaving?.p
        val newPick = w.vault?.let { Pick(it.sourceEra,it.id) }
        val entering = newPick?.let(::rendered)
        for (rig in props) {
            val pick = rig.pick
            val (day,id) = pick
            val item = if (day == null) w.vault?.takeIf { it.id == id }?.item
                else w.item(id,day).takeIf { it.exists }
            if (item == null) {
                if (rig.previous != null) {
                    rig.root.enabled = false
                    rig.p = null
                    rig.peg = null
                    rig.previous = null
                    rig.moving = false
                }
                continue
            }
            val prev = rig.previous
            if (item != prev) {
                rig.root.enabled = true
                rig.full?.enabled = item.wet
                rig.empty?.enabled = !item.frozen
                rig.ice?.enabled = item.frozen
                rig.previous = item
            }
            val grip = if (held == pick) hand else null
            val free = day == null
            val peg = bench.slot(pick)
            val shifted = peg != rig.peg
            rig.peg = peg
            val scale = when {
                free -> .93f
                peg != null -> g.trayItemScale(w.level)
                else -> rooms.getValue(checkNotNull(day)).scale
            }
            if (rig.scale != scale) {
                rig.root.size(scale)
                rig.scale = scale
            }
            val pitch = if (free || peg != null) 0f else if (id.mirror) g.TABLE_PITCH-13.3f else g.TABLE_PITCH
            val goal = peg?.let { g.trayPoint(it,id,w.level) } ?: PropDrop.source(w,pick,rooms)
            val transferred = when {
                dt == 0f || prev != null -> null
                free -> entering
                id == leaving?.pick?.id && day==w.lastSound?.era -> returning
                else -> null
            }
            val last = rig.p ?: transferred
            if ((shifted || rig.moving || transferred!=null || prev != null && prev.site != item.site) && grip == null && last != null) {
                rig.fraction = 0f
                rig.start = last
            }
            rig.moving = grip != null
            rig.fraction = if (dt == 0f || grip != null || prev == null && transferred==null) 1f else min(1f,rig.fraction+dt*4.1f)
            val p = when {
                grip != null -> Vector3(grip.x,grip.y,min(.310f,grip.z+.031f))
                rig.fraction < 1f -> {
                    val f = rig.fraction
                    val turn = g.lerp(checkNotNull(rig.start),goal,g.ramp(f))
                    Vector3(turn.x,turn.y+.008f*sin(f*PI.toFloat()),turn.z+.016f*sin(f*PI.toFloat()))
                }
                free -> Vector3(goal.x,goal.y+.003f*sin(time*3f),goal.z)
                else -> goal
            }
            if (p != rig.p) rig.root.at(p)
            rig.p = p
            val goalRoll = when {
                id.mirror -> if (item.slash) 45f else -45f
                id == COG && !free && item.site == AXLE -> g.millAngle(w,checkNotNull(day))+15f
                else -> 0f
            }
            if (prev == null || rig.angle != goalRoll || dt == 0f) {
                rig.angle = if (prev == null || dt == 0f || !id.mirror) goalRoll else
                    rig.angle+(goalRoll-rig.angle).coerceIn(-dt*690f,dt*690f)
                rig.model.turn(roll=rig.angle)
            }
            if (free || shifted || prev == null || dt == 0f) {
                rig.root.turn(pitch=pitch,yaw=if (free && !id.mirror) sin(time*1.7f)*28f else 0f)
            }
        }
    }

    private fun traveler(w: RelayWorld, dt: Float, time: Float, showMs: Long) {
        val f = CabinPath.feet(w,rooms)
        val show = showMs/1000f
        val pace = if (f.stepping) sin(time*23f) else 0f
        val jump = if (w.won && show < 1.21f) abs(sin(show*7.8f))*.024f*(1f-show/1.21f) else 0f
        val yaw = if (w.won) 0f else if (w.onMove) 73f else 15f+6f*sin(time*2f)
        look += (yaw-look)*(dt*8f).coerceAtMost(1f)
        robot?.apply {
            move(f.point.x,f.point.y+f.size*(jump+abs(pace)*.0028f),f.point.z)
            turn(pitch=g.TABLE_PITCH,yaw=look,roll=pace*4f + if (w.won) 7f*sin(show*6f)/(show+1f) else 0f)
            size(f.size)
        }
        for ((part,side) in limbs) {
            val stride = side*pace
            part.move(0f,.0029f*max(0f,stride),stride*.0048f)
        }
        ribbon?.turn(roll=-22f+8f*sin(time*8f))
        val showPiece = w.won && show in .32f..3.58f
        if (award?.enabled != showPiece) award?.enabled = showPiece
        if (showPiece) {
            val t = ((show-.32f)/3.26f).coerceIn(0f,1f)
            val size = g.ramp(min(t*4,(1-t)*4))
            award?.apply {
                move(.086f,-.246f+.030f*sin(t*PI.toFloat()),.201f)
                turn(pitch=8f,yaw=40f*sin((t-.5f)*4f))
                size(.015f+.58f*size)
            }
        }
        for ((i,flake) in flakes.withIndex()) {
            val t = (show-(i%6)*.11f)/2.54f
            val visible = w.won && t in .0f..1f
            if (flake.enabled != visible) flake.enabled = visible
            if (visible) {
                val angle = i*2.4f+t*1.34f
                flake.move(f.point.x*(1f-t)+(.082f+.117f*cos(angle))*t+.129f*sin(angle)*sin(t*PI.toFloat()),
                    f.point.y+.152f*sin(t*PI.toFloat())-.224f*t+.042f*sin(angle),.125f+.076f*sin(angle))
                flake.turn(roll=210f*t+i*60f)
                flake.size(.01f+sin(t*PI.toFloat()))
            }
        }
    }
}
