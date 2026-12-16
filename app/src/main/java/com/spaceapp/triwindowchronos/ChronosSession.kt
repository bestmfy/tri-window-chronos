package com.spaceapp.triwindowchronos

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

enum class StageMode { LEVEL_PLAY, ROOM_GALLERY }

/** `mm:ss` for a run time in milliseconds. */
internal fun formatDuration(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val minutes = totalSec / 60L
    val seconds = totalSec % 60L
    return "${if (minutes < 10) "0" else ""}$minutes:${if (seconds < 10) "0" else ""}$seconds"
}

/**
 * Owns the active puzzle run, the day the player is looking into, unified command dispatch (via
 * [RelayEngine.execute]), the 4-room Collection & 2x2 Mansion Jigsaw Gallery, run timing and persisted progress.
 */
internal class ChronosSession {
    private val engine = RelayEngine()
    val audio = ChronosAudio()

    var stageMode by mutableStateOf(StageMode.LEVEL_PLAY)
        private set

    var world by mutableStateOf(engine.start(RelayLevel.BRIDGE))
        private set
    var runId by mutableIntStateOf(0)
        private set

    /** The day whose room the player is looking into and acting in. */
    var activeEra by mutableStateOf(Era.PAST)
        private set

    var collectedRooms by mutableStateOf<Set<RelayLevel>>(emptySet())
        private set

    var assembledRooms by mutableStateOf<Set<RelayLevel>>(emptySet())
        private set

    val allMainRoomsCollected: Boolean
        get() = collectedRooms.containsAll(RelayLevel.mainRooms)

    /** The hidden finale opens once all four rooms are assembled in the gallery. */
    val finaleShowcaseUnlocked: Boolean
        get() = assembledRooms.containsAll(RelayLevel.mainRooms)

    var loadedLevel by mutableStateOf<RelayLevel?>(null)
    val stageReady: Boolean get() = stageMode == StageMode.LEVEL_PLAY && loadedLevel == world.level

    var stagePaused by mutableStateOf(true)
        private set
    var audioMuted by mutableStateOf(false)
        private set
    var hoveredLabel by mutableStateOf<String?>(null)
    var dragInstruction by mutableStateOf<String?>(null)

    /** Latest feedback line for the HUD (null = show nothing extra). */
    var statusBanner by mutableStateOf<String?>(null)
        private set
    var statusIsWarning by mutableStateOf(false)
        private set
    var statusSerial by mutableIntStateOf(0)
        private set

    var stageScaleMultiplier by mutableFloatStateOf(1.18f)
    var focusZoomMultiplier by mutableFloatStateOf(1.55f)

    /** The 「提示」 button: shows the single next step (text + guide rings). Off by default. */
    var hintVisible by mutableStateOf(false)
        private set

    /** The next step worth trying (null = nothing to do but watch the robot / wait for the ice). */
    val hint: RelayHint?
        get() = engine.hint(world)

    /** Play time of the current run (ms); excludes paused / gallery time. */
    var elapsedMs by mutableLongStateOf(0L)
        private set

    /** Best clear time per level (time trial). */
    var bestTimesMs by mutableStateOf<Map<RelayLevel, Long>>(emptyMap())
        private set

    private var store: ProgressStore? = null

    fun focusEra(era: Era) {
        if (activeEra != era) {
            activeEra = era
            hoveredLabel = null
        }
    }

    fun openGallery() {
        clearStatus()
        loadedLevel = null
        stageMode = StageMode.ROOM_GALLERY
        hoveredLabel = null
    }

    fun returnToLevelPlay() {
        clearStatus()
        stageMode = StageMode.LEVEL_PLAY
        hoveredLabel = null
    }

    fun snapRoomIntoJigsaw(level: RelayLevel): Boolean {
        if (!level.isMainRoom || level !in collectedRooms || level in assembledRooms) return false
        val nextAssembled = assembledRooms + level
        assembledRooms = nextAssembled
        persist()
        val nowComplete = nextAssembled.containsAll(RelayLevel.mainRooms)
        audio.playCue(
            SoundEvent(if (nowComplete) SoundCue.VICTORY else SoundCue.STAGE_COMPLETE, Era.PRESENT, runId + nextAssembled.size),
            audioMuted,
        )
        statusIsWarning = false
        statusBanner = if (nowComplete) {
            "四间时之屋拼图合拢，时之晶核点亮！隐藏终章《时之枢纽》已解锁。"
        } else {
            "已拼入「${level.title}」(${nextAssembled.size}/4)，继续拼合其余收藏房间！"
        }
        statusSerial++
        return true
    }

    fun setStageVisible(visible: Boolean) {
        stagePaused = !visible
    }

    fun toggleAudioMuted() {
        audioMuted = !audioMuted
        persist()
    }

    fun toggleHint() {
        hintVisible = !hintVisible
    }

    fun clearStatus() {
        statusBanner = null
        statusIsWarning = false
    }

    fun tick(deltaMs: Long) {
        if (stagePaused || !stageReady) return
        val delta = deltaMs.coerceIn(0L, 64L)
        if (!world.won) elapsedMs += delta
        val beforeWon = world.won
        world = engine.advance(world, activeEra, delta)
        if (!beforeWon && world.won) onLevelWon()
    }

    private fun onLevelWon() {
        val level = world.level
        if (level.isMainRoom && level !in collectedRooms) collectedRooms = collectedRooms + level
        val time = elapsedMs
        val previousBest = bestTimesMs[level]
        val isRecord = previousBest == null || time < previousBest
        if (isRecord) bestTimesMs = bestTimesMs + (level to time)
        persist()
        hintVisible = false
        statusIsWarning = false
        statusBanner = buildString {
            append(
                when {
                    level == RelayLevel.HUB -> "终章《${level.title}》通关！发条小人走出了三间屋子。"
                    allMainRoomsCollected -> "已集齐全部 4 间微缩房间！"
                    else -> "已收藏房间「${level.title}」(${collectedRooms.size}/4)！"
                },
            )
            append(" 用时 ${formatDuration(time)}")
            if (isRecord) append("（新纪录！）") else append("（最佳 ${formatDuration(previousBest!!)}）")
        }
        statusSerial++
    }

    fun execute(command: RelayCommand): RelayResult {
        val result = engine.execute(world, command)
        world = result.world
        if (result.accepted) {
            hintVisible = false
            if (!controlsSeen && world.level == RelayLevel.BRIDGE && world.isDayOpen(Era.PAST)) {
                controlsSeen = true
                persist()
            }
        }
        hoveredLabel = null
        statusBanner = result.message
        statusIsWarning = !result.accepted && result.message != null
        if (result.message != null) statusSerial++
        return result
    }

    fun reset(level: RelayLevel = world.level) {
        world = engine.start(level)
        activeEra = Era.PAST
        dragInstruction = null
        hoveredLabel = null
        statusBanner = null
        statusIsWarning = false
        statusSerial++
        stageMode = StageMode.LEVEL_PLAY
        elapsedMs = 0L
        hintVisible = false
        runId++
        persist()
    }

    /** Enters the hidden finale (only after all four rooms are assembled in the gallery). */
    fun startFinale(): Boolean {
        if (!finaleShowcaseUnlocked) return false
        reset(RelayLevel.HUB)
        return true
    }

    /** Has the player crossed the opening bridge? */
    var controlsSeen by mutableStateOf(false)
        private set

    /** Restores saved progress once (first composition); later saves happen automatically. */
    fun attachStore(store: ProgressStore) {
        if (this.store != null) return
        this.store = store
        val saved = store.load()
        collectedRooms = saved.collected
        assembledRooms = saved.assembled
        bestTimesMs = saved.bestTimesMs
        audioMuted = saved.audioMuted
        controlsSeen = saved.controlsSeen
        reset(saved.currentLevel)
    }

    private fun persist() {
        store?.save(
            ProgressSnapshot(
                collected = collectedRooms,
                assembled = assembledRooms,
                currentLevel = world.level,
                audioMuted = audioMuted,
                bestTimesMs = bestTimesMs,
                controlsSeen = controlsSeen,
            ),
        )
    }
}
