package com.spaceapp.triwindowchronos.content

import android.media.MediaPlayer
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Slider
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.windows.Subwindow
import com.pico.spatial.ui.design.windows.SubwindowPlacement
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.SegmentControl
import com.pico.spatial.ui.design.SegmentItem
import com.pico.spatial.ui.design.SegmentControlDefaults
import com.pico.spatial.ui.platform.LocalSpatialContainerStateManager
import com.spaceapp.triwindowchronos.ChronosSession
import com.spaceapp.triwindowchronos.Help
import com.spaceapp.triwindowchronos.Homecoming
import com.spaceapp.triwindowchronos.clue
import com.spaceapp.triwindowchronos.roomLabel
import com.spaceapp.triwindowchronos.Era
import com.spaceapp.triwindowchronos.RelayLevel
import com.spaceapp.triwindowchronos.SharedPreferencesProgressStore
import com.spaceapp.triwindowchronos.StageMode
import com.spaceapp.triwindowchronos.formatDuration
import com.spaceapp.triwindowchronos.R
import com.spaceapp.triwindowchronos.guideLine
import com.spaceapp.triwindowchronos.opening
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlin.math.roundToInt

private enum class UtilityPanel { NONE, SCALE }

private val hudInk = Color(0xF0192639) // design-style: fixed-figma-color Chronos hudInk
private val hudPaper = Color(0xFFFFF6DD) // design-style: fixed-figma-color Chronos hudPaper
private val victoryGold = Color(0xFFFFD866) // design-style: fixed-figma-color Chronos victoryGold
private val gazeHighlight = Color(0xFF7AEBFF) // design-style: fixed-figma-color Chronos gazeHighlight
private val warnOrange = Color(0xFFFFAA66) // design-style: fixed-figma-color Chronos warnOrange
private val dimText: Color @Composable get() = PicoTheme.colorScheme.labelSecondary
private val bodyText: Color @Composable get() = PicoTheme.colorScheme.labelPrimary

private fun Era.accent(): Color = when (this) {
    Era.PAST -> Color(0xFFFFBC66) // design-style: fixed-figma-color Chronos PAST
    Era.PRESENT -> Color(0xFFF7E48E) // design-style: fixed-figma-color Chronos PRESENT
    Era.FUTURE -> Color(0xFF6CE6F2) // design-style: fixed-figma-color Chronos FUTURE
}

@Composable
internal fun ChronosStageWindow(session: ChronosSession) {
    val context = LocalContext.current
    val containerState = LocalSpatialContainerStateManager.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var openPanel by remember { mutableStateOf(UtilityPanel.NONE) }

    // Restore saved progress (collected rooms, best times, current level) once
    LaunchedEffect(session) {
        session.attachStore(SharedPreferencesProgressStore(context))
    }

    DisposableEffect(session) {
        onDispose { session.audio.release() }
    }

    LaunchedEffect(session, containerState, lifecycle) {
        snapshotFlow { containerState.isSighted.value }
            .combine(lifecycle.currentStateFlow) { sighted, lifeState ->
                sighted && lifeState.isAtLeast(Lifecycle.State.STARTED)
            }
            .collect { visible -> session.setStageVisible(visible) }
    }

    val audible = !session.stagePaused && !session.audioMuted &&
        (session.stageReady || session.stageMode == StageMode.ROOM_GALLERY)
    // Keep the five individually balanced music beds underneath the mechanical cues.
    val applause = session.stageMode == StageMode.LEVEL_PLAY && session.world.won && session.world.finale
    val score = when {
        session.stageMode == StageMode.ROOM_GALLERY -> R.raw.time_house to 0.245f
        applause -> R.raw.homecoming to 0.48f
        else -> when (session.world.level) {
            RelayLevel.ORCHARD -> R.raw.season_orchard to 0.184f
            RelayLevel.SNOW -> R.raw.season_winter to 0.127f
            RelayLevel.GEAR -> R.raw.escapement to 0.130f
            RelayLevel.LIGHT -> R.raw.sunlit_glass to 0.266f
            RelayLevel.HUB -> R.raw.season_home to 0.182f
        }
    }
    val replay = if (applause) session.showId else 0
    val music = remember(context, score.first, replay) {
        runCatching {
            MediaPlayer.create(context, score.first)?.apply {
                isLooping = !applause
                setVolume(0f, 0f)
            }
        }.getOrNull()
    }
    DisposableEffect(music) {
        onDispose { music?.release() }
    }
    val finished = applause && session.homecoming == Homecoming.DONE
    LaunchedEffect(music, audible, finished) {
        val player = music ?: return@LaunchedEffect
        if (!audible || finished) {
            if (player.isPlaying) player.pause()
            return@LaunchedEffect
        }
        if (applause) player.seekTo(session.homecomingMs.toInt())
        player.setVolume(0f, 0f)
        player.start()
        for (step in 1..16) {
            delay(if (applause) 10 else 42)
            val volume = score.second * step / 16f
            player.setVolume(volume, volume)
        }
    }

    val soundEvent = session.world.lastSound
    LaunchedEffect(session.runId, soundEvent?.serial) {
        if (soundEvent != null && audible) session.audio.playCue(soundEvent, muted = false)
    }

    // Mark the jump between days with one tick, leaving space for the music.
    LaunchedEffect(session.activeEra) {
        if (session.stageReady && audible) session.audio.playClockTick(session.activeEra, muted = false)
    }

    // Feedback lines are transient: expire them so stale messages never linger over the objective
    LaunchedEffect(session.statusSerial) {
        if (session.statusBanner != null) {
            delay(if (session.statusIsWarning || session.world.won) 4_500L else 2_500L)
            session.clearStatus()
        }
    }

    LaunchedEffect(session.stageMode, session.runId, session.activeEra, session.interactionId) {
        openPanel = UtilityPanel.NONE
    }

    Box(modifier = Modifier.fillMaxSize()) {
        when (session.stageMode) {
            StageMode.LEVEL_PLAY -> UnifiedChronosViewport(
                modifier = Modifier.fillMaxSize(),
                session = session,
            )
            StageMode.ROOM_GALLERY -> RoomGalleryViewport(
                modifier = Modifier.fillMaxSize(),
                session = session,
            )
        }

        val settingsOpen = openPanel == UtilityPanel.SCALE
        val toggleSettings = {
            openPanel = if (settingsOpen) UtilityPanel.NONE else UtilityPanel.SCALE
        }
        val top = Modifier.align(Alignment.TopCenter).padding(top=50.dp)
        if (session.stageMode==StageMode.ROOM_GALLERY) {
            // The four loose houses are at hand height. Leave the whole tray clear,
            // including the two middle positions when all four are still on display.
            VignetteRibbon(session,top,settingsOpen,toggleSettings)
        } else {
            VignetteHeader(session,top,settingsOpen,toggleSettings)
            VignetteRibbon(session,Modifier.align(Alignment.BottomCenter).padding(bottom=56.dp))
        }
    }
    if (openPanel == UtilityPanel.SCALE) {
        Subwindow(placement = SubwindowPlacement.Right) {
            ScaleSubwindowContent(session) { openPanel = UtilityPanel.NONE }
        }
    }
}

private val vellum = Color(0xF7F2EEEA) // design-style: fixed-figma-color Chronos warm window
private val pineInk = Color(0xFF1F3C3B) // design-style: fixed-figma-color Chronos ink
private val mossInk = Color(0xFF42635C) // design-style: fixed-figma-color Chronos muted
private val seaGlass = Color(0xFF304B48) // design-style: fixed-figma-color Chronos picker
private val selectedGlass = Color(0xFF78918C) // design-style: fixed-figma-color Chronos picker
private val charcoal = Color(0xFF242424) // design-style: fixed-figma-color Chronos button
private val brick = Color(0xFF923A24) // design-style: fixed-figma-color Chronos warning

@Composable
private fun Action(label:String, enabled:Boolean=true, accent:Boolean=false, onClick:()->Unit) {
    Button(onClick=onClick, enabled=enabled, colors=ButtonDefaults.buttonColors(
        containerColor=if (accent) pineInk else charcoal,contentColor=hudPaper)) {
        Text(label,style=PicoTheme.typography.titleMedium,color=if (enabled) hudPaper else selectedGlass)
    }
}

/** The prototype's header has two islands. Keep the middle transparent so the roof remains reachable. */
@Composable
private fun VignetteHeader(session:ChronosSession, modifier:Modifier, settings:Boolean, toggle:()->Unit) {
    val w = session.world
    val l = w.level
    var confirm by remember(session.runId,session.stageMode,session.interactionId) { mutableStateOf(false) }
    LaunchedEffect(confirm) { if (confirm) { delay(3200); confirm=false } }
    val name = when {
        w.finale -> "终章 · ${l.title}"
        else -> "0${l.number} · ${l.title}"
    }
    Row(modifier.width(1040.dp).scale(2.11f),
        horizontalArrangement=Arrangement.SpaceBetween, verticalAlignment=Alignment.CenterVertically) {
        Row(Modifier.clip(RoundedCornerShape(28.dp)).background(vellum)
            .padding(horizontal=22.dp,vertical=10.dp),
            horizontalArrangement=Arrangement.spacedBy(16.dp),verticalAlignment=Alignment.CenterVertically) {
            Text("三时之屋",style=PicoTheme.typography.headlineMedium,color=pineInk)
            Text(name,style=PicoTheme.typography.titleMedium,color=mossInk)
            if (!w.won) Text(if (w.finale) w.robotEra.roomLabel else session.activeEra.label,
                style=PicoTheme.typography.titleMedium,color=pineInk)
        }
        Row(horizontalArrangement=Arrangement.spacedBy(11.dp),verticalAlignment=Alignment.CenterVertically) {
            when {
                session.galleryShow -> Action("回到藏馆") { session.openGallery() }
                else -> {
                    Action("拼图 ${session.collectedRooms.size}/4",accent=session.allMainRoomsCollected) { session.openGallery() }
                    if (!w.won) Action(if (session.queued==null) "撤回" else "取消下一步",session.canUndo) { session.undo() }
                    Action(if (confirm) "确认重来" else "重来",session.stageReady) {
                        if (session.canUndo && !confirm) confirm=true else session.reset()
                    }
                }
            }
            Action(if (settings) "收起" else "设置",onClick=toggle)
        }
    }
}

private val RelayLevel.tabName get() = when (this) {
    RelayLevel.ORCHARD -> "果园"
    RelayLevel.SNOW -> "初雪"
    RelayLevel.GEAR -> "齿轮"
    RelayLevel.LIGHT -> "日光"
    RelayLevel.HUB -> "终章"
}

/** One compact status line is reserved for real feedback, a requested observation or a celebration. */
@Composable
private fun VignetteRibbon(
    session:ChronosSession,
    modifier:Modifier,
    settingsOpen:Boolean=false,
    toggleSettings:()->Unit={},
) {
    val w = session.world
    val gallery = session.stageMode==StageMode.ROOM_GALLERY
    var choose by remember(session.runId,session.stageMode,session.interactionId) { mutableStateOf(false) }
    val pending = session.collectedRooms-session.assembledRooms
    val open = session.finaleShowcaseUnlocked
    val ready = session.sceneReady
    val next = session.nextRoomAfterWin()
    val hint = if (session.hintVisible && !w.clearPath && !gallery) session.hint else null
    val restored = session.collectedRooms.size
    val line = when {
        !ready -> {
            val work = session.unpackingModels?.let { (n,total) -> "取出零件  $n/$total" }
                ?: "装配小屋  ${session.preparedParts.coerceIn(0,3)+1}/4"
            val message = if (gallery) "打开藏馆" else w.level.opening
            "$message    $work"
        }
        gallery && open && session.canWatchEnding -> "四间小屋，四段回忆"
        gallery && open -> "四间小屋合拢了。轻捏中央的晶核，展开双层钟楼。"
        gallery && restored==0 -> "每过一关，就能带回一间小屋。"
        gallery && pending.isEmpty() -> "拼好了，去带回下一间小屋。"
        gallery -> session.statusBanner ?: session.hoveredLabel ?: "把小屋拖进金色空位，也可以轻捏小屋拼入。"
        w.won && w.finale -> session.homecoming.line
        w.won && session.allMainRoomsCollected && !open -> "四间小屋集齐了，去藏馆拼出你的钟楼。"
        w.won -> "${w.level.tabName} · 到家了    ${formatDuration(session.elapsedMs)}    拼图 $restored/4"
        session.dragInstruction!=null -> session.dragInstruction.orEmpty()
        session.statusIsWarning -> session.statusBanner.orEmpty()
        session.hoveredLabel!=null && session.help==Help.OFF -> session.hoveredLabel.orEmpty()
        session.help==Help.IDEA && !w.clearPath -> w.clue()
        hint!=null -> hint.label
        else -> session.statusBanner ?: session.hoveredLabel ?: when {
            w.level==RelayLevel.ORCHARD && (!session.controlsSeen || w.vault!=null) -> w.guideLine(session.controlsSeen)
            w.level==RelayLevel.SNOW && w.robotEra==Era.PAST -> w.guideLine(session.controlsSeen)
            w.level==RelayLevel.LIGHT && w.robotEra==Era.PAST -> "轻捏转镜，捏住拖动换位。"
            w.onMove -> w.guideLine(true)
            w.finale -> w.guideLine(true)
            else -> "${w.robotEra.label}  ·  ${w.guideLine(true)}"
        }
    }
    Box(modifier,contentAlignment=Alignment.Center) {
        if (!choose) Row(Modifier.scale(if (gallery) 1.91f else 2.06f)
            .widthIn(max=if (gallery) 1080.dp else 669.dp)
            .clip(RoundedCornerShape(26.dp)).background(vellum).padding(horizontal=19.dp,vertical=7.dp),
            horizontalArrangement=Arrangement.spacedBy(13.dp),verticalAlignment=Alignment.CenterVertically) {
            if (gallery) Text("时之藏馆  ${session.assembledRooms.size}/4",
                style=PicoTheme.typography.titleLarge,color=pineInk)
            Action("选关",accent=true) { choose=true }
            Text(line,modifier=Modifier.widthIn(max=371.dp),style=PicoTheme.typography.titleLarge,
                color=if (session.statusIsWarning) brick else pineInk)
            when {
                !ready -> Unit
                gallery && open -> {
                    if (session.canWatchEnding) Action("回看演出") { session.watchFromGallery() }
                    Action("进入终章",accent=true) { session.startFinale() }
                }
                gallery && pending.isNotEmpty() -> Action("拼入一间") { session.snapRoomIntoJigsaw(pending.first()) }
                gallery -> Unit
                w.won && w.finale && session.homecoming==Homecoming.DONE -> {
                    Action("再看演出") { session.replayHomecoming() }
                    if (!session.galleryShow) Action("回藏馆") { session.openGallery() }
                }
                w.won && !w.finale -> {
                    if (next!=null) Action("下一关",accent=true) { session.select(next) }
                    if (open) Action("进入终章") { session.startFinale() } else Action("去拼小屋") { session.openGallery() }
                }
                !w.won && !w.clearPath -> {
                    if (session.help==Help.IDEA) Action("收起") { session.dismissHint() }
                    Action(session.help.button) { session.toggleHint() }
                }
            }
            if (gallery) {
                Action("返回关卡") { session.returnToLevelPlay() }
                Action(if (settingsOpen) "收起" else "设置",onClick=toggleSettings)
            }
        }
        val tabs = if (open) RelayLevel.entries else RelayLevel.mainRooms
        if (choose) Row(Modifier.scale(1.93f),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            Action("收起") { choose=false }
            Box(Modifier.width(if (open) 565.dp else 480.dp),contentAlignment=Alignment.Center) {
                SegmentControl(backgroundColor=seaGlass, contentPadding=5.dp, cornerRadius=20.dp) {
                    for (l in tabs) {
                        val active = !gallery && l==w.level
                        SegmentItem(
                            title = { Text((if (l.isMainRoom) "0${l.number} " else "")+l.tabName,
                                style=PicoTheme.typography.titleMedium,
                                color=if (l in session.collectedRooms && !active) victoryGold else hudPaper) },
                            selected=active,
                            colors=SegmentControlDefaults.colors(seaGlass,hudPaper,selectedGlass,hudPaper),
                            onClick={ choose=false; session.select(l) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ScaleSubwindowContent(
    session: ChronosSession,
    onClose: () -> Unit,
) {
    var confirmRestart by remember(session.runId) { mutableStateOf(false) }
    // Destructive confirmation is local to this panel and is discarded if it loses visibility.
    var confirmAll by remember(session.runId, session.stageMode, session.stagePaused) { mutableStateOf(false) }
    LaunchedEffect(confirmRestart) {
        if (confirmRestart) {
            delay(3_000L)
            confirmRestart = false
        }
    }
    Column(
        modifier = Modifier.width(438.dp).padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (confirmAll) {
            Text("从第一关重新开始？", style = PicoTheme.typography.titleLarge, color = bodyText)
            Text(
                "将清空全部进度，包括收藏的 ${session.collectedRooms.size} 间小屋、" +
                    "已拼的 ${session.assembledRooms.size} 间、终章解锁和最佳用时。",
                style = PicoTheme.typography.bodyMedium, color = bodyText,
            )
            Text(
                "声音、舞台大小和新手引导也会恢复默认。清空后无法撤销。",
                style = PicoTheme.typography.bodyMedium, color = bodyText,
            )
            // Shift the destructive action away from the original pinch target.
            Button(onClick = {
                if (confirmAll) {
                    confirmAll = false
                    session.resetAllProgress()
                    onClose()
                }
            }) { Text("清空进度并开始") }
            Button(onClick = { confirmAll = false }, modifier = Modifier.fillMaxWidth()) { Text("取消，保留进度") }
            return@Column
        }
        Text(
            "游戏设置",
            style = PicoTheme.typography.titleLarge,
            color = bodyText,
        )

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = session::toggleAudioMuted) {
                Text(if (session.audioMuted) "开启声音" else "静音")
            }
            if (session.stageMode == StageMode.LEVEL_PLAY && !session.galleryShow) {
                Button(onClick = {
                    if (confirmRestart) session.reset() else confirmRestart = true
                }) {
                    Text(if (confirmRestart) "确认重开？" else "重开本关")
                }
            }
        }
        if (session.displayedToys > 0) {
            Button(onClick = { session.recallToys(); onClose() }) { Text("收好玩具") }
        }
        if (session.stageMode == StageMode.LEVEL_PLAY) {
            val best = session.bestTimesMs[session.world.level]
            if (best!=null) Text("本关最佳    ${formatDuration(best)}",color=bodyText)
        }
        Text(when {
            session.stageMode == StageMode.ROOM_GALLERY -> "轻捏小屋自动拼入，也可以拖到亮起的空位。"
            session.world.level == RelayLevel.HUB -> "两层都可以直接捏取。左上是家，楼上共用明天的物品。"
            session.world.level == RelayLevel.SNOW -> "轻捏水槽和桥把手。捏住水壶，在井口松手倒水。"
            session.world.level == RelayLevel.LIGHT -> "轻捏镜子转向，长捏后再捏空孔也能换位。两面镜子可以对调。"
            session.world.level == RelayLevel.GEAR -> "捏住齿轮或水壶拖动。摇轮和红色棘爪可以轻捏。"
            else -> "直接捏住物件拖动。紫箱只装一件。前排玩具也可以拿到屋外，摆在一起试试。"
        },
            style = PicoTheme.typography.bodySmall, color = dimText)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val pct = (session.stageScaleMultiplier * 100f).roundToInt()
            Text(
                "场景尺寸 $pct%",
                style = PicoTheme.typography.titleSmall,
                color = gazeHighlight,
            )
            Slider(
                value = session.stageScaleMultiplier,
                onValueChange = { session.stageScaleMultiplier = it },
                valueRange = 0.75f..1.18f,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        if (session.stageMode == StageMode.LEVEL_PLAY && session.world.level != RelayLevel.HUB) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val zPct = (session.focusZoomMultiplier * 100f).roundToInt()
                Text(
                    "聚焦放大 $zPct%",
                    style = PicoTheme.typography.titleSmall,
                    color = victoryGold,
                )
                Text(
                    "轻捏屋顶放大，再捏一次恢复。青圈是注视，金圈是选中，绿圈表示能放下。",
                    style = PicoTheme.typography.bodySmall,
                    color = dimText,
                )
                Slider(
                    value = session.focusZoomMultiplier,
                    onValueChange = { session.focusZoomMultiplier = it },
                    valueRange = 1.00f..1.52f,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Button(onClick = session::restoreStageSize) { Text("恢复尺寸") }
            Button(onClick = onClose) { Text("完成") }
        }
        Button(
            onClick = {
                confirmRestart = false
                confirmAll = true
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("完全重置") }
    }
}
