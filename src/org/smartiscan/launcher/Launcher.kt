package org.smartiscan.launcher

import android.app.Activity
import android.content.pm.LauncherApps
import android.graphics.Rect
import android.os.Bundle
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import android.window.OnBackInvokedDispatcher
import org.smartiscan.launcher.layout.GridMode
import org.smartiscan.launcher.layout.LayoutSpec
import org.smartiscan.launcher.model.Item
import org.smartiscan.launcher.model.WorkspaceModel
import org.smartiscan.launcher.ui.Backdrop
import org.smartiscan.launcher.ui.CellPainter
import org.smartiscan.launcher.ui.DockView
import org.smartiscan.launcher.ui.IconFactory
import org.smartiscan.launcher.ui.LauncherSkin
import org.smartiscan.launcher.ui.PageDots
import org.smartiscan.launcher.ui.PageView
import org.smartiscan.launcher.ui.Workspace
import org.smartiscan.sdk.theme.ThemeInfo
import org.smartiscan.sdk.theme.ThemeManager
import org.smartiscan.ui.Design
import kotlin.math.roundToInt

/** The home screen (A11 com.smartisanos.launcher.Launcher). */
class Launcher : Activity() {
    private val app get() = application as LauncherApp
    private lateinit var skin: LauncherSkin
    private lateinit var painter: CellPainter
    private lateinit var root: FrameLayout
    private lateinit var backdrop: Backdrop
    private lateinit var workspace: Workspace
    private lateinit var dock: DockView
    private lateinit var dots: PageDots
    private var snapshot: WorkspaceModel.Snapshot? = null
    private var spec: LayoutSpec? = null
    private var transparent = false
    private var statusPx = 0
    private var navPx = 0

    private val listener = WorkspaceModel.Listener { s ->
        val gridChanged = snapshot?.grid != s.grid
        snapshot = s
        if (gridChanged) relayout() else bind()
    }
    private val wallpaperReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: android.content.Context, i: android.content.Intent) = backdrop.onWallpaperChanged()
    }
    private val themeListener = ThemeManager.ThemeListener { _: ThemeInfo -> onThemeChanged() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setDecorFitsSystemWindows(false)
        // Back on the home screen does nothing (it must not finish the home activity)
        onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) {}
        skin = LauncherSkin(this)
        painter = CellPainter(this, skin, IconFactory(this, skin))
        root = FrameLayout(this)
        backdrop = Backdrop(this, skin)
        workspace = Workspace(this)
        dock = DockView(this, painter, skin)
        dots = PageDots(this, skin)
        root.addView(backdrop, FrameLayout.LayoutParams(-1, -1))
        root.addView(workspace, FrameLayout.LayoutParams(-1, -1))
        root.addView(dock, FrameLayout.LayoutParams(-1, 0))
        root.addView(dots, FrameLayout.LayoutParams(-1, 0))
        root.setOnApplyWindowInsetsListener { _, insets ->
            statusPx = insets.getInsets(WindowInsets.Type.statusBars()).top
            // only a 3-button bar takes room (A11 IS_NAVIGATION_BAR); gesture navigation draws over us
            navPx = insets.getInsets(WindowInsets.Type.tappableElement()).bottom
            relayout()
            insets
        }
        root.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
            if (r - l != or - ol || b - t != ob - ot) relayout()
        }
        workspace.callbacks = object : Workspace.Callbacks {
            override fun onCellTap(page: Int, cell: Int) {
                snapshot?.cells?.getOrNull(page)?.getOrNull(cell)?.let { launch(it, workspace.pages[page], cell) }
            }

            override fun onPageChanged(page: Int, offset: Float) {
                dots.position = offset
            }
        }
        dock.setOnTouchListener { v, e ->
            if (e.actionMasked == android.view.MotionEvent.ACTION_UP) {
                val slot = dock.slotAt(e.x)
                snapshot?.dock?.getOrNull(slot)?.let { launch(it, v, -1) }
            }
            true
        }
        setContentView(root)
        ThemeManager.from(this).addListener(mainExecutor, themeListener)
        registerReceiver(wallpaperReceiver, android.content.IntentFilter(android.content.Intent.ACTION_WALLPAPER_CHANGED), RECEIVER_EXPORTED)
        val grid = LauncherSettings.grid(contentResolver)
        app.model.addListener(listener)
        app.model.start(grid, dockSlots(grid))
    }

    override fun onResume() {
        super.onResume()
        val grid = LauncherSettings.grid(contentResolver)
        val tr = LauncherSettings.transparent(contentResolver)
        if (tr != transparent) {
            transparent = tr
            relayout()
        }
        app.model.start(grid, dockSlots(grid))
    }

    override fun onDestroy() {
        app.model.removeListener(listener)
        ThemeManager.from(this).removeListener(themeListener)
        unregisterReceiver(wallpaperReceiver)
        super.onDestroy()
    }

    private fun dockSlots(grid: GridMode) = if (grid.cells >= 16) 4 else 3

    private fun onThemeChanged() {
        painter.icons.clear()
        relayout()
        backdrop.onWallpaperChanged()
    }

    /** Geometry from the window size (design px): A11 Constants.initLayoutParams + initCellSize. */
    private fun relayout() {
        val s = snapshot ?: return
        val h = root.height
        if (h == 0) return
        val scale = Design.scale(this)
        val windowH = ((h - navPx) / scale).roundToInt()
        // comparison with A11 (status bar 120 px) before P1.3 replaces the status bar
        val forced = android.provider.Settings.Secure.getInt(contentResolver, LauncherSettings.DEBUG_STATUS_BAR, 0)
        val statusH = ((if (forced > 0) forced else statusPx) / scale).roundToInt()
        val sp = LayoutSpec.create(app.tables, windowH, statusH, s.grid, transparent = transparent)
        spec = sp
        painter.configure(sp, scale)
        val gaussian = skin.gaussian && !transparent
        backdrop.windowHeight = h - navPx
        val debug = android.provider.Settings.Secure.getInt(contentResolver, "smartiscan_launcher_debug_blur", 0)
        backdrop.blurRadius = (if (debug > 0) debug.toFloat() else BLUR_RADIUS) * scale
        backdrop.mode = when {
            transparent -> Backdrop.Mode.NONE
            gaussian -> Backdrop.Mode.BLURRED_WALLPAPER
            else -> Backdrop.Mode.TEXTURE
        }
        backdrop.invalidate()
        (dock.layoutParams as FrameLayout.LayoutParams).apply {
            height = (sp.dockHeight * scale).roundToInt()
            topMargin = (sp.dockTop * scale).roundToInt()
        }.also { dock.layoutParams = it }
        val dotsH = (sp.f("dot_height") * scale).roundToInt() * 3
        (dots.layoutParams as FrameLayout.LayoutParams).apply {
            height = dotsH
            topMargin = ((sp.dockTop + DOTS_BELOW_DOCK_TOP) * scale).roundToInt() - dotsH / 2
        }.also { dots.layoutParams = it }
        dock.spec = sp; dock.scale = scale; dock.transparent = transparent; dock.grid = s.grid
        dots.spec = sp; dots.scale = scale
        bind()
    }


    private fun bind() {
        val s = snapshot ?: return
        val sp = spec ?: return relayout()
        val scale = Design.scale(this)
        while (workspace.childCount < s.cells.size) workspace.addView(PageView(this, painter, skin))
        while (workspace.childCount > s.cells.size) workspace.removeViewAt(workspace.childCount - 1)
        workspace.pages.forEachIndexed { i, p ->
            p.spec = sp; p.scale = scale; p.transparent = transparent
            p.cells = s.cells[i]
            p.invalidate()
        }
        if (workspace.currentPage >= s.cells.size) workspace.setPage(s.cells.size - 1)
        dock.items = s.dock
        dock.invalidate()
        dots.count = s.cells.size
        dots.visibility = if (transparent) View.VISIBLE else View.INVISIBLE
        root.requestLayout()
    }

    private fun launch(item: Item, from: View, cell: Int) {
        if (item !is Item.App) return
        val r = Rect()
        from.getGlobalVisibleRect(r)
        val la = getSystemService(LauncherApps::class.java)
        try {
            la.startMainActivity(item.component, item.user, r, null)
        } catch (e: Exception) {
            android.util.Log.w("SmtLauncher", "cannot start ${item.component}", e)
        }
    }


    companion object {
        /** Page dots centre below the top of the dock, design px (A11 measured). */
        const val DOTS_BELOW_DOCK_TOP = 33f
        /** Blur of the wallpaper for the gaussian themes, design px (RenderEffect radius). Fitted to A11 aero. */
        const val BLUR_RADIUS = 120f
    }
}
