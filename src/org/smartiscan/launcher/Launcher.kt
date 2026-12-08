package org.smartiscan.launcher

import android.app.Activity
import android.os.Bundle
import android.util.Log
import android.widget.FrameLayout
import android.window.OnBackInvokedDispatcher
import org.smartiscan.launcher.model.Item
import org.smartiscan.launcher.model.WorkspaceModel

/** The home screen (A11 com.smartisanos.launcher.Launcher). */
class Launcher : Activity() {
    private val app get() = application as LauncherApp
    private val listener = WorkspaceModel.Listener { s ->
        Log.i(TAG, "desktop ${s.grid} pages=${s.pages.size} dock=${s.dock.map { title(it) }}")
        s.cells.forEachIndexed { i, page -> Log.i(TAG, "page $i: ${page.map { title(it) }}") }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setDecorFitsSystemWindows(false)
        // Back on the home screen does nothing (it must not finish the home activity)
        onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) {}
        setContentView(FrameLayout(this))
        val grid = LauncherSettings.grid(contentResolver)
        app.model.start(grid, if (grid.cells >= 16) 4 else 3)
        app.model.addListener(listener)
    }

    override fun onDestroy() {
        app.model.removeListener(listener)
        super.onDestroy()
    }

    private fun title(item: Item?): String = when (item) {
        null -> "-"
        is Item.Folder -> "[${item.title}:${item.items.size}]"
        else -> item.title
    }

    companion object {
        private const val TAG = "SmtLauncher"
    }
}
