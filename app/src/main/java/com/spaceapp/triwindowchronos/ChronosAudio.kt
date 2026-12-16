package com.spaceapp.triwindowchronos

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack

/**
 * Lightweight procedural audio engine providing stereo-panned era clock ticks
 * (Past=left wooden tick, Present=center crisp beat, Future=right wind chime)
 * and synthesized gameplay SFX without external sound assets.
 *
 * Plays cached [ChronosSynth] PCM through a fixed pool of four static-mode
 * AudioTracks, round-robining so sounds overlap without per-sound allocation.
 */
internal class ChronosAudio {
    private val tracks = arrayOfNulls<AudioTrack>(POOL_SIZE)

    /** Full-size scratch buffers: a MODE_STATIC track always plays its whole buffer. */
    private val scratch = Array(POOL_SIZE) { ShortArray(BUFFER_FRAMES * 2) }
    private var nextTrackIndex = 0
    private var tickToggle = false

    @Synchronized
    fun playClockTick(era: Era, muted: Boolean, fast: Boolean = false) {
        if (muted) return
        val alternate: Boolean = tickToggle
        tickToggle = !tickToggle
        playPcm(ChronosSynth.clockTick(era, alternate, fast))
    }

    @Synchronized
    fun playCue(event: SoundEvent, muted: Boolean) {
        if (muted) return
        playPcm(ChronosSynth.cue(event.cue, event.era))
    }

    @Synchronized
    fun release() {
        for (i in tracks.indices) {
            val track: AudioTrack = tracks[i] ?: continue
            tracks[i] = null
            runCatching { track.stop() }
            runCatching { track.release() }
        }
        nextTrackIndex = 0
    }

    private fun playPcm(stereoPcm: ShortArray) {
        if (stereoPcm.isEmpty()) return
        val slot: Int = nextTrackIndex
        nextTrackIndex = (nextTrackIndex + 1) % POOL_SIZE
        val track: AudioTrack = obtainTrack(slot) ?: return
        // Always write a full-size, zero-padded copy: writing a shorter sound into a static buffer would
        // leave the tail of the previous, longer sound behind and play it after this one.
        val buffer: ShortArray = scratch[slot]
        buffer.fill(0)
        stereoPcm.copyInto(buffer, endIndex = minOf(stereoPcm.size, buffer.size))
        runCatching { track.stop() }
        runCatching { track.write(buffer, 0, buffer.size) }
        runCatching { track.play() }
    }

    private fun obtainTrack(slot: Int): AudioTrack? {
        val existing: AudioTrack? = tracks[slot]
        if (existing != null) return existing
        val created: AudioTrack = createTrack() ?: return null
        tracks[slot] = created
        return created
    }

    private fun createTrack(): AudioTrack? = runCatching {
        AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(ChronosSynth.SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .build(),
            )
            .setBufferSizeInBytes(BUFFER_BYTES)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
    }.getOrNull()

    private companion object {
        const val POOL_SIZE = 4
        // ~2 seconds of 24 kHz stereo, large enough for the longest cue (victory, 0.64 s).
        const val BUFFER_FRAMES: Int = ChronosSynth.SAMPLE_RATE * 2
        val BUFFER_BYTES: Int = BUFFER_FRAMES * 2 * 2
    }
}
