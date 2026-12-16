package com.spaceapp.triwindowchronos

import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.foundation.dsl.DefaultWindowContainer
import com.pico.spatial.ui.foundation.dsl.SpatialAppScope
import com.spaceapp.triwindowchronos.content.ChronosStageWindow

/**
 * Single unified panoramic Volumetric Window hosting all three eras (Past / Present / Future)
 * and the foreground Crystal Time-Vault in one ergonomic MR tabletop stage.
 */
fun mainApp(scope: SpatialAppScope) = with(scope) {
    val session = ChronosSession()
    DefaultWindowContainer {
        PicoTheme { ChronosStageWindow(session) }
    }
}
