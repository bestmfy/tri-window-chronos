package com.spaceapp.triwindowchronos.content

import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.spaceapp.triwindowchronos.Clockhouse
import com.spaceapp.triwindowchronos.Era
import com.spaceapp.triwindowchronos.Homecoming
import com.spaceapp.triwindowchronos.RelayLevel
import com.spaceapp.triwindowchronos.RelayWorld
import com.spaceapp.triwindowchronos.Site
import com.spaceapp.triwindowchronos.Sunlight
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Mechanisms shared by multiple rooms. The stage root owns every node and CabinScene owns the paints. */
internal class ClockhouseScene(private val art: CabinScene) {
    private val path = ClockhousePath
    private lateinit var lift: Entity
    private lateinit var rider: Entity
    private lateinit var riderFeet: Entity
    private lateinit var bloom: Entity
    private lateinit var leftSpan: Entity
    private lateinit var rightSpan: Entity
    private lateinit var winch: Entity
    private lateinit var pendulum: Entity
    private lateinit var water: Entity
    private lateinit var beacon: Entity
    private val flow = mutableListOf<Entity>()
    private var spilling = 0f
    private var lastSeen = -1
    private var optical = false
    private var board: RelayWorld? = null
    private lateinit var running: Entity
    private lateinit var loaded: Entity
    private lateinit var fire: Entity
    private lateinit var ash: Entity
    private lateinit var arrival: Entity
    lateinit var core: Entity
        private set
    private lateinit var crystal: Entity
    private var swing = 0f
    private var velocity = 0f
    var holding = false
        private set
    private val galleries = mutableListOf<Entity>()
    private val tracers = mutableListOf<Entity>()
    private val origins = mutableListOf<Vector3>()
    private var deployed = 0f
    private val lights = mutableListOf<Entity>()
    private val sparks = mutableListOf<Entity>()
    private val signals = mutableListOf<Entity>()
    private var left = 0f
    private var right = 0f
    private var rotation = 0f
    private var gaze = 74f

    suspend fun build(stage: Entity, rooms: Map<Era, Entity>) = with(art) {
        val yesterday = rooms.getValue(Era.PAST)
        val today = rooms.getValue(Era.PRESENT)
        val tomorrow = rooms.getValue(Era.FUTURE)
        val home = stage.group(-path.COLUMN,path.ABOVE,-.088f).apply {
            size(path.SCALE)
            turn(pitch=StageGeometry.TABLE_PITCH)
        }
        joinery.home(home)
        // The four landscapes become keepsakes above the family's hearth.
        for ((i,l) in RelayLevel.mainRooms.withIndex()) {
            val frame = home.group(if (i%2==0) -.062f else .062f,
                if (i<2) .218f else .148f,-.005f).apply { size(.77f) }
            portrait(frame,l)
        }
        val door = joinery.piece(home,"hatch")
        door.root.units(-.105f,1.572f,.686f)
        arrival = door["door"]
        home.placeGlb("planter_pot_wet.glb",.094f,StageGeometry.FLOOR_Y,.065f)
        bloom = home.keepsakeBloom(.094f,StageGeometry.FLOOR_Y+.031f,.065f).apply { enabled=false }
        fire = home.group(-.091f,StageGeometry.FLOOR_Y,.055f).apply {
            placeGlb("fireplace_fire.glb",0f,0f,0f,.82f)
            enabled=false
        }
        ash = home.group(-.091f,StageGeometry.FLOOR_Y,.055f).apply {
            placeGlb("fireplace_ash.glb",0f,0f,0f,.82f)
        }
        // Brass strips around the four windows are the last four notes of the music box.
        for ((index, r) in listOf(yesterday, today, tomorrow, home).withIndex()) {
            val x = if (index == 0 || index == 3) -path.COLUMN else path.COLUMN
            val y = if (index <= 1) path.BELOW else path.ABOVE
            origins += Vector3(x, y + 0.304f, 0.012f)
            tracers += stage.group(0f, 0f, 0f).apply {
                sphere(0f, 0f, 0f, 0.009f, candle)
                for (i in 1..3) sphere(-0.012f * i, 0f, 0f, 0.0065f - 0.001f * i, snow)
                enabled = false
            }
            lights += r.group(0f, 0.290f, -0.045f).apply {
                for (s in listOf(-1f, 1f)) {
                    box(0.060f * s, 0f, 0f, 0.004f, 0.064f, 0.003f, candle)
                    box(0f, 0.031f * s, 0f, 0.120f, 0.004f, 0.003f, candle)
                }
                box(0f, 0f, 0f, 0.003f, 0.060f, 0.003f, candle)
                box(0f, 0f, 0f, 0.116f, 0.003f, 0.003f, candle)
                enabled = false
            }
            // Relight the eaves along with the panes, in the same order the robot visited.
            val ribbon = lights.last()
            for (s in listOf(-1f, 1f)) {
                val beam = ribbon.group(s * 0.078f, 0.121f, 0.111f)
                beam.turn(roll = -s * 28f)
                beam.box(0f, 0f, 0f, 0.18f, 0.004f, 0.004f, candle)
                for (j in 0..2) beam.sphere(-0.050f + j * 0.050f, -0.004f, 0.002f, 0.0046f, snow)
            }
        }
        val galleryWidth = (path.COLUMN - 0.143f * path.SCALE) * 2f
        run {
            val height = path.lowY
            val passage = stage.group(0f, height, path.laneZ).apply { turn(pitch = StageGeometry.TABLE_PITCH) }
            galleries += passage
            passage.box(0f, -0.008f, 0f, galleryWidth, 0.015f, 0.065f, timber)
            passage.box(0f, -0.004f, 0.033f, galleryWidth, 0.004f, 0.003f, brassConduit)
            passage.box(0f, 0.027f, -0.032f, galleryWidth, 0.005f, 0.005f, brassConduit)
            for (i in -2..2) {
                passage.box(i * 0.030f, 0.013f, -0.032f, 0.005f, 0.027f, 0.005f, timber)
                passage.sphere(i * 0.030f, 0.029f, -0.032f, 0.004f, candle)
            }
        }
        buildLift(stage)
        buildBridge(stage)
        // A single robot physically rides the lift. No swapping models at door thresholds.
        riderFeet = stage.group(0f, 0f, 0f).apply {
            turn(pitch = StageGeometry.TABLE_PITCH)
            transform.setScaleVector(Vector3(path.SCALE))
        }
        rider = riderFeet.group(0f, 0f, 0f).apply {
            joinery.piece(this,"actor")
            box(0f, 0.036f, 0f, 0.025f, 0.005f, 0.021f, cranberry)
            box(-0.009f, 0.029f, 0.011f, 0.006f, 0.015f, 0.003f, cranberry).turn(roll = -14f)
        }

        // The crystal at the centre of the jigsaw becomes the pendulum of the whole building.
        stage.box(0f, path.highY - 0.017f, 0f, 0.052f, 0.018f, 0.063f, midnight)
        pendulum = stage.group(0f, path.highY - 0.020f, 0.017f)
        pendulum.box(0f, -path.PENDULUM_ARM/2, 0f, 0.004f, path.PENDULUM_ARM, 0.004f, brassConduit)
        core = pendulum.group(0f, -path.PENDULUM_ARM, 0f)
        crystal = core.group(0f, 0f, 0f).apply {
            placeGlb("chronos_crystal.glb", 0f, -0.034f, 0f, 1.35f)
        }
        repeat(20) { i ->
            sparks += stage.group(0f, 0f, 0f).apply {
                val c = if (i % 3 == 0) snow else candle
                box(0f, 0f, 0f, 0.005f, 0.016f, 0.004f, c)
                box(0f, 0f, 0f, 0.012f, 0.004f, 0.004f, c)
                enabled = false
            }
        }
    }

    private fun buildLift(stage: Entity) = with(art) {
        val x = path.LIFT_X
        val z = path.laneZ
        val mid = (path.lowY + path.highY) / 2
        val gantry = stage.group(x, mid, z)
        val height = path.highY - path.lowY
        for (s in listOf(-1f, 1f)) {
            gantry.box(0.054f * s, 0.037f, -0.040f, 0.011f, height + 0.134f, 0.011f, timber)
            gantry.box(0.047f * s, 0.037f, -0.033f, 0.003f, height + 0.128f, 0.003f, brassConduit)
            gantry.box(0f, height / 2 + 0.091f * s + 0.005f, -0.041f,
                0.113f, 0.006f, 0.006f, brassConduit)
        }
        gantry.box(0f, height / 2 + 0.104f, -0.027f, 0.140f, 0.014f, 0.045f, holly)
        winch = gantry.group(0f, height / 2 + 0.087f, 0.002f)
        for (i in 0..3) {
            winch.box(0f, 0f, 0f, 0.010f, 0.068f, 0.010f, brassConduit).turn(roll = i * 45f)
        }
        winch.sphere(0f, 0f, 0.002f, 0.021f, timber)
        winch.sphere(0f, 0f, 0.019f, 0.008f, cranberry)
        running = winch.group(0f, 0f, 0.020f).apply {
            sphere(0f, 0f, 0f, 0.009f, candle)
            enabled = false
        }
        // Lamps climb the side rail as soon as the winding gear is freed.
        repeat(9) { i ->
            signals += gantry.sphere(0.054f, -height / 2 + i * height / 8, -0.029f, 0.005f, candle)
        }
        lift = stage.group(x, path.lowY, z)
        lift.box(-0.010f, -0.009f, 0f, 0.145f, 0.017f, 0.079f, holly)
        lift.box(-0.010f, -0.003f, 0.040f, 0.146f, 0.005f, 0.004f, candle)
        lift.box(0.023f, 0.036f, -0.029f, 0.070f, 0.005f, 0.005f, brassConduit)
        for (s in listOf(-1f, 1f)) {
            lift.box(0.057f, 0.019f, 0.028f * s, 0.005f, 0.040f, 0.005f, timber)
            lift.sphere(0.057f, 0.043f, 0.028f * s, 0.007f, candle)
        }

        val hook = lift.group(.038f,path.LANTERN_HEIGHT,.006f)
        hook.box(0f,-.017f,0f,.004f,.038f,.004f,brassConduit)
        for (s in listOf(-1f,1f)) hook.box(0f,.013f*s,0f,.027f,.005f,.020f,holly)
        beacon = hook.sphere(0f,0f,0f,.012f,honey)
    }

    private fun buildBridge(r: Entity) = with(art) {
        // The two halves have independent supports. A float rises on the left, a sun latch drops on the right.
        val gap = path.GAP
        fun span(side: Float, color: Color4): Entity {
            val hinge = r.group(-gap*side,path.highY,path.laneZ)
            hinge.box(side*gap/2,-.007f,0f,gap,.010f,.060f,color)
            for (i in 0..4) {
                val x = side*gap*(i+.5f)/5
                hinge.box(x,-.002f,0f,gap*.17f,.004f,.056f,timber)
                hinge.sphere(x,-.003f,.030f,.0026f,honey)
            }
            hinge.sphere(0f,0f,.029f,.006f,brassConduit)
            hinge.box(side*(gap-.002f),-.006f,0f,.004f,.010f,.063f,candle)
            return hinge
        }
        leftSpan = span(1f,holly)
        rightSpan = span(-1f,brassConduit)
        leftSpan.box(gap/2,-.016f,0f,gap-.008f,.014f,.048f,honey)
        wheel(r,gap,path.highY,path.laneZ+.035f,.016f,brassConduit)
        loaded = star(r,gap,path.highY,path.laneZ+.048f,.010f,honey)
        val drain = path.drain
        val well = path.well
        // The brass lip stays above the drain so the plug remains accessible at full water level.
        val basin = r.group(-gap/2,path.basinFloor,path.laneZ)
        basin.box(0f,0f,.020f,gap+.015f,.009f,.144f,midnight)
        for (s in listOf(-1f,1f)) {
            basin.box(s*(gap+.010f)/2,.031f,0f,.006f,.066f,.096f,timber)
            basin.box(s*(gap+.010f)/2,.032f,.043f,.005f,.063f,.010f,brassConduit)
        }
        water = basin.group(0f,.004f,0f)
        water.box(0f,.030f,0f,gap+.004f,.060f,.080f,waterBlue)
        water.box(0f,.059f,0f,gap+.005f,.003f,.082f,iceBlue)
        disc(r,drain.x,drain.y,drain.z-.022f,.024f,brassConduit)
        disc(r,drain.x,drain.y,drain.z-.018f,.018f,shadow)
        disc(r,well.x,well.y-.014f,well.z,.035f,brassConduit,false)
        disc(r,well.x,well.y-.011f,well.z,.030f,midnight,false)
        for ((a,b) in path.inlet.zipWithNext()) {
            r.box(0f,0f,0f,.001f,.001f,.001f,brassConduit).join(a,b,.006f)
            r.sphere(b.x,b.y,b.z,.0048f,brassConduit)
        }
        repeat(5) { flow += r.sphere(0f,0f,0f,.005f,iceBlue) }
    }

    fun grip() {
        holding = true
        velocity = 0f
    }

    fun swingBy(dx: Float) {
        if (holding) swing = StageGeometry.swingAngle(swing, dx)
    }

    fun release() {
        holding = false
        velocity = if (abs(swing) < 2f) 56f else -swing * 2f
    }

    fun reset() {
        swing = 0f
        velocity = 0f
        holding = false
        board = null
        lastSeen = -1
        spilling = 0f
        deployed = 0f
        left = 0f
        right = 0f
        gaze = 74f
    }

    fun tick(world: RelayWorld, dt: Float, time: Float, showMs: Long) {
        if (deployed < 1f) {
            deployed = (deployed + 1.4f * dt).coerceAtMost(1f)
            val width = 0.025f + 0.975f * deployed * (2f - deployed)
            galleries.forEach { it.transform.setScaleVector(Vector3(width, 1f, 1f)) }
        }
        val era = world.robotEra
        val elapsed = if (world.won) Clockhouse.walkMs(RelayLevel.HUB,era) else world.robotWalkMs
        val gearFree = era == Era.FUTURE || world.isDayOpen(Era.PRESENT)
        val upper = world[Era.FUTURE]
        val pressure = upper.water && upper.fruit.site == Site.DRAIN
        val released = board?.get(Era.FUTURE)?.water == true && !pressure
        if (world.rooms !== board?.rooms || era != board?.robotEra) {
            optical = era == Era.FUTURE && Sunlight.trace(world,Era.FUTURE).lit
            board = world
        }
        val effect = world.lastSound
        if (effect != null && lastSeen != effect.serial) {
            if (lastSeen >= 0 && effect.cue == com.spaceapp.triwindowchronos.SoundCue.SPLASH &&
                effect.era == Era.FUTURE) spilling = 1.35f
            lastSeen = effect.serial
        }
        if (released) spilling = .95f
        loaded.enabled = optical
        running.enabled = gearFree
        beacon.enabled = gearFree
        fun lower(value: Float, wanted: Boolean): Float {
            if (dt <= 0f) return if (wanted) 1f else 0f
            return (value + if (wanted) dt*1.8f else -dt*2.5f).coerceIn(0f,1f)
        }
        left = lower(left,pressure)
        right = lower(right,optical)
        val buoyancy = StageGeometry.ramp(left)
        water.enabled = left > 0f
        water.transform.setScaleVector(Vector3(1f,buoyancy.coerceAtLeast(.01f),1f))
        leftSpan.move(-path.GAP,path.highY-.056f*(1f-buoyancy),path.laneZ)
        rightSpan.turn(roll = (StageGeometry.ramp(right)-1f)*70f)
        spilling = (spilling-dt).coerceAtLeast(0f)
        flow.forEachIndexed { i, bead ->
            bead.enabled = spilling > 0f
            if (bead.enabled) {
                val f = (time*1.78f+i*.2f)%1f
                bead.at(path.waterDrop(pressure,f))
            }
        }
        val rising = era == Era.PRESENT && elapsed in Clockhouse.BOARD_LIFT_MS..Clockhouse.LIFT_TOP_MS
        if (gearFree || rising) rotation = (rotation + dt * if (rising) 210f else 24f) % 360f
        winch.turn(roll = if (gearFree || rising) rotation else rotation + sin(time * 12f) * 3f)
        val y = path.liftY(era, elapsed)
        lift.move(path.LIFT_X, y, path.laneZ)
        signals.forEachIndexed { i, lamp ->
            lamp.enabled = gearFree && (y >= path.lowY + i * (path.highY - path.lowY) / 8f || (time * 8f).toInt() % 10 == i)
        }
        val feet = path.feet(era, elapsed)
        val waiting = !world.onMove && !world.won
        val yaw = when {
            world.won -> 0f
            waiting -> 13f + sin(time * 2.9f) * 8f
            rising -> 75f - (y - path.lowY) / (path.highY - path.lowY) * 150f
            era == Era.FUTURE || (era == Era.PRESENT && elapsed > Clockhouse.LIFT_TOP_MS) -> -75f
            else -> 75f
        }
        gaze += (yaw - gaze) * (dt * 7f).coerceAtMost(1f)
        val show = showMs / 1000f
        val arrived = show - Homecoming.HOME.atMs / 1000f
        val gratitude = show - Homecoming.THANKS.atMs / 1000f
        val bow = if (world.won) sin(PI.toFloat() * (gratitude / 1.4f).coerceIn(0f, 1f)) else 0f
        val hop = if (world.won && arrived in 0f..0.9f) abs(sin(arrived * 6.98f)) * 0.019f else 0f
        riderFeet.move(feet.x, feet.y + hop, feet.z)
        rider.turn(pitch = 23f * bow, yaw = gaze,
            roll = if (waiting) 4f * sin(time * 3.1f) else 0f)
        if (!holding) {
            val driving = sin(time * 3.14f) * if (gearFree) 5.5f else 1.5f
            velocity += ((driving - swing) * 52f - velocity * 4.2f) * dt
            swing = (swing + velocity * dt).coerceIn(-path.MAX_ANGLE, path.MAX_ANGLE)
        }
        pendulum.turn(roll = swing)
        crystal.turn(yaw = time * 55f + if (world.won) show * 130f else 0f)
        lights.forEachIndexed { i, window ->
            val progress = (showMs - Homecoming.entries[i + 1].atMs) / 850f
            window.enabled = world.won && progress >= 0f
            val light = tracers[i]
            light.enabled = world.won && progress in -1f..0f
            if (light.enabled) {
                val source = origins[i]
                val f = 1f + progress
                light.move(f * source.x, (path.highY - 0.020f - path.PENDULUM_ARM) * (1f - f) + source.y * f + sin(f * PI.toFloat()) * 0.102f,
                    source.z * f + (1f - f) * 0.022f + 0.166f * sin(f * PI.toFloat()))
                light.turn(roll = if (source.x < 0f) 180f else 0f)
            }
        }
        val enter = if (world.won) 1f else if (era==Era.FUTURE)
            StageGeometry.between(elapsed,4_920,5_850) else 0f
        arrival.turn(yaw=-99f*StageGeometry.ramp(enter))
        fire.enabled = world.won && showMs >= Homecoming.HOME.atMs
        bloom.enabled = fire.enabled
        if (fire.enabled) {
            val f = (arrived / 1.12f).coerceIn(0.035f, 1f)
            bloom.transform.setScaleVector(Vector3(f * (2f - f)))
            bloom.turn(roll = 7.5f * sin(arrived * PI.toFloat() * 2f) / (1f + arrived))
        }
        ash.enabled = !fire.enabled
        sparks.forEachIndexed { i, spark ->
            val t = (arrived - (i % 5) * 0.27f) / 3.68f
            spark.enabled = world.won && t in 0f..1f
            if (spark.enabled) {
                val a = i * 2.4f + t * 3.2f
                val r = (0.11f + 0.34f * t)
                spark.move(-path.COLUMN * (1f - t) + cos(a) * r,
                    0.14f + 0.20f * sin(t * 3.14f) - 0.34f * t + 0.048f * sin(a),
                    0.132f + 0.091f * cos(a + t))
                spark.turn(roll = t * 285f + i * 21f)
                spark.transform.setScaleVector(Vector3(0.02f + sin(PI.toFloat() * t)))
            }
        }
    }
}
