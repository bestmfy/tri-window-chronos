package com.spaceapp.triwindowchronos

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * Pure-Kotlin procedural waveform synthesizer for [ChronosAudio].
 * Renders 24 kHz 16-bit stereo PCM with per-era panning and caches each distinct sound.
 */
internal object ChronosSynth {
    const val SAMPLE_RATE = 24_000

    private const val FAST_PITCH = 1.25
    private const val FAST_DURATION = 0.5

    private data class TickKey(val era: Era, val alternate: Boolean, val fast: Boolean)
    private data class CueKey(val cue: SoundCue, val era: Era)

    private val cache = HashMap<Any, ShortArray>()

    /** Stereo PCM for an era clock tick; [fast] raises pitch 25% and halves duration. */
    @Synchronized
    fun clockTick(era: Era, alternate: Boolean, fast: Boolean): ShortArray {
        val key = TickKey(era, alternate, fast)
        return cache.getOrPut(key) { renderClockTick(era, alternate, fast) }
    }

    /** Stereo PCM for a gameplay cue, panned by [era] where the cue is positional. */
    @Synchronized
    fun cue(cue: SoundCue, era: Era): ShortArray {
        val key = CueKey(cue, era)
        return cache.getOrPut(key) { renderCue(cue, era) }
    }

    private fun renderClockTick(era: Era, alternate: Boolean, fast: Boolean): ShortArray {
        val pan: Float = eraPan(era)
        val pitch: Double = if (fast) FAST_PITCH else 1.0
        val duration: Double = if (fast) FAST_DURATION else 1.0
        return when (era) {
            Era.PAST -> synthesizeWoodTick(
                baseHz = (if (alternate) 175.0 else 142.0) * pitch,
                pan = pan,
                durationScale = duration,
            )
            Era.PRESENT -> synthesizeCrispTick(
                baseHz = (if (alternate) 820.0 else 680.0) * pitch,
                pan = pan,
                durationScale = duration,
            )
            Era.FUTURE -> synthesizeWindChime(
                baseHz = (if (alternate) 1174.66 else 1396.91) * pitch,
                pan = pan,
                durationScale = duration,
            )
        }
    }

    private fun renderCue(cue: SoundCue, era: Era): ShortArray {
        val pan: Float = eraPan(era)
        return when (cue) {
            SoundCue.INTERACT -> synthesizeToneSequence(
                notes = listOf(440.0 to 0.06, 587.33 to 0.09),
                gain = 0.24,
                pan = pan,
            )
            SoundCue.STAGE_COMPLETE -> synthesizeToneSequence(
                notes = listOf(523.25 to 0.09, 659.25 to 0.11, 783.99 to 0.18),
                gain = 0.28,
                pan = pan,
            )
            SoundCue.TRANSFER -> synthesizeSweep(
                startHz = if (era == Era.FUTURE) 980.0 else 420.0,
                endHz = if (era == Era.FUTURE) 440.0 else 1040.0,
                durationSec = 0.26,
                pan = pan,
            )
            SoundCue.REWRITE -> synthesizeSweep(
                startHz = 310.0,
                endHz = 1320.0,
                durationSec = 0.40,
                pan = 0.0f,
            )
            SoundCue.WARNING -> synthesizeToneSequence(
                notes = listOf(293.66 to 0.12, 220.0 to 0.22),
                gain = 0.24,
                pan = pan,
            )
            SoundCue.VICTORY -> synthesizeToneSequence(
                notes = listOf(523.25 to 0.10, 659.25 to 0.10, 783.99 to 0.12, 1046.50 to 0.32),
                gain = 0.32,
                pan = 0.0f,
            )
            SoundCue.SPLASH -> synthesizeSplash(pan)
            SoundCue.KNOCK -> synthesizeKnock(pan)
            SoundCue.STEAM -> synthesizeSteam(pan)
            SoundCue.ICE_CRACK -> synthesizeIceCrack(pan)
            SoundCue.BELL -> synthesizeBell(pan = 0.0f)
            SoundCue.WOBBLE -> synthesizeWobble(pan)
            SoundCue.GROW -> synthesizeGrow(pan = 0.0f)
            SoundCue.DOOR_OPEN -> synthesizeDoorOpen(pan)
        }
    }

    private fun eraPan(era: Era): Float = when (era) {
        Era.PAST -> -0.65f
        Era.PRESENT -> 0.0f
        Era.FUTURE -> 0.65f
    }

    private fun synthesizeWoodTick(baseHz: Double, pan: Float, durationScale: Double): ShortArray {
        val frames = (SAMPLE_RATE * 0.075 * durationScale).toInt()
        return renderStereo(frames, pan) { i ->
            val t = i.toDouble() / SAMPLE_RATE
            val env = exp(-t * 58.0)
            val body = sin(2.0 * PI * baseHz * t) + 0.45 * sin(2.0 * PI * baseHz * 2.4 * t)
            body * env * 0.22
        }
    }

    private fun synthesizeCrispTick(baseHz: Double, pan: Float, durationScale: Double): ShortArray {
        val frames = (SAMPLE_RATE * 0.055 * durationScale).toInt()
        return renderStereo(frames, pan) { i ->
            val t = i.toDouble() / SAMPLE_RATE
            val env = exp(-t * 82.0)
            val click = sin(2.0 * PI * baseHz * t) + 0.35 * sin(2.0 * PI * baseHz * 2.0 * t)
            click * env * 0.18
        }
    }

    private fun synthesizeWindChime(baseHz: Double, pan: Float, durationScale: Double): ShortArray {
        val frames = (SAMPLE_RATE * 0.24 * durationScale).toInt()
        return renderStereo(frames, pan) { i ->
            val t = i.toDouble() / SAMPLE_RATE
            val attack = (t / 0.012).coerceAtMost(1.0)
            val env = attack * exp(-t * 14.0)
            val bell = sin(2.0 * PI * baseHz * t) + 0.35 * sin(2.0 * PI * baseHz * 2.756 * t)
            bell * env * 0.15
        }
    }

    private fun synthesizeToneSequence(
        notes: List<Pair<Double, Double>>,
        gain: Double,
        pan: Float,
    ): ShortArray {
        val totalFrames = notes.sumOf { (SAMPLE_RATE * it.second).toInt() }
        val leftGain = ((1f - pan) * 0.5f).coerceIn(0.15f, 1f)
        val rightGain = ((1f + pan) * 0.5f).coerceIn(0.15f, 1f)
        val out = ShortArray(totalFrames * 2)
        var offset = 0
        for ((hz, sec) in notes) {
            val frames = (SAMPLE_RATE * sec).toInt()
            for (i in 0 until frames) {
                val t = i.toDouble() / SAMPLE_RATE
                val attack = (t / 0.008).coerceAtMost(1.0)
                val decay = exp(-t * (6.5 / sec.coerceAtLeast(0.08)))
                val sample = (sin(2.0 * PI * hz * t) + 0.28 * sin(2.0 * PI * hz * 2.0 * t)) *
                    attack * decay * gain
                val idx = (offset + i) * 2
                out[idx] = toShort(sample * leftGain)
                out[idx + 1] = toShort(sample * rightGain)
            }
            offset += frames
        }
        return out
    }

    private fun synthesizeSweep(
        startHz: Double,
        endHz: Double,
        durationSec: Double,
        pan: Float,
    ): ShortArray {
        val frames = (SAMPLE_RATE * durationSec).toInt()
        var phase = 0.0
        return renderStereo(frames, pan) { i ->
            val ratio = i.toDouble() / frames
            val hz = startHz + (endHz - startHz) * ratio
            phase += 2.0 * PI * hz / SAMPLE_RATE
            val env = sin(PI * ratio) * exp(-ratio * 1.4)
            (sin(phase) + 0.3 * sin(phase * 2.0)) * env * 0.24
        }
    }

    private fun synthesizeChord(
        freqs: List<Double>,
        durationSec: Double,
        pan: Float,
    ): ShortArray {
        val frames = (SAMPLE_RATE * durationSec).toInt()
        return renderStereo(frames, pan) { i ->
            val t = i.toDouble() / SAMPLE_RATE
            val attack = (t / 0.015).coerceAtMost(1.0)
            val env = attack * exp(-t * 7.5)
            var sum = 0.0
            for (hz in freqs) sum += sin(2.0 * PI * hz * t)
            (sum / freqs.size) * env * 0.28
        }
    }

    private fun synthesizeSplash(pan: Float): ShortArray {
        val frames = (SAMPLE_RATE * 0.35).toInt()
        val partials = doubleArrayOf(430.0, 690.0, 1120.0, 1730.0, 2480.0, 3340.0)
        val decays = doubleArrayOf(24.0, 28.0, 34.0, 40.0, 48.0, 56.0)
        return renderStereo(frames, pan) { i ->
            val t = i.toDouble() / SAMPLE_RATE
            var splash = 0.0
            for (k in partials.indices) {
                splash += sin(2.0 * PI * partials[k] * t + k * 1.3) * exp(-t * decays[k]) / partials.size
            }
            // Low "bloop" pitch drop.
            val bloopHz = 95.0 + 190.0 * exp(-t * 24.0)
            val bloop = sin(2.0 * PI * bloopHz * t) * exp(-t * 15.0)
            (splash * 0.85 + bloop * 0.9) * 0.32
        }
    }

    private fun synthesizeKnock(pan: Float): ShortArray {
        val frames = (SAMPLE_RATE * 0.25).toInt()
        val hits = doubleArrayOf(0.0, 0.11)
        return renderStereo(frames, pan) { i ->
            val t = i.toDouble() / SAMPLE_RATE
            var sum = 0.0
            for (hit in hits) {
                val local = t - hit
                if (local >= 0.0) {
                    val env = exp(-local * 46.0)
                    val body = sin(2.0 * PI * 185.0 * local) +
                        0.5 * sin(2.0 * PI * 185.0 * 2.4 * local) +
                        0.22 * sin(2.0 * PI * 185.0 * 4.1 * local)
                    sum += body * env
                }
            }
            sum * 0.2
        }
    }

    private fun synthesizeSteam(pan: Float): ShortArray {
        val frames = (SAMPLE_RATE * 0.5).toInt()
        val partials = doubleArrayOf(2130.0, 2870.0, 3490.0, 4310.0, 5230.0, 6110.0, 7330.0, 8570.0)
        return renderStereo(frames, pan) { i ->
            val t = i.toDouble() / SAMPLE_RATE
            val attack = (t / 0.14).coerceAtMost(1.0)
            val env = attack * exp(-t * 3.4)
            var hiss = 0.0
            for (k in partials.indices) {
                // Slow cross-modulation gives the hiss a soft, breathing quality.
                val wobble = 1.0 + 0.25 * sin(2.0 * PI * (9.0 + k * 2.3) * t + k)
                hiss += sin(2.0 * PI * partials[k] * t + k * 0.7) * wobble
            }
            (hiss / partials.size) * env * 0.42
        }
    }

    private fun synthesizeIceCrack(pan: Float): ShortArray {
        val frames = (SAMPLE_RATE * 0.3).toInt()
        val crackPartials = doubleArrayOf(3100.0, 4680.0, 6850.0, 9200.0)
        val tinklePartials = doubleArrayOf(3960.0, 5290.0, 6740.0)
        val tinkleStart = 0.07
        return renderStereo(frames, pan) { i ->
            val t = i.toDouble() / SAMPLE_RATE
            val noise = deterministicNoise(i)
            var crack = 0.0
            for (k in crackPartials.indices) {
                crack += sin(2.0 * PI * crackPartials[k] * t + k) * exp(-t * (95.0 + k * 22.0))
            }
            crack = (crack / crackPartials.size + noise * 0.5 * exp(-t * 130.0)) * 0.85
            var tinkle = 0.0
            val local = t - tinkleStart
            if (local >= 0.0) {
                val env = exp(-local * 24.0) * (local / 0.006).coerceAtMost(1.0)
                for (k in tinklePartials.indices) {
                    tinkle += sin(2.0 * PI * tinklePartials[k] * local + k * 0.9) * env
                }
                tinkle = tinkle / tinklePartials.size * 0.6
            }
            (crack + tinkle) * 0.3
        }
    }

    private fun synthesizeBell(pan: Float): ShortArray {
        val frames = (SAMPLE_RATE * 0.9).toInt()
        val partials = listOf(
            1320.0 to 1.0,
            1320.0 * 2.0 to 0.42,
            1320.0 * 2.76 to 0.32,
            1320.0 * 4.07 to 0.2,
            1320.0 * 5.4 to 0.1,
        )
        val decays = doubleArrayOf(4.6, 6.0, 7.5, 10.0, 14.0)
        return renderStereo(frames, pan) { i ->
            val t = i.toDouble() / SAMPLE_RATE
            val attack = (t / 0.004).coerceAtMost(1.0)
            var sum = 0.0
            for (k in partials.indices) {
                val (hz, amp) = partials[k]
                sum += sin(2.0 * PI * hz * t) * amp * exp(-t * decays[k])
            }
            sum * attack * 0.2
        }
    }

    private fun synthesizeWobble(pan: Float): ShortArray {
        val frames = (SAMPLE_RATE * 0.35).toInt()
        var phase = 0.0
        return renderStereo(frames, pan) { i ->
            val t = i.toDouble() / SAMPLE_RATE
            val bend = 96.0 + 78.0 * exp(-t * 7.0)
            val wobble = 1.0 + 0.09 * sin(2.0 * PI * (20.0 + t * 30.0) * t)
            val hz = bend * wobble
            phase += 2.0 * PI * hz / SAMPLE_RATE
            val attack = (t / 0.015).coerceAtMost(1.0)
            val env = attack * exp(-t * 4.6)
            (sin(phase) + 0.22 * sin(phase * 2.0)) * env * 0.28
        }
    }

    private fun synthesizeGrow(pan: Float): ShortArray {
        val notes = listOf(440.0 to 0.2, 587.33 to 0.2, 739.99 to 0.2)
        val totalFrames = notes.sumOf { (SAMPLE_RATE * it.second).toInt() }
        val leftGain = ((1f - pan) * 0.5f).coerceIn(0.15f, 1f)
        val rightGain = ((1f + pan) * 0.5f).coerceIn(0.15f, 1f)
        val out = ShortArray(totalFrames * 2)
        var offset = 0
        for ((hz, sec) in notes) {
            val frames = (SAMPLE_RATE * sec).toInt()
            for (i in 0 until frames) {
                val t = i.toDouble() / SAMPLE_RATE
                val attack = (t / 0.025).coerceAtMost(1.0)
                val decay = exp(-t * 7.0)
                val fadeOut = ((sec - t) / 0.03).coerceIn(0.0, 1.0)
                val sample = (sin(2.0 * PI * hz * t) + 0.2 * sin(2.0 * PI * hz * 2.0 * t)) *
                    attack * decay * fadeOut * 0.2
                val idx = (offset + i) * 2
                out[idx] = toShort(sample * leftGain)
                out[idx + 1] = toShort(sample * rightGain)
            }
            offset += frames
        }
        return out
    }

    private fun synthesizeDoorOpen(pan: Float): ShortArray {
        val frames = (SAMPLE_RATE * 0.5).toInt()
        val creakStart = 0.06
        val creakEnd = 0.5
        var phase = 0.0
        return renderStereo(frames, pan) { i ->
            val t = i.toDouble() / SAMPLE_RATE
            // Latch click.
            val latchEnv = exp(-t * 150.0)
            val latch = (sin(2.0 * PI * 1450.0 * t) + 0.6 * sin(2.0 * PI * 2230.0 * t)) *
                latchEnv * 0.5
            // Wooden creak sweep.
            var creak = 0.0
            if (t >= creakStart) {
                val ratio = ((t - creakStart) / (creakEnd - creakStart)).coerceIn(0.0, 1.0)
                val hz = 330.0 + 250.0 * ratio + 18.0 * sin(2.0 * PI * 11.0 * t)
                phase += 2.0 * PI * hz / SAMPLE_RATE
                val env = sin(PI * ratio) * exp(-ratio * 1.2)
                creak = (sin(phase) + 0.42 * sin(phase * 2.0) + 0.2 * sin(phase * 3.0)) * env * 0.32
            }
            latch * 0.35 + creak
        }
    }

    private fun deterministicNoise(i: Int): Double {
        val raw = sin(i * 12.9898) * 43758.5453
        return (raw - kotlin.math.floor(raw)) * 2.0 - 1.0
    }

    private fun renderStereo(
        frames: Int,
        pan: Float,
        generator: (Int) -> Double,
    ): ShortArray {
        val leftGain = ((1f - pan) * 0.5f).coerceIn(0.15f, 1f)
        val rightGain = ((1f + pan) * 0.5f).coerceIn(0.15f, 1f)
        val out = ShortArray(frames * 2)
        for (i in 0 until frames) {
            val v = generator(i)
            out[i * 2] = toShort(v * leftGain)
            out[i * 2 + 1] = toShort(v * rightGain)
        }
        return out
    }

    private fun toShort(sample: Double): Short =
        (sample.coerceIn(-0.95, 0.95) * Short.MAX_VALUE).toInt().toShort()
}
