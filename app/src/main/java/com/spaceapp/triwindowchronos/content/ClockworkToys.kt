package com.spaceapp.triwindowchronos.content

import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.spaceapp.triwindowchronos.SoundCue
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Articulated toys share the scene's paint cache and lifetime. The collision shape
 * stays on the grip while the vanes, wings and umbrella move underneath it. */
internal class ClockworkToy(private val kind: Toy) {
    private lateinit var spindle: Entity
    private val moving = mutableListOf<Entity>()
    private var lastBeat = -1
    private val cyan = Color4(0.17f, 0.77f, 0.90f, 1f)
    private val pearl = Color4(1f, 0.91f, 0.72f, 1f)

    suspend fun build(art: CabinScene, body: Entity) = with(art) {
        when (kind) {
            Toy.ROCKER -> {
                spindle = joinery.piece(body,"horse").root
                spindle.at(StageGeometry.rockerPivot(0f))
            }
            Toy.TOP -> {
                spindle = body.group(0f,-kind.height/2,0f)
                moving += joinery.piece(spindle,"top").root
                disc(body,0f,-kind.height/2+.001f,0f,.010f,brassConduit,false)
            }
            Toy.PRISM -> {
                spindle = joinery.piece(body,"prism").root
                spindle.move(0f,-kind.height/2,0f)
                repeat(3) { i ->
                    moving += body.sphere(0f,0f,.017f,.0018f,listOf(cyan,candle,cranberry)[i])
                }
            }
            Toy.PINWHEEL -> {
                body.box(0f, -0.027f, 0f, 0.026f, 0.007f, 0.018f, holly)
                body.box(0f, -0.022f, 0f, 0.017f, 0.003f, 0.013f, brassConduit)
                body.box(0f, -0.006f, -0.002f, 0.003f, 0.037f, 0.003f, timber)
                spindle = body.group(0f, 0.009f, 0.003f)
                val colours = listOf(cranberry, candle, holly, cyan)
                for (i in 0..3) {
                    val wing = spindle.group(0f, 0f, 0f).apply { turn(roll = i * 90f) }
                    wing.box(0.003f, 0.011f, 0f, 0.012f, 0.018f, 0.001f, colours[i]).turn(yaw = -26f, roll = -17f)
                    wing.box(-0.0015f, 0.010f, 0.002f, 0.0035f, 0.017f, 0.001f, pearl).turn(yaw = 33f, roll = 16f)
                }
                spindle.sphere(0f, 0f, 0.002f, 0.0045f, brassConduit)
                spindle.sphere(0f, 0f, 0.005f, 0.0022f, candle)
            }
            Toy.GLOBE -> {
                // An open brass meridian lets the snow stay bright against the little navy house.
                body.box(0f, -0.023f, 0f, 0.036f, 0.009f, 0.030f, timber)
                body.box(0f, -0.019f, 0f, 0.037f, 0.003f, 0.031f, brassConduit)
                body.box(0f, -0.016f, 0f, 0.034f, 0.004f, 0.030f, snow)
                spindle = body.group(0f, 0.004f, 0f)
                repeat(14) { i ->
                    val rim = spindle.group(0f, 0f, 0f).apply { turn(roll = i * 360f / 14) }
                    rim.box(0f, 0.022f, 0f, 0.0104f, 0.0016f, 0.002f, if (i in 10..12) snow else brassConduit)
                }
                spindle.sphere(0f, 0.022f, 0f, 0.0028f, candle)
                body.box(-0.004f, -0.008f, 0f, 0.014f, 0.012f, 0.012f, midnight)
                body.box(-0.004f, -0.009f, 0.006f, 0.005f, 0.007f, 0.002f, candle)
                for (s in listOf(-1, 1)) {
                    body.box(-0.004f + 0.0045f * s, 0.0005f, 0f, 0.0125f, 0.0034f,
                        0.016f, cranberry).turn(roll = -s * 32f)
                }
                body.cone(0.0095f, -0.005f, 0f, 0.006f, 0.020f, holly)
                body.cone(0.0095f, 0.002f, 0f, 0.004f, 0.010f, snow)
                repeat(15) { i -> moving += spindle.sphere(0f, 0f, 0f, if (i % 2 == 0) 0.0015f else 0.001f, snow) }
            }
            Toy.BIRD -> {
                body.box(0f, -0.018f, 0f, 0.033f, 0.006f, 0.021f, midnight)
                body.box(0f, -0.015f, 0f, 0.031f, 0.002f, 0.020f, brassConduit)
                spindle = body.group(0f, 0f, 0f)
                for (s in listOf(-1, 1)) spindle.box(s * 0.004f, -0.011f, 0f, 0.002f, 0.010f, 0.002f, candle)
                spindle.sphere(0f, 0f, 0f, 0.012f, cyan)
                spindle.sphere(0f, 0f, 0.005f, 0.0095f, pearl)
                spindle.sphere(0.003f, 0.011f, 0.002f, 0.009f, holly)
                spindle.sphere(0.006f, 0.012f, 0.010f, 0.0024f, midnight)
                spindle.sphere(0.0066f, 0.013f, 0.0116f, 0.0009f, snow)
                spindle.cone(0.012f, 0.008f, 0.006f, 0.003f, 0.009f, candle).turn(roll = -83f)
                for (s in listOf(-1, 1)) {
                    val wing = spindle.group(s * 0.009f, 0.002f, 0f)
                    wing.box(s * 0.006f, 0f, 0f, 0.014f, 0.007f, 0.010f, midnight).turn(roll = -s * 15f)
                    wing.box(s * 0.012f, -0.002f, 0f, 0.006f, 0.003f, 0.009f, candle)
                    moving += wing
                }
            }
            Toy.MUSIC_BOX -> {
                body.box(0f, -0.019f, 0f, 0.043f, 0.016f, 0.034f, midnight)
                body.box(0f, -0.011f, 0f, 0.044f, 0.003f, 0.035f, brassConduit)
                repeat(7) { i ->
                    body.box(-0.015f + 0.005f * i, -0.018f, 0.018f, 0.004f, 0.010f, 0.002f, pearl)
                    if (i in listOf(1,2,4,5,6)) body.box(-0.0175f + 0.005f * i, -0.016f, 0.019f, 0.002f, 0.006f, 0.002f, timber)
                }
                spindle = body.group(0f, -0.010f, 0f)
                spindle.box(0f, 0.018f, 0f, 0.002f, 0.036f, 0.002f, brassConduit)
                spindle.sphere(0f, 0.035f, 0f, 0.0025f, candle)
                repeat(8) { i ->
                    val anchor = spindle.group(0f, 0.033f, 0f).apply { turn(yaw = i * 45f) }
                    val petal = anchor.group(0f, 0f, 0f)
                    petal.box(0f, 0f, 0.007f, 0.007f, 0.002f, 0.014f, if (i % 2 == 0) cranberry else pearl)
                    petal.box(0f, 0f, 0.018f, 0.015f, 0.002f, 0.011f, if (i % 2 == 0) cranberry else pearl)
                    petal.sphere(0f, 0f, 0.023f, 0.002f, candle)
                    moving += petal
                }
            }
            else -> error("No mechanical insert for $kind")
        }
    }

    /** Returns one existing game chime only when a new tooth passes the comb. */
    fun draw(motion: ToyMotion, time: Float): SoundCue? {
        val energy = motion.energy
        when (kind) {
            Toy.ROCKER -> {
                spindle.at(StageGeometry.rockerPivot(motion.tilt))
                spindle.turn(roll=motion.tilt)
            }
            Toy.TOP -> {
                val turn = motion.angle*PI.toFloat()/180f
                spindle.turn(pitch=motion.lean*sin(turn),roll=motion.lean*cos(turn))
                moving[0].turn(yaw=motion.angle)
            }
            Toy.PRISM -> moving.forEachIndexed { i,e ->
                e.enabled = energy>0f
                if (e.enabled) {
                    val t = (time*1.72f+i*.33f)%1f
                    e.move((i-1)*(.006f+.013f*t),.003f+.018f*t,.017f)
                    e.size(.0019f*sin(t*PI.toFloat())*energy+.0001f)
                }
            }
            Toy.PINWHEEL -> spindle.turn(roll = motion.angle)
            Toy.GLOBE -> moving.forEachIndexed { i, flake ->
                val t = (time * 0.70f + i * 0.381966f) % 1f
                val y = -0.016f + energy * (1f - t) * 0.034f
                val edge = sqrt((0.000387f - y * y).coerceAtLeast(0f))
                val a = i * 2.4f + time * 3f * energy
                flake.move(0.86f * edge * sin(a), y, 0.59f * edge * cos(a))
            }
            Toy.BIRD -> {
                val hop = abs(sin(time * 8.5f)) * energy
                spindle.move(0f, 0.009f * hop, 0f)
                spindle.turn(yaw = sin(time * 5f) * 23f * energy, roll = sin(time * 8.5f) * 9f * energy)
                val flap = 51f * sin(time * 18f) * energy - 18f
                moving[0].turn(roll = -flap)
                moving[1].turn(roll = flap)
            }
            Toy.MUSIC_BOX -> {
                spindle.turn(yaw = motion.angle)
                val spread = (energy * 4.6f).coerceAtMost(1f)
                moving.forEach { it.turn(pitch = 71f - 48f * spread) }
                val beat = ((1f - energy) * 7f).toInt()
                if (lastBeat != beat) {
                    lastBeat = beat
                    return when (beat) {
                        1, 4 -> SoundCue.KNOCK
                        2 -> SoundCue.BELL
                        5 -> SoundCue.GROW
                        else -> null
                    }
                }
            }
            else -> Unit
        }
        return null
    }
}
