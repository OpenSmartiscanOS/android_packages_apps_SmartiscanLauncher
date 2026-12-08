package org.smartiscan.launcher

import android.app.Application
import org.smartiscan.launcher.layout.LayoutTables
import org.smartiscan.launcher.model.WorkspaceModel

class LauncherApp : Application() {
    lateinit var model: WorkspaceModel
        private set
    val tables: LayoutTables by lazy { assets.open("layouts.txt").use { LayoutTables.parse(it) } }

    override fun onCreate() {
        super.onCreate()
        model = WorkspaceModel(this)
    }
}
