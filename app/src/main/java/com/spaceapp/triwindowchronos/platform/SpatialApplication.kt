package com.spaceapp.triwindowchronos.platform

import android.app.Application
import com.pico.spatial.ui.foundation.dsl.launch
import com.spaceapp.triwindowchronos.mainApp

class SpatialApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        launch(::mainApp)
    }
}
