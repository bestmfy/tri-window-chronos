package com.spaceapp.triwindowchronos

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

internal enum class Homecoming(val atMs: Long, val line: String, val cue: SoundCue? = null) {
    ARRIVAL(0, "他终于到家了。"),
    YESTERDAY(950, "一颗金果，来自一棵没有长大的树。", SoundCue.BELL),
    TODAY(2550, "一场雪，既浇了树，也装满了壶。", SoundCue.KNOCK),
    TOMORROW(4150, "齿轮又转起来了，带着灯上楼。", SoundCue.GROW),
    HOME(6350, "一束冬阳，点亮了四扇窗。", SoundCue.BELL),
    THANKS(8250, "谢谢你，替我点亮了回家的灯。", SoundCue.STAGE_COMPLETE),
    DONE(12200, "明日发条  ·  三时之屋"),
}

/** A short prologue in the actual orchard, independent of the player's board. */
internal enum class Opening(val atMs:Long, val day:Era?, val line:String, val cue:SoundCue? = null) {
    DAYS(0,null,"同一间小屋，从左到右是昨天、今天和明天。"),
    SEED(2_250,Era.PAST,"昨天，种下一株树苗。",SoundCue.INTERACT),
    TREE(3_780,Era.PRESENT,"今天，它长成了树。",SoundCue.GROW),
    FRUIT(5_130,Era.FUTURE,"明天，树上结出金果。",SoundCue.BELL),
    STORE(6_880,Era.FUTURE,"捏住金果，拖进紫色保管箱。",SoundCue.INTERACT),
    KEEP(9_260,null,"过去变了，未来也会变。箱里的金果会留下。",SoundCue.TRANSFER),
    RETURN(12_250,Era.PAST,"从箱里取出，就能把金果带回昨天。",SoundCue.INTERACT),
    READY(14_930,null,"轮到你了。帮发条小人从昨天走到明天。",SoundCue.BELL);

    companion object {
        const val END_MS = 16_700L
        fun at(ms:Long) = entries.last { ms >= it.atMs }
    }
}

internal enum class Help(val button: String) {
    OFF("提示"), IDEA("看这一步"), STEP("结束提示"),
}

enum class StageMode { LEVEL_PLAY, ROOM_GALLERY }
internal enum class UtilityPanel { NONE, SETTINGS, RESTART, RESET_ALL, LEVELS }

internal fun Set<RelayLevel>.completesMansion(): Boolean = containsAll(RelayLevel.mainRooms)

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

    private val history = ArrayDeque<RelayWorld>()
    var queued by mutableStateOf<RelayCommand?>(null)
        private set
    private var undoCount by mutableIntStateOf(0)
    val canUndo get() = stageReady && opening==null && !world.won && (queued != null || undoCount > 0)
    var showId by mutableIntStateOf(0)
        private set

    var stageMode by mutableStateOf(StageMode.LEVEL_PLAY)
        private set

    var world by mutableStateOf(engine.start(RelayLevel.ORCHARD))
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
        get() = collectedRooms.completesMansion()

    /** The hidden finale opens once all four rooms are assembled in the gallery. */
    val finaleShowcaseUnlocked: Boolean
        get() = assembledRooms.completesMansion()

    /** Four real construction milestones. The gallery fits four pieces. A level builds
     * three eras and then installs its foreground mechanisms. Neither advances play time. */
    var preparedParts by mutableIntStateOf(0)
    var unpackingModels by mutableStateOf<Pair<Int, Int>?>(null)
    val sceneReady: Boolean get() =
        if (stageMode == StageMode.ROOM_GALLERY) preparedParts == RelayLevel.mainRooms.size else stageReady

    var loadedLevel by mutableStateOf<RelayLevel?>(null)
    val stageReady: Boolean get() = stageMode == StageMode.LEVEL_PLAY && loadedLevel == world.level

    var stagePaused by mutableStateOf(true)
        private set
    var panel by mutableStateOf(UtilityPanel.NONE)
        private set
    val inputPaused get() = stagePaused || panel != UtilityPanel.NONE

    /** The dialog owns the entire gesture, including the release over a room underneath it. */
    fun showPanel(value: UtilityPanel) {
        panel = value
        hoveredLabel = null
        dragInstruction = null
    }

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

    private companion object {
        const val DEFAULT_STAGE_SCALE = 1.18f
        const val DEFAULT_FOCUS_ZOOM = 1.0f
    }

    var stageScaleMultiplier by mutableFloatStateOf(DEFAULT_STAGE_SCALE)
    var focusZoomMultiplier by mutableFloatStateOf(DEFAULT_FOCUS_ZOOM)

    fun restoreStageSize() {
        stageScaleMultiplier = DEFAULT_STAGE_SCALE
        focusZoomMultiplier = DEFAULT_FOCUS_ZOOM
    }

    var help by mutableStateOf(Help.OFF)
        private set
    var guideVisible by mutableStateOf(true)
        private set
    val hintVisible get() = guideVisible && help == Help.STEP

    fun setGuideExpanded(expanded: Boolean) {
        if (guideVisible == expanded) return
        guideVisible = expanded
        dismissHint()
        clearStatus()
        persist()
    }

    var displayedToys by mutableIntStateOf(0)
    var recallId by mutableIntStateOf(0)
        private set

    fun recallToys() {
        recallId++
        displayedToys = 0
        dragInstruction = null
    }

    fun feedback(message: String, warning: Boolean = false) {
        statusBanner = message
        statusIsWarning = warning
        statusSerial++
    }

    /** The next step worth trying (null = nothing to do but watch the robot). */
    private var lastBoard: RelayWorld? = null
    private var suggestion: RelayHint? = null
    val hint: RelayHint?
        get() {
            if (world !== lastBoard) {
                lastBoard = world
                suggestion = engine.hint(world)
            }
            return suggestion
        }

    // Watching a demonstration must not count as a real transfer or write an undo step.
    var opening by mutableStateOf<Opening?>(null)
        private set
    var openingMs = 0L
        private set
    private var openingSeen = false

    fun replayOpening() {
        if (!stageReady || world.level != RelayLevel.ORCHARD || opening!=null) return
        showPanel(UtilityPanel.NONE)
        openingMs = 0L
        opening = Opening.DAYS
    }

    fun finishOpening() {
        if (opening==null) return
        opening = null
        openingMs = 0L
        if (!openingSeen) {
            openingSeen = true
            persist()
        }
    }

    private fun tickOpening(delta:Long) {
        openingMs += delta
        if (openingMs >= Opening.END_MS) return finishOpening()
        val next = Opening.at(openingMs)
        // A replay should return to the current board, even if the player already won it.
        if (next==Opening.READY && (openingSeen || controlsSeen || world.won)) return finishOpening()
        if (next!=opening) {
            opening = next
            next.cue?.let { playEffect(it,next.day ?: Era.PRESENT) }
        }
    }

    /** Play time of the current run (ms); excludes paused / gallery time. */
    var elapsedMs by mutableLongStateOf(0L)
        private set

    /** Best clear time per level (time trial). */
    var bestTimesMs by mutableStateOf<Map<RelayLevel, Long>>(emptyMap())
        private set

    private var store: ProgressStore? = null

    fun setFocus(era: Era?) {
        if (world.finale) return
        focusEra(era ?: world.robotEra)
        focusZoomMultiplier = if (era == null) DEFAULT_FOCUS_ZOOM else 1.26f
    }

    fun focusEra(era: Era) {
        if (activeEra != era) {
            activeEra = era
            hoveredLabel = null
        }
    }

    fun nextRoomAfterWin(): RelayLevel? {
        if (world.finale) return null
        val rooms = RelayLevel.mainRooms
        // An old save with a finished clockhouse should still be playable in order.
        if (finaleShowcaseUnlocked) return rooms.getOrNull(world.level.ordinal + 1)
        return rooms.firstOrNull { it.number > world.level.number && it !in collectedRooms }
            ?: rooms.firstOrNull { it !in collectedRooms }
    }

    // The room is already saved on arrival. Give the model time to rise before offering the next stop.
    private var rewardLanded by mutableStateOf(false)
    val rewardReady get() = stageReady && world.won && !world.finale && rewardLanded

    fun continueAfterWin() {
        if (!rewardReady || inputPaused) return
        val next = nextRoomAfterWin()
        if (next == null && !finaleShowcaseUnlocked) {
            openGallery()
            return
        }
        select(next ?: RelayLevel.HUB)
        if (world.won) reset()
    }

    fun openGallery() {
        if (stageMode == StageMode.ROOM_GALLERY) return
        endGalleryShow()
        preparedParts = 0
        unpackingModels = null
        // The gallery pauses this run. A previously acknowledged command stays queued.
        recallToys()
        clearStatus()
        loadedLevel = null
        dragInstruction = null
        stageMode = StageMode.ROOM_GALLERY
        hoveredLabel = null
    }

    fun returnToLevelPlay() {
        if (stageMode == StageMode.LEVEL_PLAY) return
        preparedParts = 0
        unpackingModels = null
        clearStatus()
        stageMode = StageMode.LEVEL_PLAY
        hoveredLabel = null
    }

    fun snapRoomIntoJigsaw(level: RelayLevel): Boolean {
        if (!level.isMainRoom || level !in collectedRooms || level in assembledRooms) return false
        val nextAssembled = assembledRooms + level
        assembledRooms = nextAssembled
        persist()
        val nowComplete = nextAssembled.completesMansion()
        audio.playCue(
            SoundEvent(if (nowComplete) SoundCue.VICTORY else SoundCue.STAGE_COMPLETE, Era.PRESENT, runId + nextAssembled.size),
            audioMuted,
        )
        statusIsWarning = false
        statusBanner = if (nowComplete) {
            "四间屋子拼好，钟楼启动！终极试炼《把冬天带回家》已解锁。"
        } else {
            "已拼入「${level.title}」(${nextAssembled.size}/4)，继续拼合其余收藏房间！"
        }
        statusSerial++
        return true
    }

    // No independent timer: the same sight/lifecycle gate controls both the show and the walk.
    var homecoming by mutableStateOf(Homecoming.ARRIVAL)
        private set
    var homecomingMs = 0L
        private set(value) {
            field = value
            // Recompose only when the miniature settles, not on every animation frame.
            if (rewardLanded != (value >= 950L)) rewardLanded = value >= 950L
        }
    private var effectSerial = 0

    fun playEffect(cue: SoundCue, era: Era = activeEra) {
        if (!stagePaused) audio.playCue(SoundEvent(cue, era, ++effectSerial), audioMuted)
    }

    fun replayHomecoming() {
        if (!world.won || world.level != RelayLevel.HUB) return
        homecomingMs = 0L
        homecoming = Homecoming.ARRIVAL
        showId++
        playEffect(SoundCue.VICTORY, Era.FUTURE)
    }

    private fun tickHomecoming(delta: Long) {
        homecomingMs = (homecomingMs + delta).coerceAtMost(Homecoming.DONE.atMs)
        val beat = Homecoming.entries.last { it.atMs <= homecomingMs }
        if (beat == homecoming) return
        homecoming = beat
        beat.cue?.let {
            playEffect(it, when (beat) {
                Homecoming.YESTERDAY -> Era.PAST
                Homecoming.TOMORROW -> Era.FUTURE
                else -> Era.PRESENT
            })
        }
    }

    fun setStageVisible(visible: Boolean) {
        stagePaused = !visible
        if (!visible) audio.release()
    }

    fun toggleAudioMuted() {
        audioMuted = !audioMuted
        if (audioMuted) audio.release()
        persist()
    }

    fun dismissHint() {
        help = Help.OFF
    }

    fun toggleHint() {
        if (!guideVisible) return
        dragInstruction = null
        clearStatus()
        help = when (help) {
            Help.OFF -> Help.IDEA
            Help.IDEA -> Help.STEP
            Help.STEP -> Help.OFF
        }
    }

    fun clearStatus() {
        statusBanner = null
        statusIsWarning = false
    }

    fun tick(deltaMs: Long) {
        if (inputPaused || !stageReady) return
        val delta = deltaMs.coerceIn(0L, 64L)
        if (opening!=null) return tickOpening(delta)
        if (world.won) {
            if (world.level == RelayLevel.HUB) tickHomecoming(delta)
            else homecomingMs = (homecomingMs + delta).coerceAtMost(3_600L)
            return
        }
        elapsedMs += delta
        val from = world.robotEra
        world = engine.advance(world, delta)
        if (world.won) {
            queued = null
            onLevelWon()
        } else if (from != world.robotEra) {
            val next = queued
            queued = null
            help = Help.OFF
            if (next != null) execute(next)
            else if (dragInstruction == null && focusZoomMultiplier == DEFAULT_FOCUS_ZOOM) focusEra(world.robotEra)
        }
    }

    private fun onLevelWon() {
        val level = world.level
        showId++
        homecomingMs = 0L
        dragInstruction = null
        hoveredLabel = null
        if (level.isMainRoom && level !in collectedRooms) collectedRooms = collectedRooms + level
        val time = elapsedMs
        val previousBest = bestTimesMs[level]
        val isRecord = previousBest == null || time < previousBest
        if (isRecord) bestTimesMs = bestTimesMs + (level to time)
        persist()
        help = Help.OFF
        statusIsWarning = false
        statusBanner = buildString {
            append(
                when {
                    level == RelayLevel.HUB -> "发条小人回家了。"
                    allMainRoomsCollected -> "已集齐全部 4 间微缩房间！"
                    else -> "已收藏房间「${level.title}」(${collectedRooms.size}/4)！"
                },
            )
            append(" 用时 ${formatDuration(time)}")
            if (isRecord) append("（新纪录！）") else append("（最佳 ${formatDuration(previousBest!!)}）")
        }
        statusSerial++
    }

    /** Same validation for the preview and release, including a lift that has yet to dock. */
    fun preview(command: RelayCommand): RelayResult {
        if (!world.onMove) return engine.execute(world, command)
        if (world.robotEra == Era.FUTURE || queued != null) {
            val wait = if (queued == null) "小人就要到家了。" else "已记下一步，轻捏撤回可以取消。"
            return RelayResult(world, false, wait)
        }
        return engine.execute(engine.advance(world, 10_000), command).copy(world = world)
    }

    fun execute(command: RelayCommand): RelayResult {
        if (opening!=null) return RelayResult(world,false)
        if (world.onMove) {
            val preview = preview(command)
            if (preview.accepted) {
                queued = command
                help = Help.OFF
                feedback("小人到岸后执行，轻捏撤回可以取消。")
            } else preview.message?.let { feedback(it, true) }
            return preview.copy(world = world)
        }
        val result = engine.execute(world, command)
        if (result.accepted) {
            if (history.size == 96) history.removeFirst()
            history.addLast(world)
            undoCount = history.size
        }
        world = result.world
        if (result.accepted) {
            help = Help.OFF
            if (!controlsSeen && command.stores) {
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

    fun undo() {
        if (!canUndo) return
        if (queued != null) {
            queued = null
            feedback("已取消下一步。")
            return
        }
        // A checkpoint predates the change and any walking it caused. Never mutate collected rewards.
        world = history.removeLast().copy(lastSound = null)
        undoCount = history.size
        help = Help.OFF
        dragInstruction = null
        hoveredLabel = null
        focusEra(world.robotEra)
        runId++
        playEffect(SoundCue.INTERACT)
        feedback("已撤回上一步。")
    }

    private data class Visit(
        val board: RelayWorld, val time: Long, val active: Era, val undo: List<RelayWorld>,
        val queue: RelayCommand?, val beat: Homecoming, val animation: Long,
    )
    // Switching rooms freezes the whole run, including one queued move or an unfinished show.
    private val visits = mutableMapOf<RelayLevel, Visit>()
    private var beforeShow by mutableStateOf<Visit?>(null)
    val galleryShow get() = beforeShow != null
    val canWatchEnding get() = finaleShowcaseUnlocked && RelayLevel.HUB in bestTimesMs

    fun hasRun(level: RelayLevel): Boolean =
        if (world.level == level) !world.won && (elapsedMs > 0 || canUndo)
        else visits[level]?.let { !it.board.won && (it.time > 0 || it.undo.isNotEmpty()) } == true

    private fun snapshot() = Visit(world,elapsedMs,activeEra,history.toList(),queued,homecoming,homecomingMs)

    private fun resume(visit: Visit) {
        world = visit.board.copy(lastSound=null)
        activeEra = visit.active
        elapsedMs = visit.time
        history.clear()
        history.addAll(visit.undo)
        undoCount = history.size
        queued = visit.queue
        homecoming = visit.beat
        homecomingMs = visit.animation
    }

    /**
     * A record is already durable proof of completion in this edition. Construct a reachable
     * end pose after relaunch without dispatching moves, scoring or replacing the current run.
     */
    private fun endingPose():RelayWorld {
        val last = if (world.finale) world else visits[RelayLevel.HUB]?.board
        if (last?.won==true) return last.copy(lastSound=null)
        var pose = engine.start(RelayLevel.HUB)
        repeat(40) {
            if (pose.won) return pose.copy(lastSound=null)
            pose = if (pose.clearPath) engine.advance(pose,10_000)
            else engine.execute(pose,checkNotNull(engine.hint(pose)).command).world
        }
        error("Ending pose inaccessible")
    }

    fun watchFromGallery(): Boolean {
        if (stageMode!=StageMode.ROOM_GALLERY || !canWatchEnding) return false
        val pose = endingPose()
        beforeShow = snapshot()
        returnToLevelPlay()
        resume(Visit(pose,bestTimesMs.getValue(RelayLevel.HUB),Era.FUTURE,emptyList(),null,Homecoming.ARRIVAL,0))
        help = Help.OFF
        showId++
        runId++
        return true
    }

    private fun endGalleryShow() {
        val prior = beforeShow ?: return
        beforeShow = null
        resume(prior)
        if (loadedLevel!=world.level) loadedLevel = null
        runId++
    }

    fun select(level: RelayLevel) {
        if (panel == UtilityPanel.LEVELS) showPanel(UtilityPanel.NONE)
        if (level == RelayLevel.HUB && !finaleShowcaseUnlocked) return
        endGalleryShow()
        if (level == world.level) {
            returnToLevelPlay()
            return
        }
        visits[world.level] = snapshot()
        val paused = visits.remove(level)
        reset(level)
        if (paused != null) {
            resume(paused)
            if (!world.won) feedback("接着上次的进度，小人在${world.location(world.robotEra)}。")
        }
    }

    fun reset(level: RelayLevel = world.level) {
        if (level == RelayLevel.HUB && !finaleShowcaseUnlocked) return
        endGalleryShow()
        visits.remove(level)
        opening = null
        openingMs = 0L
        showPanel(UtilityPanel.NONE)
        focusZoomMultiplier = DEFAULT_FOCUS_ZOOM
        history.clear()
        undoCount = 0
        queued = null
        homecoming = Homecoming.ARRIVAL
        homecomingMs = 0L
        recallToys()
        if (level != world.level || stageMode != StageMode.LEVEL_PLAY) {
            loadedLevel = null
            preparedParts = 0
            unpackingModels = null
        }
        world = engine.start(level)
        activeEra = Era.PAST
        dragInstruction = null
        hoveredLabel = null
        statusBanner = null
        statusIsWarning = false
        statusSerial++
        stageMode = StageMode.LEVEL_PLAY
        elapsedMs = 0L
        help = Help.OFF
        runId++
        persist()
    }

    fun restartRoom() {
        if (!stageReady || galleryShow) return
        reset()
        feedback("本关已重开，小人回到了${world.location(Era.PAST)}。")
    }

    /** Enters the hidden finale (only after all four rooms are assembled in the gallery). */
    fun startFinale(): Boolean {
        if (!finaleShowcaseUnlocked) return false
        val fromGallery = stageMode==StageMode.ROOM_GALLERY
        select(RelayLevel.HUB)
        if (fromGallery && world.won && homecoming==Homecoming.DONE) reset()
        return true
    }

    /** Has the player already used the vault? */
    var controlsSeen by mutableStateOf(false)
        private set

    /** Restores saved progress once (first composition); later saves happen automatically. */
    fun attachStore(store: ProgressStore) {
        if (this.store != null) return
        this.store = store
        applyProgress(store.load())
    }

    /** Confirmed in settings. Save one fresh snapshot, exactly as on first launch. */
    fun resetAllProgress() {
        restoreStageSize()
        applyProgress(ProgressSnapshot())
    }

    private fun applyProgress(saved: ProgressSnapshot) {
        beforeShow = null
        visits.clear()
        collectedRooms = saved.collected
        assembledRooms = saved.assembled.intersect(collectedRooms).intersect(RelayLevel.mainRooms.toSet())
        bestTimesMs = saved.bestTimesMs
        audioMuted = saved.audioMuted
        controlsSeen = saved.controlsSeen
        guideVisible = saved.guideVisible
        openingSeen = saved.openingSeen
        reset(if (saved.currentLevel == RelayLevel.HUB && !finaleShowcaseUnlocked) RelayLevel.ORCHARD else saved.currentLevel)
        if (allMainRoomsCollected && !finaleShowcaseUnlocked) openGallery()
        if (!openingSeen && !controlsSeen && world.level==RelayLevel.ORCHARD &&
            collectedRooms.isEmpty() && bestTimesMs.isEmpty()) opening = Opening.DAYS
    }

    private fun persist() {
        store?.save(
            ProgressSnapshot(
                collected = collectedRooms,
                assembled = assembledRooms,
                currentLevel = beforeShow?.board?.level ?: world.level,
                audioMuted = audioMuted,
                bestTimesMs = bestTimesMs,
                controlsSeen = controlsSeen,
                guideVisible = guideVisible,
                openingSeen = openingSeen,
            ),
        )
    }
}
