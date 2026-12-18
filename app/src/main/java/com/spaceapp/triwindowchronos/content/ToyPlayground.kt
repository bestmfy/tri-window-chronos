package com.spaceapp.triwindowchronos.content

import android.os.SystemClock
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.math.Vector3
import com.spaceapp.triwindowchronos.ChronosSession
import com.spaceapp.triwindowchronos.Era
import com.spaceapp.triwindowchronos.RelayLevel
import com.spaceapp.triwindowchronos.Site
import com.spaceapp.triwindowchronos.SoundCue
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

private class HandToy(val seat: ToySeat, val root: Entity, val body: Entity, initial: ToyPose) {
    val kind = seat.toy
    var rest = seat
    val day get() = rest.era
    var motion = ToyMotion(kind)
    var pose = initial
    var peg: Int? = null
    var departure = initial
    var flight = 1f
    var dark: Entity? = null
    var bright: Entity? = null
    val motes = mutableListOf<Entity>()
    var mechanism: ClockworkToy? = null
    var rainwater: Entity? = null

    fun sendTo(destination: Int?, landing: ToySeat = seat) {
        departure = pose
        rest = landing
        peg = destination
        flight = 0f
    }
}

/** Interactive red herrings. The shelf has two physical places, independent of the single time vault.
 * No branch of this interaction can issue a puzzle command or change a collected room. */
internal class ToyPlayground(
    private val art: CabinScene,
    private val session: ChronosSession,
    private val rooms: Map<Era, EraAnimState>,
    private val bench: Workbench,
    private val plateBounce: (Era) -> Unit,
) {
    private val g = StageGeometry
    private val toys = mutableMapOf<Entity, HandToy>()
    private var held: HandToy? = null
    private var hand = Vector3(0f, 0f, 0f)
    private var distance = 0f
    private var pull = 0f
    private var began = 0L
    private var lastMove = 0L
    private var lastTap = -500L
    private var lastTapped: Entity? = null
    private var recallId = session.recallId
    private val dayBadges = mutableListOf<Triple<Int,Era,Entity>>()
    var preview: Vector3? = null
        private set
    private var ringing = 0f
    private var pairActive = false
    private var prismLight: Entity? = null
    private val spectrum = mutableListOf<Entity>()
    val dragging get() = held != null
    val heldPose get() = held?.pose
    val heldDiameter get() = held?.let { maxOf(it.kind.width,it.kind.height)*it.pose.scale*1.26f }

    suspend fun build(stage: Entity, level: RelayLevel, register: (Entity, Vector3) -> Unit) = with(art) {
        for ((day, room) in rooms) for (seat in g.toys(level, day)) {
            val kind = seat.toy
            val root = stage.group(0f, 0f, 0f).apply { enabled = false }
            val body = root.group(0f, 0f, 0f)
            val toy = HandToy(seat, root, body, g.seatPose(seat, room))
            val base = -kind.height * 0.5f
            when (kind) {
                Toy.PINWHEEL, Toy.GLOBE, Toy.BIRD, Toy.MUSIC_BOX, Toy.ROCKER, Toy.TOP, Toy.PRISM -> {
                    toy.mechanism = ClockworkToy(kind).also { it.build(art, body) }
                }
                Toy.BELL -> {
                    body.placeGlb("bell.glb", 0f, base, 0f)
                    body.box(0f, 0.009f, 0.006f, 0.019f, 0.003f, 0.004f, cranberry).turn(roll = 16f)
                    repeat(4) { toy.motes += root.sphere(0f, 0f, 0f, 0.002f, candle) }
                }
                Toy.CUP -> {
                    body.placeGlb("teacup.glb", 0f, base, 0f)
                    toy.rainwater = body.sphere(0f, 0.0085f, 0f, 0.010f, com.pico.spatial.core.math.Color4(0.15f, 0.69f, 0.98f, 1f)).apply {
                        transform.setScaleVector(Vector3(0.010f, 0.0014f, 0.010f))
                        enabled = false
                    }
                    // Brass ear and a blue motif distinguish the teacup from a spare pot.
                    body.box(0.016f, 0.006f, 0f, 0.009f, 0.002f, 0.003f, brassConduit)
                    body.box(0.020f, 0.001f, 0f, 0.002f, 0.011f, 0.003f, brassConduit)
                    body.box(0.015f, -0.004f, 0f, 0.011f, 0.002f, 0.003f, brassConduit)
                    body.box(0f, 0.002f, 0.0125f, 0.005f, 0.005f, 0.0015f, midnight).turn(roll = 45f)
                    repeat(5) { toy.motes += root.sphere(0f, 0f, 0f, 0.002f, snow) }
                }
                Toy.LAMP -> {
                    toy.dark = body.placeGlb("oil_lamp.glb", 0f, base, 0f)
                    toy.bright = body.group(0f, base, 0f).apply {
                        placeGlb("oil_lamp_lit.glb", 0f, 0f, 0f)
                        sphere(0f, 0.025f, 0.012f, 0.0075f, candle)
                        cone(0f, 0.032f, 0.012f, 0.006f, 0.014f, candle)
                        sphere(0f, 0.023f, 0.018f, 0.003f, snow)
                        enabled = false
                    }
                    repeat(5) { toy.motes += root.sphere(0f, 0f, 0f, 0.002f, candle) }
                }
                Toy.WHEEL -> {
                    body.placeGlb("corrupted_gear.glb", 0f, base, 0f)
                    for (i in 0..3) {
                        val spoke = body.group(0f, -0.002f, 0.008f)
                        spoke.turn(roll = 90f * i)
                        spoke.box(0f, 0.012f, 0f, 0.003f, 0.015f, 0.002f, brassConduit)
                        spoke.sphere(0f, 0.018f, 0.001f, 0.0025f, if (i == 0) candle else holly)
                    }
                    body.sphere(0f, -0.002f, 0.009f, 0.006f, candle)
                }
            }
            toy.motes.forEach { it.enabled = false }
            register(root,g.toyHitSize(kind))
            toys[root] = toy
            draw(toy, 0f)
            root.enabled = true
        }
        if (level==RelayLevel.LIGHT) {
            prismLight = stage.box(0f,0f,0f,.001f,.001f,.001f,candle).apply { enabled=false }
            for (tint in listOf(cherry,honey,pistachio,iceBlue,iris)) {
                spectrum += stage.box(0f,0f,0f,.001f,.001f,.001f,tint).apply { enabled=false }
            }
        }
        val origin = g.trayOrigin(level)
        stage.group(origin.x,origin.y,origin.z).apply {
            size(g.trayScale(level))
            box(0f, -0.019f, 0f, 0.297f, 0.017f, 0.146f, timber)
            box(0f, -0.010f, 0f, 0.298f, 0.003f, 0.147f, brassConduit)
            box(0f, -0.007f, 0f, 0.291f, 0.005f, 0.139f, midnight)
            for (i in 0..1) {
                val x = g.pegX(i) - g.SHELF_X
                box(x, -0.004f, 0f, 0.104f, 0.005f, 0.104f, holly)
                box(x, -0.002f, 0f, 0.052f, 0.003f, 0.052f, brassConduit).turn(yaw = 45f)
                box(x, -0.017f, 0.074f, 0.010f, 0.010f, 0.002f, candle).turn(roll = 45f)
                if (level == RelayLevel.HUB) continue
                for (day in Era.entries) {
                    val badge = group(x,-.0165f,.074f)
                    badge.box(0f,0f,0f,.068f,.023f,.005f,midnight)
                    datePlate(badge,day,0f,.00125f)
                    badge.enabled = false
                    dayBadges += Triple(i,day,badge)
                }
            }
        }
    }

    fun hasToy(i: Int) = toys.values.any { it.peg == i }
    fun freePeg(i: Int) = toys.values.firstOrNull { it.peg == i }?.sendTo(null)
    fun bowl(hit: Entity?): Seat? = toys[hit]?.let { toy ->
        if (toy.peg!=null) null else toy.rest.bowl?.let { Seat(toy.day,it) }
    }
    fun peg(hit: Entity?) = toys[hit]?.peg

    fun knows(hit: Entity?) = hit != null && hit in toys
    fun centre(hit: Entity?) = toys[hit]?.pose?.centre
    fun hover(hit: Entity?): String? = toys[hit]?.let {
        val action = if (it.peg == null) "轻捏玩一玩，捏住可换地方" else it.kind.play
        "${it.kind.label} · $action"
    }

    fun tap(hit: Entity?): Boolean {
        val toy = toys[hit] ?: return false
        val now = SystemClock.uptimeMillis()
        if (lastTapped === toy.root && now - lastTap < 145L) return true
        session.hoveredLabel = null
        lastTapped = toy.root
        lastTap = now
        session.playEffect(toy.motion.tap(), toy.day)
        session.feedback(when (toy.kind) {
            Toy.PINWHEEL -> "风往哪儿吹，纸风车就往哪儿转。"
            Toy.GLOBE -> "雪又落下来了。拿出来摇一摇试试。"
            Toy.BIRD -> "发条鸟醒了。灯边会更暖和。"
            Toy.MUSIC_BOX -> "小伞转一圈，雨点敲出一段旋律。"
            Toy.LAMP -> when {
                !toy.motion.lit -> "灯熄了。"
                session.world.level==RelayLevel.LIGHT -> "灯亮了。把它和小棱镜摆在一起试试。"
                else -> "灯亮了。把它和茶杯摆在一起试试。"
            }
            Toy.ROCKER -> "木马摇起来了，捏住左右推一推。"
            Toy.TOP -> "陀螺转慢了会打晃。往另一边拨试试。"
            Toy.PRISM -> "让小棱镜和亮着的提灯坐在一起。"
            Toy.CUP -> "还有一口茶。捏住拖到右下角，能拿出来玩。"
            Toy.WHEEL -> "轻轻一拨，小齿轮就能转好几圈。"
            Toy.BELL -> "叮！捏住铜铃左右摇一摇。"
        })
        return true
    }

    fun start(hit: Entity?): Boolean {
        val toy = toys[hit] ?: return false
        held = toy
        toy.motion.start()
        toy.departure = toy.pose
        hand = toy.pose.centre
        distance = 0f
        pull = 0f
        began = SystemClock.uptimeMillis()
        lastMove = began
        session.hoveredLabel = null
        session.dragInstruction = "${toy.kind.label} · 拖到窗台、篮子或右架"
        return true
    }

    fun drag(delta: Vector3) {
        val toy = held ?: return
        val next = g.handPoint(hand, delta, g.computeStageEnvelope(session.focusZoomMultiplier))
        // Even at maximum magnification there may be only a few millimetres of display depth
        // left in front of the tray. Measure the gesture before clipping the picture to the volume.
        distance += maxOf(g.dist(next, hand), abs(delta.z))
        pull = (pull + delta.z).coerceIn(-0.32f, 0.32f)
        val now = SystemClock.uptimeMillis()
        val movement = Vector3(next.x - hand.x, next.y - hand.y, next.z - hand.z)
        toy.motion.pull(movement, (now - lastMove) / 1000f)?.let { session.playEffect(it, toy.day) }
        hand = next
        lastMove = now
        toy.pose = g.handPose(toy.kind, toy.departure, next, pull)
        val landing = destination(toy)
        val rest = landing?.rest
        preview = when {
            rest != null -> g.restingPose(session.world,rest,rooms.getValue(rest.era)).centre
            landing?.peg != null -> g.displayPose(toy.kind,landing.peg).centre
            else -> null
        }
        session.dragInstruction = when {
            g.toyTouchesVault(hand,pull,session.world.level) -> "紫箱的光能留住它吗？"
            rest?.bowl != null -> "松手放进${rest.era.label}的${rest.bowl.title}"
            rest != null -> "松手${if (rest.hanging) "挂回" else "放在"}${rest.era.label}的${if (rest.hanging) "挂钩" else "窗台"}"
            landing != null -> "松手放上右架 · ${toy.kind.play}"
            else -> "这里放不下，试试别处。"
        }
    }

    private data class ToyLanding(val rest: ToySeat? = null, val peg: Int? = null)

    private fun destination(toy: HandToy): ToyLanding? {
        val w = session.world
        if (g.toyTouchesVault(hand,pull,w.level)) return null
        val target = g.toyDropRoom(hand,rooms,pull,toy.departure.centre)
        if (target != null) {
            val occupied = toys.values.filter { it !== toy && it.peg==null }.map { it.rest }
            val rest = g.toyRest(w,toy.seat,target,rooms.getValue(target),hand,occupied)
            if (rest != null) return ToyLanding(rest = rest)
            return null
        }
        fun busy(i: Int) = bench.occupant(i)!=null || toys.values.any { it !== toy && it.peg==i }
        val peg = g.shelfSlot(hand,busy(0),busy(1))
        return when {
            bench.occupant(peg) == null -> ToyLanding(peg=peg)
            bench.occupant(1-peg) == null -> ToyLanding(peg=1-peg)
            else -> null
        }
    }

    fun finish() {
        val toy = held ?: return
        held = null
        preview = null
        session.dragInstruction = null
        if (g.isQuickTap(distance, SystemClock.uptimeMillis() - began)) {
            if (toy.rest.hanging && toy.peg == null) toy.flight = 1f else toy.sendTo(toy.peg,toy.rest)
            tap(toy.root)
            return
        }
        val landing = destination(toy)
        val rest = landing?.rest
        val atVault = g.toyTouchesVault(hand,pull,session.world.level)
        when {
            rest != null -> {
                val slot = g.mechanismAt(session.world,rest.era,rooms.getValue(rest.era),hand)
                toy.sendTo(null,rest)
                val line = when {
                    rest.bowl != null -> {
                        plateBounce(rest.era)
                        "篮子晃了一下，${toy.kind.label}不够重。"
                    }
                    rest.era == Era.PAST && session.world.level == RelayLevel.SNOW && toy.kind == Toy.CUP -> {
                        toy.motion.catchRain()
                        "杯里接了几滴雪水。摇晃时能看到水面。"
                    }
                    slot == Site.POT -> if (toy.kind == Toy.CUP) "幼苗可不爱喝茶。" else "${toy.kind.label}生不出根来。"
                    slot == Site.WELL -> "${toy.kind.label}在井边晃了晃。"
                    rest.hanging -> "${toy.kind.label}挂好了。"
                    else -> "${rest.era.label} · ${toy.kind.label}　${toy.kind.play}"
                }
                session.playEffect(if (toy.kind == Toy.BELL) SoundCue.BELL else SoundCue.KNOCK,rest.era)
                session.feedback(line)
            }
            landing?.peg != null -> {
                val peg = landing.peg
                toys.values.firstOrNull { it !== toy && it.peg == peg }?.sendTo(null)
                toy.sendTo(peg)
                if (toy.motion.spunByHand && abs(toy.motion.speed) < 60f) toy.motion.tap()
                session.playEffect(SoundCue.INTERACT, toy.day)
                session.feedback("${toy.kind.label} · ${toy.kind.play}。拖到任一间屋的窗台都能摆放。")
            }
            else -> {
                toy.sendTo(toy.peg,toy.rest)
                session.playEffect(SoundCue.WOBBLE,toy.day)
                session.feedback(if (atVault) "紫光一闪，${toy.kind.label}弹回了原处。" else "这里放不下，换个位置试试。")
            }
        }
        session.displayedToys = toys.values.count { it.peg != null || it.rest != it.seat }
    }

    fun cancel() {
        preview = null
        val toy = held ?: return
        held = null
        toy.sendTo(toy.peg,toy.rest)
        session.dragInstruction = null
    }

    fun reset() {
        cancel()
        toys.values.forEach {
            it.motion = ToyMotion(it.kind)
            it.peg = null
            it.rest = it.seat
            it.flight = 1f
        }
        pairActive = false
        recallId = session.recallId
    }

    fun tick(dt: Float, time: Float) {
        if (recallId != session.recallId) {
            bench.clear()
            if (dt==0f) reset() else {
                recallId=session.recallId
                cancel()
                toys.values.filter { it.peg!=null || it.rest!=it.seat }.forEach { it.sendTo(null) }
            }
        }
        val a = toys.values.firstOrNull { it.peg == 0 && it !== held && it.flight >= 1f }
        val b = toys.values.firstOrNull { it.peg == 1 && it !== held && it.flight >= 1f }
        val cup = when {
            a?.kind == Toy.CUP && b?.kind == Toy.LAMP && b.motion.lit -> a
            b?.kind == Toy.CUP && a?.kind == Toy.LAMP && a.motion.lit -> b
            else -> null
        }
        val bird = when {
            a?.kind == Toy.BIRD && b?.kind == Toy.LAMP && b.motion.lit -> a
            b?.kind == Toy.BIRD && a?.kind == Toy.LAMP && a.motion.lit -> b
            else -> null
        }
        val prism = when {
            a?.kind == Toy.PRISM && b?.kind == Toy.LAMP && b.motion.lit -> a
            b?.kind == Toy.PRISM && a?.kind == Toy.LAMP && a.motion.lit -> b
            else -> null
        }
        if (!pairActive && (cup!=null || bird!=null || prism!=null)) session.hoveredLabel=null
        val peg = prism?.peg
        if (prismLight?.enabled != (peg!=null) && prismLight!=null) {
            prismLight?.enabled = peg!=null
            spectrum.forEach { it.enabled = peg!=null }
        }
        if (peg!=null && !pairActive) {
            val start = g.displayPose(Toy.LAMP,1-peg).centre
            val end = g.displayPose(Toy.PRISM,peg).centre
            prismLight?.join(start,end,.0022f)
            spectrum.forEachIndexed { i,beam -> beam.join(end,g.spectrumPoint(peg,i),.0032f) }
            session.feedback("一束灯光，变成了小小的彩虹。")
            session.playEffect(SoundCue.BELL,prism.day)
        }
        val bell = when {
            a?.kind == Toy.BELL && b?.kind == Toy.WHEEL && abs(b.motion.speed) > 90f -> a
            b?.kind == Toy.BELL && a?.kind == Toy.WHEEL && abs(a.motion.speed) > 90f -> b
            else -> null
        }
        if (!pairActive && cup != null) {
            session.feedback("灯边的茶，慢慢冒出了热气。")
            session.playEffect(SoundCue.STEAM, cup.day)
        }
        if (!pairActive && bell != null) session.feedback("小齿轮拨动了铜铃。再拨一下试试。")
        if (!pairActive && bird != null) {
            session.feedback("提灯暖起来了，发条鸟一直在跳舞。")
            session.playEffect(SoundCue.GROW, bird.day)
        }
        pairActive = cup != null || bell != null || bird != null || prism != null
        ringing -= dt
        if (bell != null && ringing <= 0f) {
            ringing = 0.62f
            session.playEffect(bell.motion.tap(), bell.day)
        }
        for ((i,day,badge) in dayBadges) {
            val show = bench.occupant(i)?.day==day
            if (badge.enabled != show) badge.enabled = show
        }
        for (toy in toys.values) {
            if (toy !== held) {
                val bowl = toy.rest.bowl
                if (bowl!=null && !g.bowlFree(session.world,toy.day,bowl)) toy.sendTo(null)
                val target = toy.peg?.let { g.displayPose(toy.kind, it) }
                    ?: g.restingPose(session.world,toy.rest,rooms.getValue(toy.day))
                toy.flight = (toy.flight + dt / 0.69f).coerceAtMost(1f)
                toy.pose = g.tossPose(toy.departure, target, toy.flight,
                    toHook = toy.rest.hanging && toy.peg == null)
            }
            toy.motion.advance(dt, toy === held, cup === toy || bird === toy || prism === toy)
            draw(toy, time)
        }
    }

    private fun draw(toy: HandToy, time: Float) {
        val pose = toy.pose
        val motion = toy.motion
        val p = pose.centre
        val hanging = toy.rest.hanging && toy.peg == null && toy !== held && toy.flight >= 1f
        val spin = if (toy.kind == Toy.WHEEL) motion.angle else 0f
        val bodyTilt = if (toy.kind==Toy.ROCKER) 0f else motion.tilt
        val roll = bodyTilt + spin + if (hanging) 2.5f * sin(time * 2.6f + toy.day.ordinal) else 0f
        val active = motion.energy > 0f || motion.lit
        val lift = if (hanging) 0f else abs(sin(bodyTilt * 0.0174533f)) * toy.kind.width * 0.42f
        if (toy.seat.hanging) {
            if (hanging) {
                val offset = g.swingOffset(toy.kind, roll)
                toy.body.move(offset.x, offset.y, offset.z)
            } else toy.body.move(0f, 0f, 0f)
        }
        toy.root.move(p.x, p.y + lift * pose.scale, p.z)
        toy.root.turn(pitch = pose.pitch, yaw = pose.yaw + motion.yaw)
        toy.root.transform.setScaleVector(Vector3(pose.scale))
        toy.body.turn(roll = roll)
        toy.rainwater?.enabled = motion.rainwater
        toy.mechanism?.draw(motion, time)?.let { session.playEffect(it, toy.day) }
        toy.bright?.enabled = motion.lit
        toy.dark?.enabled = !motion.lit
        toy.motes.forEachIndexed { i, mote ->
            mote.enabled = active
            if (active) {
                val f = (time * 0.85f + 0.20f * i) % 1f
                when (toy.kind) {
                    Toy.CUP -> mote.move(0.005f * sin(f * 7f + time * 3f), 0.012f + 0.035f * f, 0f)
                    Toy.BELL -> mote.move((if (i < 2) -1f else 1f) * (0.016f + 0.013f * f), (i % 2 - 0.5f) * 0.016f, 0f)
                    Toy.LAMP -> mote.move(0.023f * cos(i * 1.3f), f * 0.048f - 0.006f, sin(i * 1.3f) * 0.021f)
                    Toy.WHEEL, Toy.PINWHEEL, Toy.GLOBE, Toy.BIRD, Toy.MUSIC_BOX, Toy.ROCKER, Toy.TOP, Toy.PRISM -> Unit
                }
                val size = 0.00015f + 0.0022f * sin(3.14159f * f) * if (motion.lit) 1f else motion.energy
                mote.transform.setScaleVector(Vector3(size))
            }
        }
    }
}
