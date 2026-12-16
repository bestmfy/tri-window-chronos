package com.spaceapp.triwindowchronos

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ChronosSynthTest {
    @Test
    fun allSoundsAreNonEmptyEvenLengthAndAudible() {
        val sounds: List<ShortArray> = buildList {
            for (era in Era.entries) {
                for (alternate in listOf(false, true)) {
                    for (fast in listOf(false, true)) {
                        add(ChronosSynth.clockTick(era, alternate, fast))
                    }
                }
            }
            for (cue in SoundCue.entries) {
                for (era in Era.entries) {
                    add(ChronosSynth.cue(cue, era))
                }
            }
        }
        for (pcm in sounds) {
            assertTrue(pcm.isNotEmpty())
            assertEquals(0, pcm.size % 2)
            assertTrue(pcm.all { sample: Short -> sample >= Short.MIN_VALUE && sample <= Short.MAX_VALUE })
            assertTrue(pcm.any { sample: Short -> abs(sample.toInt()) > 500 })
        }
    }

    @Test
    fun pastAndFutureArePannedWhilePresentIsBalanced() {
        for (era in Era.entries) {
            for (alternate in listOf(false, true)) {
                for (fast in listOf(false, true)) {
                    assertEraBalance(
                        label = "tick $era alt=$alternate fast=$fast",
                        era = era,
                        pcm = ChronosSynth.clockTick(era, alternate, fast),
                    )
                }
            }
        }
        val pannedCues: List<SoundCue> = listOf(
            SoundCue.INTERACT,
            SoundCue.STAGE_COMPLETE,
            SoundCue.TRANSFER,
            SoundCue.WARNING,
            SoundCue.SPLASH,
            SoundCue.KNOCK,
            SoundCue.STEAM,
            SoundCue.ICE_CRACK,
            SoundCue.WOBBLE,
            SoundCue.DOOR_OPEN,
        )
        for (cue in pannedCues) {
            for (era in Era.entries) {
                assertEraBalance(
                    label = "cue $cue $era",
                    era = era,
                    pcm = ChronosSynth.cue(cue, era),
                )
            }
        }
        for (cue in SoundCue.entries) {
            val pcm: ShortArray = ChronosSynth.cue(cue, Era.PRESENT)
            assertEquals(
                "cue $cue PRESENT balanced",
                leftEnergy(pcm),
                rightEnergy(pcm),
            )
        }
    }

    @Test
    fun fastTicksAreShorterThanNormalTicks() {
        for (era in Era.entries) {
            for (alternate in listOf(false, true)) {
                val normal: ShortArray = ChronosSynth.clockTick(era, alternate, false)
                val fast: ShortArray = ChronosSynth.clockTick(era, alternate, true)
                assertTrue(
                    "$era alt=$alternate normal=${normal.size} fast=${fast.size}",
                    fast.size < normal.size,
                )
            }
        }
    }

    @Test
    fun repeatedRequestsReturnCachedInstances() {
        for (era in Era.entries) {
            for (alternate in listOf(false, true)) {
                for (fast in listOf(false, true)) {
                    val first: ShortArray = ChronosSynth.clockTick(era, alternate, fast)
                    val second: ShortArray = ChronosSynth.clockTick(era, alternate, fast)
                    assertSame(first, second)
                }
            }
        }
        for (cue in SoundCue.entries) {
            for (era in Era.entries) {
                val first: ShortArray = ChronosSynth.cue(cue, era)
                val second: ShortArray = ChronosSynth.cue(cue, era)
                assertSame(first, second)
            }
        }
        assertNotSame(
            ChronosSynth.clockTick(Era.PAST, false, false),
            ChronosSynth.clockTick(Era.PAST, true, false),
        )
        assertNotSame(
            ChronosSynth.clockTick(Era.PAST, false, false),
            ChronosSynth.clockTick(Era.PAST, false, true),
        )
        assertNotSame(
            ChronosSynth.cue(SoundCue.INTERACT, Era.PAST),
            ChronosSynth.cue(SoundCue.INTERACT, Era.FUTURE),
        )
    }

    @Test
    fun newCuesHaveExpectedDurationsAndBounds() {
        val expectedSeconds: Map<SoundCue, Double> = mapOf(
            SoundCue.SPLASH to 0.35,
            SoundCue.KNOCK to 0.25,
            SoundCue.STEAM to 0.5,
            SoundCue.ICE_CRACK to 0.3,
            SoundCue.BELL to 0.9,
            SoundCue.WOBBLE to 0.35,
            SoundCue.GROW to 0.6,
            SoundCue.DOOR_OPEN to 0.5,
        )
        for ((cue, seconds) in expectedSeconds) {
            for (era in Era.entries) {
                val pcm: ShortArray = ChronosSynth.cue(cue, era)
                assertTrue("$cue $era non-empty", pcm.isNotEmpty())
                assertEquals("$cue $era even length", 0, pcm.size % 2)
                assertEquals(
                    "$cue $era frame count",
                    (ChronosSynth.SAMPLE_RATE * seconds).toInt(),
                    pcm.size / 2,
                )
                assertTrue(
                    "$cue $era bounds",
                    pcm.all { sample: Short -> sample >= Short.MIN_VALUE && sample <= Short.MAX_VALUE },
                )
                assertTrue(
                    "$cue $era not silent",
                    pcm.any { sample: Short -> abs(sample.toInt()) > 500 },
                )
                val peak = pcm.maxOf { sample: Short -> abs(sample.toInt()) }
                assertTrue("$cue $era peak=$peak below clipping", peak < Short.MAX_VALUE)
                assertSame("$cue $era cached", pcm, ChronosSynth.cue(cue, era))
            }
        }
    }

    @Test
    fun bellAndGrowAreCenteredWhileOtherNewCuesArePositional() {
        for (cue in listOf(SoundCue.BELL, SoundCue.GROW)) {
            for (era in Era.entries) {
                val pcm: ShortArray = ChronosSynth.cue(cue, era)
                assertEquals("$cue $era centered", leftEnergy(pcm), rightEnergy(pcm))
            }
        }
        val positional: List<SoundCue> = listOf(
            SoundCue.SPLASH,
            SoundCue.KNOCK,
            SoundCue.STEAM,
            SoundCue.ICE_CRACK,
            SoundCue.WOBBLE,
            SoundCue.DOOR_OPEN,
        )
        for (cue in positional) {
            for (era in Era.entries) {
                assertEraBalance(
                    label = "new cue $cue $era",
                    era = era,
                    pcm = ChronosSynth.cue(cue, era),
                )
            }
            assertNotSame(
                "$cue distinct era PCM",
                ChronosSynth.cue(cue, Era.PAST),
                ChronosSynth.cue(cue, Era.FUTURE),
            )
        }
    }

    private fun assertEraBalance(label: String, era: Era, pcm: ShortArray) {
        val left: Long = leftEnergy(pcm)
        val right: Long = rightEnergy(pcm)
        when (era) {
            Era.PAST -> assertTrue("$label left=$left right=$right", left > right)
            Era.PRESENT -> assertEquals("$label left=$left right=$right", left, right)
            Era.FUTURE -> assertTrue("$label left=$left right=$right", right > left)
        }
    }

    private fun leftEnergy(pcm: ShortArray): Long {
        var sum = 0L
        for (i in 0 until pcm.size step 2) {
            val v: Long = pcm[i].toLong()
            sum += v * v
        }
        return sum
    }

    private fun rightEnergy(pcm: ShortArray): Long {
        var sum = 0L
        for (i in 1 until pcm.size step 2) {
            val v: Long = pcm[i].toLong()
            sum += v * v
        }
        return sum
    }
}
