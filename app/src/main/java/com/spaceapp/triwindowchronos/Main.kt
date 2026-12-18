package com.spaceapp.triwindowchronos

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.foundation.dsl.DefaultWindowContainer
import com.pico.spatial.ui.foundation.dsl.SpatialAppScope
import com.spaceapp.triwindowchronos.content.ChronosStageWindow
import com.spaceapp.triwindowchronos.content.StageGeometry

/**
 * Single unified panoramic Volumetric Window hosting all three eras (Past / Present / Future)
 * and the foreground Crystal Time-Vault in one ergonomic MR tabletop stage.
 */
fun mainApp(scope: SpatialAppScope) = with(scope) {
    val session = ChronosSession()
    DefaultWindowContainer {
        val volume by remember(session) {
            derivedStateOf {
                if (session.stageMode == StageMode.LEVEL_PLAY && session.world.finale)
                    StageGeometry.towerVolume else StageGeometry.rowVolume
            }
        }
        val bounds = Modifier.windowConstraints(
            width = volume.width.dp, height = volume.height.dp, depth = volume.depth.dp,
        )
        PicoTheme { ChronosStageWindow(session,bounds) }
    }
}
