package com.spaceapp.triwindowchronos.content

import android.media.MediaPlayer
import android.os.SystemClock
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
import com.pico.spatial.ui.design.windows.Toolbar
import com.pico.spatial.ui.foundation.material.backgroundMaterial
import com.pico.spatial.ui.platform.LocalSpatialContainerStateManager
import com.pico.spatial.ui.platform.Material
import com.spaceapp.triwindowchronos.ChronosSession
import com.spaceapp.triwindowchronos.Era
import com.spaceapp.triwindowchronos.RelayLevel
import com.spaceapp.triwindowchronos.SharedPreferencesProgressStore
import com.spaceapp.triwindowchronos.StageMode
import com.spaceapp.triwindowchronos.formatDuration
import com.spaceapp.triwindowchronos.R
import com.spaceapp.triwindowchronos.clearPath
import com.spaceapp.triwindowchronos.guideLine
import com.spaceapp.triwindowchronos.instruction
import com.spaceapp.triwindowchronos.teachBridge
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlin.math.roundToInt

private enum class UtilityPanel { NONE, SCALE, LEVELS }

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
    var confirmRestart by remember { mutableStateOf(false) }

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

    // The only two things that take time: ice melting in the day you are in, and the robot walking out.
    LaunchedEffect(session.runId, session.stageReady, session.stagePaused) {
        if (!session.stageReady || session.stagePaused) return@LaunchedEffect
        var previous = SystemClock.uptimeMillis()
        while (true) {
            delay(32L)
            val now = SystemClock.uptimeMillis()
            session.tick((now - previous).coerceAtMost(64L))
            previous = now
        }
    }

    val audible = !session.stagePaused && !session.audioMuted &&
        (session.stageReady || session.stageMode == StageMode.ROOM_GALLERY)
    val music = remember(context) {
        MediaPlayer.create(context, R.raw.time_house)?.apply {
            isLooping = true
            setVolume(0.18f, 0.18f)
        }
    }
    DisposableEffect(music) {
        onDispose { music?.release() }
    }
    LaunchedEffect(music, audible) {
        val player = music ?: return@LaunchedEffect
        if (audible) player.start() else if (player.isPlaying) player.pause()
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

    LaunchedEffect(session.stageMode, session.runId) {
        openPanel = UtilityPanel.NONE
        confirmRestart = false
    }

    LaunchedEffect(confirmRestart) {
        if (confirmRestart) {
            delay(3_000L)
            confirmRestart = false
        }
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

        // Always-visible HUD: this level's goal, where the robot is, instant feedback, and the optional hint
        StageHud(session, Modifier.align(Alignment.TopCenter).padding(top = 28.dp))
    }

    StageToolbar(
        session = session,
        openPanel = openPanel,
        onTogglePanel = { target ->
            openPanel = if (openPanel == target) UtilityPanel.NONE else target
        },
    )

    if (openPanel != UtilityPanel.NONE) {
        Subwindow(placement = SubwindowPlacement.Right) {
            when (openPanel) {
                UtilityPanel.SCALE -> ScaleSubwindowContent(
                    session = session,
                    confirmRestart = confirmRestart,
                    onRestartClick = {
                        if (confirmRestart) session.reset() else confirmRestart = true
                    },
                    onClose = { openPanel = UtilityPanel.NONE },
                )
                UtilityPanel.LEVELS -> LevelSelectSubwindowContent(
                    session = session,
                    onClose = { openPanel = UtilityPanel.NONE },
                )
                UtilityPanel.NONE -> Unit
            }
        }
    }
}

@Composable
private fun StageHud(session: ChronosSession, modifier: Modifier = Modifier) {
    val world = session.world
    val gallery = session.stageMode == StageMode.ROOM_GALLERY
    val ready = session.stageReady
    val hint = if (session.hintVisible && !world.clearPath) session.hint else null
    val title = when {
        gallery -> "时之藏馆    ${session.assembledRooms.size} / 4"
        !ready -> "三时之屋"
        world.won && world.level == RelayLevel.HUB -> "三天过去了，它终于回家了。"
        world.won -> "已收藏「${world.level.title}」"
        else -> world.level.goal
    }
    val line = when {
        gallery && session.finaleShowcaseUnlocked -> "四间小屋已合拢，进入终章「时之枢纽」。"
        gallery && session.collectedRooms.isEmpty() -> "每走完一关，就能带回一间小屋。"
        gallery && session.assembledRooms == session.collectedRooms -> "回到关卡，带回下一间小屋。"
        gallery -> session.statusBanner ?: "捏住收藏的小屋，拖到对应的空位再松开。"
        !ready -> "正在给小人上发条…"
        world.won -> when {
            world.level == RelayLevel.HUB -> "谢谢你陪它走过这三天。"
            session.allMainRoomsCollected -> "去藏馆拼合四间小屋，找到藏在时间里的最后一扇门。"
            else -> "用时 ${formatDuration(session.elapsedMs)}    藏馆里已有 ${session.collectedRooms.size} 间小屋"
        }
        session.dragInstruction != null -> session.dragInstruction.orEmpty()
        session.statusIsWarning -> session.statusBanner ?: world.guideLine(session.activeEra)
        hint != null -> hint.instruction(session.activeEra)
        world.teachBridge -> world.guideLine(session.activeEra)
        else -> session.statusBanner ?: session.hoveredLabel ?: world.guideLine(session.activeEra)
    }
    Column(
        modifier = modifier.widthIn(max = 1000.dp)
            .clip(RoundedCornerShape(32.dp))
            .backgroundMaterial(true, Material.Regular)
            .padding(horizontal = 36.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(title, style = PicoTheme.typography.titleLarge,
            color = if (world.won || gallery) victoryGold else session.activeEra.accent())
        Text(line, style = PicoTheme.typography.bodyMedium, color = when {
            session.statusIsWarning -> warnOrange
            hint != null -> gazeHighlight
            else -> bodyText
        })
    }
}

@Composable
private fun StageToolbar(
    session: ChronosSession,
    openPanel: UtilityPanel,
    onTogglePanel: (UtilityPanel) -> Unit,
) {
    val world = session.world
    val activeEra = session.activeEra
    val collectedCount = session.collectedRooms.size
    val assembledCount = session.assembledRooms.size
    val next = if (world.level == RelayLevel.KEY || session.allMainRoomsCollected) {
        RelayLevel.mainRooms.firstOrNull { it !in session.collectedRooms }
    } else world.level.next()

    Toolbar(cornerSize = 32.dp) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (session.stageMode == StageMode.ROOM_GALLERY) {
                Button(onClick = session::returnToLevelPlay) {
                    Text("← 返回关卡")
                }
                Button(onClick = { onTogglePanel(UtilityPanel.LEVELS) }) {
                    Text(
                        "房间拼图 $assembledCount/4（已收藏 $collectedCount/4）",
                        color = if (session.finaleShowcaseUnlocked) victoryGold else gazeHighlight,
                    )
                }
                if (session.finaleShowcaseUnlocked) {
                    Button(onClick = { session.startFinale() }) {
                        Text("进入终章《时之枢纽》", color = victoryGold)
                    }
                }
                Button(onClick = { onTogglePanel(UtilityPanel.SCALE) }) {
                    Text(if (openPanel == UtilityPanel.SCALE) "收起设置" else "设置")
                }
            } else {
                for (era in Era.entries) {
                    val selected = era == activeEra
                    Button(onClick = { session.focusEra(era) }) {
                        Text(
                            if (selected) "● ${era.label}" else era.label,
                            color = if (selected) era.accent() else bodyText,
                        )
                    }
                }

                // Opens the level-select panel (never silently resets the current run!)
                Button(onClick = { onTogglePanel(UtilityPanel.LEVELS) }) {
                    Text(
                        when {
                            openPanel == UtilityPanel.LEVELS -> "收起关卡"
                            world.level == RelayLevel.HUB -> "终章·${world.level.title} …"
                            else -> "第${world.level.number}关·${world.level.title} …"
                        },
                        color = if (openPanel == UtilityPanel.LEVELS) gazeHighlight else bodyText,
                    )
                }

                if (world.won && next != null && world.level != RelayLevel.HUB) {
                    Button(onClick = { session.reset(next) }) { Text("下一关 · ${next.title}", color = victoryGold) }
                }
                if (session.finaleShowcaseUnlocked && world.level != RelayLevel.HUB) {
                    Button(onClick = { session.startFinale() }) { Text("进入终章", color = victoryGold) }
                }
                if (collectedCount > 0) {
                    Button(onClick = session::openGallery) {
                        Text("藏馆 $assembledCount/4", color = if (session.allMainRoomsCollected) victoryGold else bodyText)
                    }
                }
                if (session.stageReady && !world.won && !world.clearPath) {
                    Button(onClick = session::toggleHint) {
                        Text(if (session.hintVisible) "收起提示" else "提示", color = if (session.hintVisible) gazeHighlight else bodyText)
                    }
                }
                Button(onClick = { onTogglePanel(UtilityPanel.SCALE) }) {
                    Text(if (openPanel == UtilityPanel.SCALE) "收起设置" else "设置")
                }
            }
        }
    }
}

@Composable
private fun LevelSelectSubwindowContent(
    session: ChronosSession,
    onClose: () -> Unit,
) {
    val world = session.world
    var pendingLevel by remember { mutableStateOf<RelayLevel?>(null) }

    Column(
        modifier = Modifier.width(460.dp).padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("选择关卡", style = PicoTheme.typography.titleLarge, color = bodyText)
        val levels = RelayLevel.mainRooms + if (session.finaleShowcaseUnlocked) listOf(RelayLevel.HUB) else emptyList()
        for (lvl in levels) {
            val isCurrent = lvl == world.level
            val collected = lvl in session.collectedRooms
            val best = session.bestTimesMs[lvl]
            val needsConfirm = !isCurrent && !world.won && pendingLevel == lvl
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        if (lvl == RelayLevel.HUB) "终章 · ${lvl.title}" else "第${lvl.number}关 · ${lvl.title}",
                        style = PicoTheme.typography.titleSmall,
                        color = if (isCurrent) victoryGold else bodyText,
                    )
                    Text(
                        buildString {
                            append(
                                when {
                                    isCurrent -> "进行中"
                                    lvl == RelayLevel.HUB -> "已解锁"
                                    collected -> "已收藏"
                                    else -> "未通关"
                                },
                            )
                            if (best != null) append(" · 最佳 ${formatDuration(best)}")
                        },
                        style = PicoTheme.typography.bodySmall,
                        color = dimText,
                    )
                }
                if (isCurrent) {
                    Text("当前", style = PicoTheme.typography.bodySmall, color = victoryGold)
                } else {
                    Button(onClick = {
                        when {
                            needsConfirm -> {
                                pendingLevel = null
                                session.reset(lvl)
                                onClose()
                            }
                            world.won -> {
                                session.reset(lvl)
                                onClose()
                            }
                            else -> pendingLevel = lvl
                        }
                    }) {
                        Text(if (needsConfirm) "放弃本关进度？" else "进入", color = if (needsConfirm) warnOrange else Color.Unspecified)
                    }
                }
            }
        }
        Text(
            if (session.finaleShowcaseUnlocked) {
                "四间房已拼合，隐藏终章《时之枢纽》已解锁！"
            } else {
                "把 4 间房都拼进藏馆拼图，即可解锁隐藏终章。切换关卡会重置当前关卡的进度。"
            },
            style = PicoTheme.typography.bodySmall,
            color = dimText,
        )
        Button(onClick = onClose) { Text("收起") }
    }
}

@Composable
private fun ScaleSubwindowContent(
    session: ChronosSession,
    confirmRestart: Boolean,
    onRestartClick: () -> Unit,
    onClose: () -> Unit,
) {
    Column(
        modifier = Modifier.width(380.dp).padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            "声音与舞台",
            style = PicoTheme.typography.titleLarge,
            color = bodyText,
        )

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = session::toggleAudioMuted) {
                Text(if (session.audioMuted) "开启声音" else "静音")
            }
            if (session.stageMode == StageMode.LEVEL_PLAY) {
                Button(onClick = onRestartClick) {
                    Text(if (confirmRestart) "确认重开？" else "重新开始", color = if (confirmRestart) warnOrange else bodyText)
                }
            }
        }
        Text("轻捏小屋切换日期。捏住物件拖动，松开手放下。前方的保管箱能留住一件物品。",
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

        if (session.stageMode == StageMode.LEVEL_PLAY) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val zPct = (session.focusZoomMultiplier * 100f).roundToInt()
                Text(
                    "聚焦放大 $zPct%",
                    style = PicoTheme.typography.titleSmall,
                    color = victoryGold,
                )
                Text(
                    "切换聚焦小屋时自动放大拉近、两侧外移不重叠，且自动防屋顶截断",
                    style = PicoTheme.typography.bodySmall,
                    color = dimText,
                )
                Slider(
                    value = session.focusZoomMultiplier,
                    onValueChange = { session.focusZoomMultiplier = it },
                    valueRange = 1.00f..1.90f,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Button(onClick = {
                session.stageScaleMultiplier = 1.18f
                session.focusZoomMultiplier = 1.55f
            }) { Text("恢复默认") }
            Button(onClick = onClose) { Text("完成") }
        }
    }
}
