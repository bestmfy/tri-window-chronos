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
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Slider
import com.pico.spatial.ui.design.Text
import com.spaceapp.triwindowchronos.UtilityPanel
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.SegmentControl
import com.pico.spatial.ui.design.SegmentItem
import com.pico.spatial.ui.design.SegmentControlDefaults
import com.pico.spatial.ui.foundation.geometry.NormalizedPoint3D
import com.pico.spatial.ui.foundation.geometry.Rotation3D
import com.pico.spatial.ui.foundation.geometry.RotationAxis3D
import com.pico.spatial.ui.foundation.window.Augment
import com.pico.spatial.ui.foundation.window.AugmentContentAlignment
import com.pico.spatial.ui.platform.LocalSpatialContainerStateManager
import com.spaceapp.triwindowchronos.ChronosSession
import com.spaceapp.triwindowchronos.Help
import com.spaceapp.triwindowchronos.Homecoming
import com.spaceapp.triwindowchronos.Opening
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

private val hudPaper = Color(0xFFFFF6DD) // design-style: fixed-figma-color Chronos hudPaper
private val victoryGold = Color(0xFFFFD866) // design-style: fixed-figma-color Chronos victoryGold
@Composable
internal fun ChronosStageWindow(session: ChronosSession, bounds: Modifier) {
    val context = LocalContext.current
    val containerState = LocalSpatialContainerStateManager.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle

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
    val playing = audible && !finished && !(applause && session.inputPaused)
    LaunchedEffect(music, playing) {
        val player = music ?: return@LaunchedEffect
        if (!playing) {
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
    LaunchedEffect(session.statusSerial, session.sceneReady, session.inputPaused) {
        if (session.statusBanner != null && session.sceneReady && !session.inputPaused) {
            delay(if (session.statusIsWarning || session.world.won) 4_500L else 2_500L)
            session.clearStatus()
        }
    }

    Box(modifier = bounds.fillMaxSize()) {
        val chooser = session.panel == UtilityPanel.LEVELS
        val sideCard = !chooser && session.panel != UtilityPanel.NONE
        // Never change the volume's measured bounds when opening a companion window.
        val viewport = Modifier.fillMaxSize()
        when (session.stageMode) {
            StageMode.LEVEL_PLAY -> UnifiedChronosViewport(
                modifier = viewport,
                session = session,
            )
            StageMode.ROOM_GALLERY -> RoomGalleryViewport(
                modifier = viewport,
                session = session,
            )
        }

        val top = Modifier.align(Alignment.TopCenter).padding(top=58.dp)
        val prologue = session.opening
        if (prologue!=null) {
            if (session.stageReady) {
                OpeningHeader(prologue,top,session::finishOpening)
                Box(Modifier.align(Alignment.BottomCenter).padding(bottom=58.dp)) {
                    Text(prologue.line,style=PicoTheme.typography.titleLarge,color=pineInk,
                        modifier=Modifier.scale(2.22f).clip(RoundedCornerShape(28.dp)).background(vellum)
                            .padding(horizontal=24.dp,vertical=15.dp))
                }
            } else {
                VignetteRibbon(session,Modifier.align(Alignment.BottomCenter).padding(bottom=56.dp))
            }
        } else if (chooser) {
            LevelChooser(session,top)
        } else if (sideCard) {
            UtilityWindow(session)
        } else if (session.stageMode == StageMode.ROOM_GALLERY) {
            VignetteRibbon(session,top)
        } else if (session.world.won && !session.world.finale && session.stageReady) {
            RoomReward(session, top)
        } else {
            VignetteHeader(session,top)
            if (session.guideVisible || session.world.won || !session.stageReady) {
                if (session.world.finale) {
                    // Keep the ribbon in front of the plinth, with space below it for wrapped clues.
                    Augment(
                        anchor = NormalizedPoint3D(.5f,.827f,.66f),
                        alignment = AugmentContentAlignment.TopCenter,
                        enableMaterialBackground = false,
                        cornerRadius = 48.dp,
                    ) { VignetteRibbon(session,Modifier) }
                } else {
                    VignetteRibbon(session,Modifier.align(Alignment.BottomCenter).padding(bottom=56.dp))
                }
            }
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

@Composable
private fun OpeningHeader(beat:Opening,modifier:Modifier,skip:()->Unit) {
    Row(modifier.scale(2.08f).clip(RoundedCornerShape(30.dp)).background(vellum)
        .padding(horizontal=14.dp,vertical=7.dp),
        horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.CenterVertically) {
        Text(if (beat==Opening.READY) "果园" else "开场演示",style=PicoTheme.typography.headlineMedium,color=pineInk)
        for (day in Era.entries) {
            val here = beat.day==day
            Text(day.label,style=PicoTheme.typography.titleLarge,color=if (here) victoryGold else mossInk,
                modifier=Modifier.clip(RoundedCornerShape(22.dp)).background(if (here) pineInk else vellum)
                    .padding(horizontal=13.dp,vertical=7.dp))
        }
        Action(if (beat==Opening.READY) "开始" else "跳过",accent=true,onClick=skip)
    }
}

/** Separate the title from the actions. Only a labelled control can change magnification. */
@Composable
private fun VignetteHeader(session:ChronosSession, modifier:Modifier) {
    val w = session.world
    val l = w.level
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
            if (!w.won) Text(if (w.finale) w.robotEra.roomLabel else "小人 · ${w.robotEra.label}",
                style=PicoTheme.typography.titleMedium,color=pineInk)
        }
        Row(horizontalArrangement=Arrangement.spacedBy(11.dp),verticalAlignment=Alignment.CenterVertically) {
            when {
                session.galleryShow -> Action("回到藏馆") { session.openGallery() }
                else -> {
                    if (!w.won) {
                        if (!session.guideVisible) Action("展开提示") { session.setGuideExpanded(true) }
                        Action("选关") { session.showPanel(UtilityPanel.LEVELS) }
                    }
                    Action("拼图 ${session.collectedRooms.size}/4",accent=session.allMainRoomsCollected) { session.openGallery() }
                    if (!w.won) Action(if (session.queued==null) "撤回" else "取消下一步",session.canUndo) { session.undo() }
                    Action("重来",session.stageReady) { session.showPanel(UtilityPanel.RESTART) }
                }
            }
            if (!w.finale && session.focusZoomMultiplier > 1.01f) {
                Action("看全景",accent=true) { session.setFocus(null) }
            }
            Action("设置") { session.showPanel(UtilityPanel.SETTINGS) }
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

@Composable
private fun RoomReward(session: ChronosSession, modifier: Modifier) {
    val next = session.nextRoomAfterWin()
    val count = session.collectedRooms.size
    val action = when {
        next != null -> "下一关 · ${next.tabName}"
        session.finaleShowcaseUnlocked -> "进入终章"
        else -> "拼出双层钟楼"
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        Row(Modifier.scale(2.12f).clip(RoundedCornerShape(30.dp)).background(vellum)
            .padding(horizontal=22.dp,vertical=10.dp),
            horizontalArrangement=Arrangement.spacedBy(18.dp), verticalAlignment=Alignment.CenterVertically) {
            Column {
                Text("已收藏 · ${session.world.level.tabName}小屋", style=PicoTheme.typography.headlineMedium, color=pineInk)
                Text("小屋 $count/4    用时 ${formatDuration(session.elapsedMs)}", style=PicoTheme.typography.titleMedium, color=mossInk)
            }
            if (session.rewardReady) {
                Button(onClick={ session.continueAfterWin() },
                    colors=ButtonDefaults.buttonColors(containerColor=pineInk, contentColor=victoryGold)) {
                    Text(action, style=PicoTheme.typography.titleLarge)
                }
            } else {
                Text("小屋入藏中…", style=PicoTheme.typography.titleLarge, color=mossInk)
            }
            if (next != null) Action("看收藏") { session.openGallery() }
            Action("重来") { session.showPanel(UtilityPanel.RESTART) }
            Action("选关") { session.showPanel(UtilityPanel.LEVELS) }
        }
    }
}

/** One compact status line is reserved for real feedback, a requested observation or a celebration. */
@Composable
private fun VignetteRibbon(
    session:ChronosSession,
    modifier:Modifier,
) {
    val w = session.world
    val gallery = session.stageMode==StageMode.ROOM_GALLERY
    val pending = session.collectedRooms-session.assembledRooms
    val open = session.finaleShowcaseUnlocked
    val ready = session.sceneReady
    val next = RelayLevel.mainRooms.firstOrNull { it !in session.collectedRooms }
    fun destination(level: RelayLevel) = (if (session.hasRun(level)) "继续" else "去") + level.tabName
    val hint = if (session.hintVisible && !w.clearPath && !gallery) session.hint else null
    val restored = session.collectedRooms.size
    val line = when {
        !ready -> {
            val work = session.unpackingModels?.let { (n,total) -> "取出零件  $n/$total" }
                ?: "装配小屋  ${session.preparedParts.coerceIn(0,3)+1}/4"
            val message = when {
                gallery -> "打开藏馆"
                !session.guideVisible -> w.level.tabName
                else -> w.level.opening
            }
            "$message    $work"
        }
        gallery && open && session.canWatchEnding -> "四间小屋，四段回忆"
        gallery && open -> "四间小屋合拢了。轻捏中央的晶核，展开双层钟楼。"
        gallery && restored==0 -> "每过一关，就能带回一间小屋。"
        gallery && pending.isEmpty() && restored==3 -> "还差${next?.tabName}这一间。"
        gallery && pending.isEmpty() -> "去带回下一间小屋。"
        gallery -> session.statusBanner ?: session.hoveredLabel ?: "按金点数配对，拖入窗景或轻捏小屋。"
        w.won && w.finale -> session.homecoming.line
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
    // A focused roof or a smaller stage brings both side stands inwards.
    // Reserve space for actions first and let the text wrap in the remaining gap.
    val compact = !gallery && (w.finale || session.focusZoomMultiplier > 1.01f ||
        session.stageScaleMultiplier < 1.12f)
    val ribbonScale = when { gallery -> 1.91f; compact -> 1.84f; else -> 2.06f }
    val ribbonWidth = when { gallery -> 1080.dp; compact -> 536.dp; else -> 612.dp }
    Box(modifier,contentAlignment=Alignment.Center) {
        val frame = if (w.finale && !gallery) scaledWindow(ribbonScale) else Modifier.scale(ribbonScale)
        Row(frame.widthIn(max=ribbonWidth)
            .clip(RoundedCornerShape(26.dp)).background(vellum).padding(horizontal=19.dp,vertical=7.dp),
            horizontalArrangement=Arrangement.spacedBy(13.dp),verticalAlignment=Alignment.CenterVertically) {
            if (gallery) Text("时之藏馆  ${session.assembledRooms.size}/4",
                style=PicoTheme.typography.titleLarge,color=pineInk)
            if (gallery || w.won) Action("选关",accent=true) { session.showPanel(UtilityPanel.LEVELS) }
            Text(line,modifier=Modifier.weight(1f,fill=false).widthIn(max=371.dp),style=PicoTheme.typography.titleLarge,
                color=if (session.statusIsWarning) brick else pineInk)
            when {
                !ready -> Unit
                gallery && open -> {
                    if (session.canWatchEnding) Action("回看演出") { session.watchFromGallery() }
                    Action("进入终章",accent=true) { session.startFinale() }
                }
                gallery && pending.isNotEmpty() -> Action("拼入一间") { session.snapRoomIntoJigsaw(pending.first()) }
                gallery -> if (next != null) Action(destination(next),accent=true) { session.select(next) }
                w.won && w.finale && session.homecoming==Homecoming.DONE -> {
                    Action("再看演出") { session.replayHomecoming() }
                    if (!session.galleryShow) Action("回藏馆") { session.openGallery() }
                }
                !w.won -> {
                    if (!w.clearPath) Action(session.help.button) { session.toggleHint() }
                    Action("收起") { session.setGuideExpanded(false) }
                }
            }
            if (gallery) {
                if (open || pending.isNotEmpty() || next != w.level) {
                    Action("返回关卡") { session.returnToLevelPlay() }
                }
                Action("设置") { session.showPanel(UtilityPanel.SETTINGS) }
            }
        }
    }
}

/** The level tabs need more width than the gap between the two stands. */
@Composable
private fun LevelChooser(session: ChronosSession, modifier: Modifier) {
    val gallery = session.stageMode == StageMode.ROOM_GALLERY
    val open = session.finaleShowcaseUnlocked
    val tabs = if (open) RelayLevel.entries else RelayLevel.mainRooms
    Box(modifier,contentAlignment=Alignment.Center) {
        Row(Modifier.scale(1.93f),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            Action("收起") { session.showPanel(UtilityPanel.NONE) }
            Box(Modifier.width(if (open) 565.dp else 480.dp),contentAlignment=Alignment.Center) {
                SegmentControl(backgroundColor=seaGlass, contentPadding=5.dp, cornerRadius=20.dp) {
                    for (l in tabs) {
                        val active = !gallery && l==session.world.level
                        SegmentItem(
                            title = { Text((if (l.isMainRoom) "0${l.number} " else "")+l.tabName,
                                style=PicoTheme.typography.titleMedium,
                                color=if (l in session.collectedRooms && !active) victoryGold else hudPaper) },
                            selected=active,
                            colors=SegmentControlDefaults.colors(seaGlass,hudPaper,selectedGlass,hudPaper),
                            onClick={ session.select(l) },
                        )
                    }
                }
            }
        }
    }
}

/** Reserve the magnified bounds for both pixels and pinch targets on an attached surface. */
private fun scaledWindow(scale:Float) = Modifier.layout { measurable, constraints ->
    val child = measurable.measure(constraints)
    val width = (child.width * scale).roundToInt()
    val height = (child.height * scale).roundToInt()
    layout(width,height) {
        child.place((width-child.width)/2,(height-child.height)/2)
    }
}.scale(scale)

/** A single companion to the volume. Its input and bounds stay separate from the miniature. */
@Composable
private fun UtilityWindow(session: ChronosSession) {
    // Anchor outside the nearest solid geometry in each volume.
    // Keep the anchor still even when the user moves the size slider.
    val x = when {
        session.stageMode == StageMode.ROOM_GALLERY -> .77f
        session.world.finale -> .87f
        else -> .905f
    }
    Augment(
        anchor = NormalizedPoint3D(x,.5f,.5f),
        alignment = AugmentContentAlignment.CenterLeft,
        rotation3D = Rotation3D(-20f,RotationAxis3D.Y,NormalizedPoint3D.Left),
        enableMaterialBackground = false,
        cornerRadius = 50.dp,
    ) {
        val frame = scaledWindow(1.62f)
        UtilityCard(session,frame)
    }
}

@Composable
private fun UtilityCard(session: ChronosSession, modifier: Modifier) {
    val w = session.world
    val gallery = session.stageMode == StageMode.ROOM_GALLERY
    val panel = session.panel
    fun close() = session.showPanel(UtilityPanel.NONE)
    Column(modifier.width(352.dp).clip(RoundedCornerShape(30.dp)).background(vellum)
        .padding(horizontal=23.dp,vertical=21.dp), verticalArrangement=Arrangement.spacedBy(15.dp)) {
        if (panel==UtilityPanel.RESET_ALL || panel==UtilityPanel.RESTART) {
            val all = panel==UtilityPanel.RESET_ALL
            Text(if (all) "清空全部进度？" else "重开${w.level.tabName}？",
                style=PicoTheme.typography.headlineMedium,color=if (all) brick else pineInk)
            Text(if (all) "清除所有小屋、拼图、纪录和暂存的关卡，恢复默认设置。此操作无法撤回。"
                else if (w.finale) "小人回到左下花房，道具归位。已拼好的钟楼和纪录会保留。"
                else "小人回到昨天，道具归位。已获得的小屋、拼图和最佳纪录都会保留。",
                style=PicoTheme.typography.titleMedium,color=pineInk)
            Row(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                Action("取消") { close() }
                Action(if (all) "确认清空全部" else "重开${w.level.tabName}",accent=!all) {
                    if (all) session.resetAllProgress() else session.restartRoom()
                    close()
                }
            }
            return@Column
        }
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.SpaceBetween) {
            Text("游戏设置",style=PicoTheme.typography.headlineMedium,color=pineInk)
            Action("完成",accent=true) { close() }
        }
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.SpaceBetween) {
            Text("场景大小  ${(session.stageScaleMultiplier * 100).roundToInt()}%",
                style=PicoTheme.typography.titleMedium,color=pineInk)
            Action("恢复尺寸") { session.restoreStageSize() }
        }
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(seaGlass)
            .padding(horizontal=16.dp,vertical=2.dp)) {
            Slider(value=session.stageScaleMultiplier, onValueChange={ session.stageScaleMultiplier=it },
                valueRange=.75f..1.18f,modifier=Modifier.fillMaxWidth())
        }
        if (!gallery && !w.finale) {
            Text("聚焦小屋",style=PicoTheme.typography.titleMedium,color=pineInk)
            SegmentControl(backgroundColor=seaGlass,contentPadding=5.dp,cornerRadius=20.dp) {
                for (day in listOf(null) + Era.entries) {
                    val focused = if (session.focusZoomMultiplier>1.01f) session.activeEra else null
                    SegmentItem(title={ Text(day?.label ?: "全景",style=PicoTheme.typography.titleMedium,color=hudPaper) },
                        selected=focused==day,
                        colors=SegmentControlDefaults.colors(seaGlass,hudPaper,selectedGlass,hudPaper),
                        onClick={ session.setFocus(day); close() })
                }
            }
        }
        Row(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            Action(if (session.audioMuted) "开启声音" else "静音") { session.toggleAudioMuted() }
            if (!gallery) Action("整理道具") { session.recallToys(); close() }
        }
        Row(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            if (!gallery && !session.galleryShow) Action("重开本关",session.stageReady) {
                session.showPanel(UtilityPanel.RESTART)
            }
            Button(onClick={ session.showPanel(UtilityPanel.RESET_ALL) },
                colors=ButtonDefaults.buttonColors(containerColor=vellum,contentColor=brick)) {
                Text("完全重置",style=PicoTheme.typography.titleMedium,color=brick)
            }
        }
        if (!gallery && (w.level==RelayLevel.ORCHARD || w.level in session.bestTimesMs)) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.SpaceBetween) {
                session.bestTimesMs[w.level]?.let { best ->
                    Text("本关最佳   ${formatDuration(best)}",style=PicoTheme.typography.titleMedium,color=mossInk)
                }
                if (w.level==RelayLevel.ORCHARD) Action("回看开场",session.stageReady) { session.replayOpening() }
            }
        }
    }
}
