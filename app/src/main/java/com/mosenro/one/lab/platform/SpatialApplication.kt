package com.mosenro.one.lab.platform

import android.app.Application
import com.mosenro.one.lab.mainApp
import com.mosenro.one.lab.workspace.WorkspaceStore
import com.pico.spatial.ui.foundation.dsl.launch

class SpatialApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        val store = WorkspaceStore(this)
        launch { mainApp(this, store) }
    }
}
