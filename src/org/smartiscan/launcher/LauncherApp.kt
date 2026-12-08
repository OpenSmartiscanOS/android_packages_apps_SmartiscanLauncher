package org.smartiscan.launcher

import android.app.Application
import org.smartiscan.launcher.layout.LayoutTables
import org.smartiscan.launcher.model.WorkspaceModel

class LauncherApp : Application() {
    lateinit var model: WorkspaceModel
        private set
    val tables: LayoutTables by lazy { assets.open("layouts.txt").use { LayoutTables.parse(it) } }
    val unlock: org.smartiscan.launcher.layout.UnlockTable by lazy { assets.open("unlock.txt").use { org.smartiscan.launcher.layout.UnlockTable.parse(it) } }

    override fun onCreate() {
        super.onCreate()
        model = WorkspaceModel(this)
    }
}
