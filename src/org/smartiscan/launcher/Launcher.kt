package org.smartiscan.launcher

import android.app.Activity
import android.app.ActivityOptions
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
import org.smartiscan.launcher.ui.WallpaperBlur
import org.smartiscan.launcher.ui.DragLayer
import org.smartiscan.launcher.ui.IconFactory
import org.smartiscan.launcher.ui.LauncherSkin
import org.smartiscan.launcher.ui.OverviewView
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
    private lateinit var statusBarColor: StatusBarColor
    private lateinit var painter: CellPainter
    private lateinit var root: FrameLayout
    /** P1.2: picture of the desktop for the Smartisan recents. */
    private val homeSnapshot = org.smartiscan.launcher.recents.HomeSnapshot(this)
    /** P1.2: swipe home from an app, the window flies into its icon (gesture navigation contract). */
    private val homeContract = org.smartiscan.launcher.recents.HomeGestureContract { findIconOnScreen(it) }

    /** The app's icon on the shown page or in the dock, in screen px (exact component first, then package). */
    private fun findIconOnScreen(component: android.content.ComponentName): org.smartiscan.launcher.recents.HomeGestureContract.Target? {
        if (!::workspace.isInitialized || inEdit || inOverview) return null
        fun matches(i: Item?, exact: Boolean) = i is Item.App &&
            (if (exact) i.component == component else i.component.packageName == component.packageName)
        val loc = IntArray(2)
        workspace.pages.getOrNull(workspace.currentPage)?.let { page ->
            for (exact in listOf(true, false)) {
                val cell = page.cells.indexOfFirst { matches(it, exact) }
                if (cell < 0) continue
                val r = page.iconRect(cell) ?: continue
                page.getLocationOnScreen(loc)
                r.offset(loc[0].toFloat(), loc[1].toFloat())
                val item = page.cells[cell]
                return org.smartiscan.launcher.recents.HomeGestureContract.Target(r, { page.landing = item }, { page.landing = null })
            }
        }
        for (exact in listOf(true, false)) {
            val item = dock.items.firstOrNull { matches(it, exact) } ?: continue
            val r = dock.iconRect(item) ?: continue
            dock.getLocationOnScreen(loc)
            r.offset(loc[0].toFloat(), loc[1].toFloat())
            return org.smartiscan.launcher.recents.HomeGestureContract.Target(r, { dock.landing = item }, { dock.landing = null })
        }
        return null
    }
    private lateinit var backdrop: Backdrop
    private lateinit var workspace: Workspace
    private lateinit var dock: DockView
    private lateinit var dots: PageDots
    private lateinit var scene: FrameLayout
    private lateinit var dragLayer: DragLayer
    private lateinit var folderView: org.smartiscan.launcher.ui.FolderView
    private lateinit var overviewView: OverviewView
    private var overviewSpec: LayoutSpec? = null
    private var inOverview = false
    private var inEdit = false
    private val selected = LinkedHashSet<Long>()
    private lateinit var toolbar: org.smartiscan.launcher.ui.EditToolbar
    private lateinit var topLabel: android.widget.TextView
    private var previewSort: SortKind? = null
    private var selectionDrag = false

    enum class SortKind { USAGE, COLOR, INSTALL, CATEGORY }
    private var drag: DragState? = null

    /** An icon being dragged (A11 long press). [from] is where it came from. */
    private class DragState(
        val item: Item,
        val from: WorkspaceModel.Loc,
        val textureIndex: Int,
        /** finger minus the cell's top-left, px */
        val grabX: Float,
        val grabY: Float,
        var edgeSince: Long = 0L,
        var edgeDir: Int = 0,
    )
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
        override fun onReceive(c: android.content.Context, i: android.content.Intent) {
            backdrop.onWallpaperChanged()
            homeSnapshot.onWallpaperChanged()
            statusBarColor.update()
            updateDockBlur(force = true)
        }
    }
    private val themeListener = ThemeManager.ThemeListener { _: ThemeInfo -> onThemeChanged() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setDecorFitsSystemWindows(false)
        // Back on the home screen does nothing (it must not finish the home activity)
        onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) {
            when {
                folderView.visibility == View.VISIBLE -> closeFolder()
                overviewView.floatPage >= 0 -> overviewView.closeFloat()
                previewSort != null -> endSortPreview(false)
                inEdit -> leaveEdit()
                inOverview -> exitOverview(modelPage(workspace.currentPage))
            }
        }
        skin = LauncherSkin(this)
        statusBarColor = StatusBarColor(this, skin)
        painter = CellPainter(this, skin, IconFactory(this, skin))
        root = FrameLayout(this)
        scene = FrameLayout(this)
        backdrop = Backdrop(this, skin)
        workspace = Workspace(this)
        dock = DockView(this, painter, skin)
        dots = PageDots(this, skin)
        dragLayer = DragLayer(this, painter, skin)
        scene.addView(backdrop, FrameLayout.LayoutParams(-1, -1))
        scene.addView(workspace, FrameLayout.LayoutParams(-1, -1))
        scene.addView(dock, FrameLayout.LayoutParams(-1, 0))
        scene.addView(dots, FrameLayout.LayoutParams(-1, 0))
        overviewView = OverviewView(this, painter, skin).apply { visibility = View.GONE }
        overviewView.backdrop = backdrop
        overviewView.onFloatClosed = { onFloatClosed() }
        // the dim of a floating page also covers the strip the moved-up scene leaves at the bottom
        scene.clipChildren = false
        scene.addView(overviewView, FrameLayout.LayoutParams(-1, -1))
        toolbar = org.smartiscan.launcher.ui.EditToolbar(this, painter, skin).apply { visibility = View.GONE }
        scene.addView(toolbar, FrameLayout.LayoutParams(-1, 0))
        toolbar.onButton = { onToolbar(it) }
        topLabel = android.widget.TextView(this).apply {
            visibility = View.GONE
            gravity = android.view.Gravity.CENTER
            setTextColor(0xFFFFFFFF.toInt())
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Design.textPx(this@Launcher, 33f))
        }
        scene.addView(topLabel, FrameLayout.LayoutParams(-1, 0))
        overviewView.callbacks = object : OverviewView.Callbacks {
            override fun onPageTap(page: Int) = overviewPageTap(page)
            override fun onFloatItemTap(page: Int, cell: Int) {
                snapshot?.cells?.getOrNull(page)?.getOrNull(cell)?.let { launch(it, overviewView, cell) }
            }
            override fun onTitleEdit(page: Int) = editPageTitle(page)
            override fun onIconTap(page: Int, cell: Int) {
                if (previewSort != null) return
                val item = overviewView.cells.getOrNull(page)?.getOrNull(cell) ?: return
                if (!selected.remove(item.id)) selected.add(item.id)
                updateEditViews()
            }
            override fun onEyeTap(page: Int) = eyeTap(page)
            override fun onLockTap(page: Int) = lockTap(page)
            override fun onIconLongPress(page: Int, cell: Int, x: Float, y: Float): Boolean {
                if (previewSort != null) return false
                val item = overviewView.cells.getOrNull(page)?.getOrNull(cell) ?: return false
                selected.add(item.id)
                startSelectionDrag(item, x, y)
                return true
            }
        }
        root.addView(scene, FrameLayout.LayoutParams(-1, -1))
        folderView = org.smartiscan.launcher.ui.FolderView(this, painter, skin).apply { visibility = View.GONE }
        root.addView(folderView, FrameLayout.LayoutParams(-1, -1))
        root.addView(dragLayer, FrameLayout.LayoutParams(-1, -1))
        folderView.callbacks = object : org.smartiscan.launcher.ui.FolderView.Callbacks {
            override fun onItemTap(folder: Item.Folder, index: Int) {
                folder.items.getOrNull(index)?.let { launch(it, folderView, index) }
            }
            override fun onItemLongPress(folder: Item.Folder, index: Int, x: Float, y: Float): Boolean {
                val item = folder.items.getOrNull(index) ?: return false
                val sp = spec ?: return false
                val sc = Design.scale(this@Launcher)
                closeFolder()
                startDrag(DragState(item, WorkspaceModel.Loc(folder.id, 0, index), 0, sp.cellWidth * sc / 2, sp.cellHeight * sc / 2), x, y)
                return true
            }
            override fun onTitleTap(folder: Item.Folder) = editFolderTitle(folder)
            override fun onClose() = closeFolder()
            override fun onCloseDone() = finishCloseFolder()
        }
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
                snapshot?.cells?.getOrNull(modelPage(page))?.getOrNull(cell)?.let { launch(it, workspace.pages[page], cell) }
            }

            override fun onPageChanged(page: Int, offset: Float) {
                dots.position = offset
            }

            override fun onCellLongPress(page: Int, cell: Int, x: Float, y: Float): Boolean {
                val item = snapshot?.cells?.getOrNull(modelPage(page))?.getOrNull(cell) ?: return false
                val sp = spec ?: return false
                val sc = Design.scale(this@Launcher)
                val l = sp.cellLeft(cell % sp.cols) * sc
                val t = sp.cellTop(cell / sp.cols) * sc
                startDrag(DragState(item, WorkspaceModel.Loc(org.smartiscan.launcher.model.Container.DESKTOP, modelPage(page), cell), cell, x - l, y - t), x, y)
                workspace.pages[page].liftedCell = cell
                return true
            }
        }
        val dockLongPress = Runnable {
            val slot = dock.slotAt(dockDownX)
            val item = snapshot?.dock?.getOrNull(slot) ?: return@Runnable
            val sp = spec ?: return@Runnable
            dockLongPressed = true
            // grab the dock icon by the centre of a cell sized brick
            val sc = Design.scale(this)
            val loc = IntArray(2).also { dock.getLocationInWindow(it) }
            val x = dockDownX
            val y = dockDownY + loc[1]
            startDrag(
                DragState(item, WorkspaceModel.Loc(org.smartiscan.launcher.model.Container.DOCK, 0, slot), slot,
                    sp.cellWidth * sc / 2, sp.cellHeight * sc / 2), x, y,
            )
            dock.hidden = item
        }
        dock.setOnTouchListener { v, e ->
            dockVelocity.addMovement(e)
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    dockVelocity.clear()
                    dockVelocity.addMovement(e)
                    dockDownX = e.x; dockDownY = e.y; dockLongPressed = false
                    v.postDelayed(dockLongPress, android.view.ViewConfiguration.getLongPressTimeout().toLong())
                }
                android.view.MotionEvent.ACTION_MOVE ->
                    if (kotlin.math.abs(e.x - dockDownX) > 20 || kotlin.math.abs(e.y - dockDownY) > 20) v.removeCallbacks(dockLongPress)
                android.view.MotionEvent.ACTION_UP -> {
                    v.removeCallbacks(dockLongPress)
                    if (!dockLongPressed && dockFling(e)) return@setOnTouchListener true
                    if (inOverview && dock.onGear(e.x)) onGearTap()
                    else if (!dockLongPressed) snapshot?.dock?.getOrNull(dock.slotAt(e.x))?.let { launch(it, v, -1) }
                }
                android.view.MotionEvent.ACTION_CANCEL -> v.removeCallbacks(dockLongPress)
            }
            true
        }
        setContentView(root)
        homeSnapshot.onCreate()
        org.smartiscan.launcher.recents.HomeSnapshotProvider.iconFinder = { pkg ->
            findIconOnScreen(android.content.ComponentName(pkg, ""))?.rect
        }
        ThemeManager.from(this).addListener(mainExecutor, themeListener)
        registerReceiver(wallpaperReceiver, android.content.IntentFilter(android.content.Intent.ACTION_WALLPAPER_CHANGED), RECEIVER_EXPORTED)
        statusBarColor.update()
        // protected broadcast, only the system sends it
        registerReceiver(screenOff, android.content.IntentFilter(android.content.Intent.ACTION_SCREEN_OFF), RECEIVER_EXPORTED)
        registerReceiver(userPresent, android.content.IntentFilter(android.content.Intent.ACTION_USER_PRESENT), RECEIVER_EXPORTED)
        registerReceiver(dateChanged, android.content.IntentFilter().apply {
            addAction(android.content.Intent.ACTION_DATE_CHANGED)
            addAction(android.content.Intent.ACTION_TIME_CHANGED)
            addAction(android.content.Intent.ACTION_TIMEZONE_CHANGED)
        }, RECEIVER_EXPORTED)
        val grid = LauncherSettings.grid(contentResolver)
        app.model.addListener(listener)
        app.model.start(grid, dockSlots(grid))
    }

    override fun onResume() {
        super.onResume()
        homeOnTop = true
        org.smartiscan.launcher.theme.ThemeSwitch.onHome(this, root)
        // A11 CalendarView.f: a date change while away shows without the flip
        onDateChanged(false)
        val grid = LauncherSettings.grid(contentResolver)
        val tr = LauncherSettings.transparent(contentResolver)
        if (tr != transparent) {
            transparent = tr
            relayout()
        } else {
            updateDockBlur()
        }
        app.model.start(grid, dockSlots(grid))
        statusBarColor.update()
        homeSnapshot.onResume()
    }

    override fun onPause() {
        super.onPause()
        homeSnapshot.onPause()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        homeOnTop = false
        if (unlockAnimator == null && unlockPlayer != null) endUnlock()
    }

    override fun onStop() {
        super.onStop()
        // left while the screen is on: another app is on top (a locked screen keeps us as the home)
        if (getSystemService(android.os.PowerManager::class.java)?.isInteractive == true &&
            getSystemService(android.app.KeyguardManager::class.java)?.isKeyguardLocked != true) homeOnTop = false
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && unlockPending) {
            unlockPending = false
            // A11 plays it as the keyguard goes; a desktop that shows only later (an app opened first, back
            // from recents) must not replay the unlock
            if (android.os.SystemClock.uptimeMillis() - unlockPendingSince <= UNLOCK_PENDING_MS) playUnlock() else endUnlock()
        }
    }

    override fun onDestroy() {
        homeSnapshot.onDestroy()
        org.smartiscan.launcher.recents.HomeSnapshotProvider.iconFinder = null
        app.model.removeListener(listener)
        ThemeManager.from(this).removeListener(themeListener)
        unregisterReceiver(wallpaperReceiver)
        unregisterReceiver(screenOff)
        unregisterReceiver(userPresent)
        unregisterReceiver(dateChanged)
        unlockAnimator?.cancel()
        super.onDestroy()
    }

    // ------------------------------------------------------------------ page overview (A11 MENU key)

    override fun onKeyDown(keyCode: Int, event: android.view.KeyEvent): Boolean {
        if (keyCode == android.view.KeyEvent.KEYCODE_MENU && drag == null) {
            when {
                inEdit -> leaveEdit()
                inOverview -> exitOverview(modelPage(workspace.currentPage))
                else -> enterOverview()
            }
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        homeContract.onHomeIntent(intent)
        // the theme picker comes back here to finish the switch on the desktop (A11 ThemeChangeHandler)
        if (org.smartiscan.launcher.theme.ThemeSwitch.onHome(this, root)) {
            if (inEdit) leaveEdit()
            if (inOverview) exitOverview(modelPage(workspace.currentPage))
            return
        }
        // HOME while the overview is open goes back to the desktop
        closeFolder()
        if (inEdit) leaveEdit()
        if (inOverview) exitOverview(modelPage(workspace.currentPage))
    }

    /** A11 Cubic.OUT, interpolator 14. */
    private fun cubicOut(t: Float): Float { val f = t - 1f; return f * f * f + 1f }

    private var dockTransAnimator: android.animation.ValueAnimator? = null

    /** Dock icon scale/gear fade in step with the overview transition (A11 REDUCE/REVERT_DOCK_VIEW_SIZE). */
    private fun animateDockTrans(from: Float, to: Float, onEnd: () -> Unit = {}) {
        dockTransAnimator?.cancel()
        dockTransAnimator = android.animation.ValueAnimator.ofFloat(from, to).apply {
            duration = OVERVIEW_TRANS_MS
            interpolator = android.animation.TimeInterpolator { cubicOut(it) }
            addUpdateListener { dock.transQ = it.animatedValue as Float; dock.invalidate() }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    dock.transQ = -1f
                    dock.invalidate()
                    onEnd()
                }
            })
            start()
        }
    }

    private fun enterOverview() {
        if (snapshot == null || spec == null) return
        endUnlock()
        inOverview = true
        overviewView.firstPage = modelPage(workspace.currentPage) / overviewView.perScreen * overviewView.perScreen
        dock.gear = true
        relayout()
        if (LauncherSettings.transitionAnim(contentResolver)) {
            // A11 C1136q: the desktop pages fly into their tiles over 280 ms Cubic.OUT
            overviewView.visibility = View.VISIBLE
            overviewView.startEnter(modelPage(workspace.currentPage))
            workspace.visibility = View.INVISIBLE
            dots.visibility = View.INVISIBLE
            animateDockTrans(0f, 1f)
        } else {
            workspace.visibility = View.INVISIBLE
            dots.visibility = View.INVISIBLE
            overviewView.visibility = View.VISIBLE
        }
    }

    /** [page]: model page; a hidden or locked page is not on the desktop, the nearest open page before it is shown. */
    private fun exitOverview(page: Int) {
        if (overviewView.floatPage >= 0) {
            overviewView.dropFloat()
            onFloatClosed()
        }
        inOverview = false
        val desk = deskPages.indexOfLast { it <= page }.coerceAtLeast(0)
        if (LauncherSettings.transitionAnim(contentResolver)) {
            workspace.setPage(desk)
            overviewView.startExit(deskPages.getOrElse(desk) { page })
            workspace.visibility = View.INVISIBLE
            dots.visibility = View.INVISIBLE
            relayout()
            animateDockTrans(1f, 0f) {
                if (!inOverview) dock.gear = false
                relayout()
            }
            // the tiles land exactly on the desktop; swap after the 280 ms settle (margin for a frame)
            overviewView.postDelayed({
                if (!inOverview) {
                    overviewView.finishTransition()
                    overviewView.visibility = View.GONE
                    workspace.visibility = View.VISIBLE
                    relayout()
                }
            }, OVERVIEW_TRANS_MS + 40)
        } else {
            overviewView.visibility = View.GONE
            workspace.visibility = View.VISIBLE
            dock.gear = false
            workspace.setPage(desk)
            relayout()
        }
    }

    // ------------------------------------------------------------------ edit mode (A11: the overview gear)

    private fun onGearTap() = enterEdit()

    private fun enterEdit() {
        if (!inOverview) return
        inEdit = true
        selected.clear()
        overviewView.editMode = true
        dock.visibility = View.INVISIBLE
        toolbar.mode = org.smartiscan.launcher.ui.EditToolbar.Mode.TOOLS
        toolbar.visibility = View.VISIBLE
        topLabel.visibility = View.VISIBLE
        window.insetsController?.hide(WindowInsets.Type.statusBars())
        if (!getPreferences(MODE_PRIVATE).getBoolean("multiselect_notice", false)) {
            android.widget.Toast.makeText(this, R.string.multiselect_first_notice, android.widget.Toast.LENGTH_LONG).show()
            getPreferences(MODE_PRIVATE).edit().putBoolean("multiselect_notice", true).apply()
        }
        relayout()
        updateEditViews()
    }

    private fun leaveEdit() {
        if (previewSort != null) endSortPreview(false)
        inEdit = false
        selected.clear()
        overviewView.editMode = false
        overviewView.selected = emptySet()
        toolbar.visibility = View.GONE
        topLabel.visibility = View.GONE
        dock.visibility = View.VISIBLE
        window.insetsController?.show(WindowInsets.Type.statusBars())
        relayout()
    }

    private fun appCount(): Int = snapshot?.cells?.sumOf { page -> page.count { it != null && it !is Item.Folder } } ?: 0

    private fun updateEditViews() {
        overviewView.selected = selected.toSet()
        topLabel.text = when {
            selectionDrag -> getString(R.string.selected_back)
            previewSort != null -> getString(when (previewSort!!) {
                SortKind.USAGE -> R.string.sort_preview_usage
                SortKind.COLOR -> R.string.sort_preview_color
                SortKind.INSTALL -> R.string.sort_preview_install
                SortKind.CATEGORY -> R.string.sort_preview_category
            })
            else -> getString(R.string.multi_select_in_mode, selected.size, appCount())
        }
    }

    private fun onToolbar(b: org.smartiscan.launcher.ui.EditToolbar.Button) {
        when (b) {
            org.smartiscan.launcher.ui.EditToolbar.Button.GEAR -> leaveEdit()
            org.smartiscan.launcher.ui.EditToolbar.Button.SORT_USAGE -> startSortPreview(SortKind.USAGE)
            org.smartiscan.launcher.ui.EditToolbar.Button.SORT_COLOR -> startSortPreview(SortKind.COLOR)
            org.smartiscan.launcher.ui.EditToolbar.Button.SORT_INSTALL -> startSortPreview(SortKind.INSTALL)
            org.smartiscan.launcher.ui.EditToolbar.Button.SORT_CATEGORY -> startSortPreview(SortKind.CATEGORY)
            org.smartiscan.launcher.ui.EditToolbar.Button.CANCEL -> endSortPreview(false)
            org.smartiscan.launcher.ui.EditToolbar.Button.CONFIRM -> endSortPreview(true)
            else -> {}
        }
    }

    /** A11 sort: preview first (TODO(verify): the A11 flip animation), confirm applies, cancel goes back. */
    private fun startSortPreview(kind: SortKind) {
        val s = snapshot ?: return
        previewSort = kind
        val sorted = s.cells.flatten().filterNotNull().sortedWith(Sorts.comparator(this, kind))
        val per = s.grid.cells
        overviewView.cells = sorted.chunked(per).map { page -> List(per) { page.getOrNull(it) } }.ifEmpty { listOf(List(per) { null }) }
        overviewView.invalidate()
        toolbar.mode = org.smartiscan.launcher.ui.EditToolbar.Mode.PREVIEW
        updateEditViews()
    }

    private fun endSortPreview(apply: Boolean) {
        val kind = previewSort ?: return
        previewSort = null
        if (apply) app.model.sortDesktop(Sorts.comparator(this, kind))
        toolbar.mode = org.smartiscan.launcher.ui.EditToolbar.Mode.TOOLS
        bind()
        updateEditViews()
    }

    private fun startSelectionDrag(first: Item, x: Float, y: Float) {
        val osp = overviewSpec ?: return
        val sc = Design.scale(this)
        selectionDrag = true
        // dragged like a desktop cell, at overview size (TODO(verify): A11 shows the selection as a stack)
        drag = DragState(first, WorkspaceModel.Loc(org.smartiscan.launcher.model.Container.DESKTOP, first.page, first.cell),
            first.cell, osp.cellWidth * sc / 2, osp.cellHeight * sc / 2)
        dragLayer.spec = osp
        dragLayer.pageSpec = spec
        dragLayer.bare = true
        dragLayer.item = first
        dragLayer.textureIndex = first.cell
        dragLayer.showTrash = false
        overviewView.lifted = selected.toSet()
        toolbar.mode = org.smartiscan.launcher.ui.EditToolbar.Mode.DRAG
        root.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        updateEditViews()
        dragLayer.cellX = x - osp.cellWidth * sc / 2
        dragLayer.cellY = y - osp.cellHeight * sc / 2
        dragLayer.invalidate()
    }

    private fun moveSelection(x: Float, y: Float) {
        overviewView.hoverPage = overviewView.pageAt(x, y)
        val loc = IntArray(2).also { toolbar.getLocationInWindow(it) }
        toolbar.hover = toolbar.buttonAt(x, y - loc[1])
    }

    private fun endSelectionDrag(x: Float, y: Float, cancel: Boolean) {
        selectionDrag = false
        val loc = IntArray(2).also { toolbar.getLocationInWindow(it) }
        val b = if (cancel) null else toolbar.buttonAt(x, y - loc[1])
        val page = if (cancel) -1 else overviewView.pageAt(x, y)
        val ids = selected.toList()
        val s = snapshot
        when {
            b == org.smartiscan.launcher.ui.EditToolbar.Button.TRASH -> confirmUninstallMany(ids)
            b == org.smartiscan.launcher.ui.EditToolbar.Button.FOLDER -> confirmCreateFolder(ids)
            page >= 0 && s != null -> {
                app.model.moveToPage(ids, page)
                selected.clear()
            }
        }
        overviewView.hoverPage = -1
        overviewView.lifted = emptySet()
        toolbar.hover = null
        toolbar.mode = org.smartiscan.launcher.ui.EditToolbar.Mode.TOOLS
        dragLayer.item = null
        dragLayer.bare = false
        dragLayer.spec = spec
        dragLayer.invalidate()
        updateEditViews()
    }

    private fun itemsOf(ids: List<Long>): List<Item> {
        val all = (snapshot?.cells?.flatten() ?: emptyList()) + (snapshot?.dock ?: emptyList())
        return ids.mapNotNull { id -> all.firstOrNull { it?.id == id } }
    }

    private fun confirmCreateFolder(ids: List<Long>) {
        val items = itemsOf(ids)
        val members = items.filter { it !is Item.Folder }
        if (members.size < 2) {
            android.widget.Toast.makeText(this, R.string.create_folder_too_few, android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        org.smartiscan.ui.app.AlertDialog.Builder(this)
            .setTitle(R.string.create_folder_title)
            .setMessage(getString(if (members.size < items.size) R.string.create_folder_message_with_folder else R.string.create_folder_message,
                members.first().title, members.size))
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.ok) { _, _ ->
                app.model.createFolder(ids, getString(R.string.folder_name))
                selected.clear()
                updateEditViews()
            }
            .show()
    }

    private fun confirmUninstallMany(ids: List<Long>) {
        val pkgs = itemsOf(ids).filterIsInstance<Item.App>().map { it.component.packageName }.distinct().filter { pkg ->
            try {
                packageManager.getApplicationInfo(pkg, 0).flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM == 0
            } catch (e: Exception) {
                false
            }
        }
        if (pkgs.isEmpty()) {
            android.widget.Toast.makeText(this, R.string.uninstall_system_app, android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        org.smartiscan.ui.app.AlertDialog.Builder(this)
            .setMessage(R.string.multi_uninstall_message)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.uninstall_confirm) { _, _ -> pkgs.forEach { uninstall(it) }; selected.clear(); updateEditViews() }
            .show()
    }

    private fun editPageTitle(page: Int) {
        if (page >= (snapshot?.pages?.size ?: 0)) return
        org.smartiscan.launcher.ui.EditTitleDialog.show(this, skin, R.string.page_title_dialog,
            snapshot?.pages?.getOrNull(page)?.title ?: "") { app.model.setPageTitle(page, it) }
    }

    private val dockVelocity: android.view.VelocityTracker = android.view.VelocityTracker.obtain()

    /**
     * A11 Dock.onTouchEvent: a horizontal fling (more across than up or down, faster than 600 design px/s)
     * opens the page overview or goes back to the desktop (direction: launcher_switching_orientation);
     * a fling the other way bounces the pages (A11 Workspace x0/w0).
     */
    private fun dockFling(e: android.view.MotionEvent): Boolean {
        if (inEdit || drag != null || overviewView.floatPage >= 0) return false
        if (kotlin.math.abs(e.x - dockDownX) <= kotlin.math.abs(e.y - dockDownY)) return false
        dockVelocity.computeCurrentVelocity(1000)
        val vx = dockVelocity.xVelocity / Design.scale(this)
        if (kotlin.math.abs(vx) <= DOCK_FLING) return false
        val forward = (vx > 0) == (android.provider.Settings.Secure.getInt(contentResolver, LauncherSettings.SWITCHING_ORIENTATION, 0) == 0)
        when {
            !inOverview && forward -> enterOverview()
            inOverview && !forward -> exitOverview(modelPage(workspace.currentPage))
            else -> {
                // A11 C1073g w0/x0: a fling that would leave the current mode bounces back;
                // the fling is a gesture either way, it must not launch the app under the finger
                dockBounce(inOverview)
            }
        }
        return true
    }

    private var bounceAnimator: android.animation.ValueAnimator? = null

    /**
     * A11 w0/x0: single-page mode scales the page 1 -> 1.03 (100 ms) and back (300 ms), Cubic.OUT;
     * the overview scales its tiles to 0.97 (the 3% inward translation of the tiles not copied).
     */
    private fun dockBounce(overview: Boolean) {
        if (!LauncherSettings.transitionAnim(contentResolver)) return
        bounceAnimator?.cancel()
        val target = (if (overview) overviewView else workspace) as View
        val amp = if (overview) -0.03f else 0.03f
        target.pivotX = target.width / 2f
        target.pivotY = target.height / 2f
        bounceAnimator = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = BOUNCE_MS
            interpolator = null
            addUpdateListener {
                val t = it.animatedValue as Float
                val phase = if (t < 0.25f) cubicOut(t / 0.25f) else 1f - cubicOut((t - 0.25f) / 0.75f)
                val k = 1f + amp * phase
                target.scaleX = k
                target.scaleY = k
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    target.scaleX = 1f
                    target.scaleY = 1f
                }
            })
            start()
        }
    }

    // ------------------------------------------------------------------ pinch (A11 GestureDetector C1286g0)

    private class Sample(val t: Long, val ids: IntArray, val xs: FloatArray, val ys: FloatArray)
    private val pinchSamples = ArrayDeque<Sample>()
    private var pinchConsumed = false

    /**
     * A11 C1286g0.f: over the last 800 ms the fingers' moves along their direction from the centre are
     * summed; beyond pinch_scale_threshold (200 design px) together opens the page overview, apart goes back.
     */
    override fun dispatchTouchEvent(e: android.view.MotionEvent): Boolean {
        when (e.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> { pinchSamples.clear(); pinchConsumed = false }
            android.view.MotionEvent.ACTION_POINTER_DOWN, android.view.MotionEvent.ACTION_MOVE -> if (e.pointerCount >= 2 && !pinchConsumed) {
                val n = e.pointerCount
                pinchSamples.addLast(Sample(e.eventTime, IntArray(n) { e.getPointerId(it) }, FloatArray(n) { e.getX(it) }, FloatArray(n) { e.getY(it) }))
                while (pinchSamples.size > 1 && e.eventTime - pinchSamples.first().t > PINCH_WINDOW_MS) pinchSamples.removeFirst()
                val v = pinchAmount() / Design.scale(this)
                val toOverview = v < -PINCH_THRESHOLD && !inOverview && drag == null && folderView.visibility != View.VISIBLE
                val toDesktop = v > PINCH_THRESHOLD && inOverview && !inEdit && overviewView.floatPage < 0
                if (toOverview || toDesktop) {
                    pinchConsumed = true
                    // the views lose this gesture
                    val cancel = android.view.MotionEvent.obtain(e).apply { action = android.view.MotionEvent.ACTION_CANCEL }
                    super.dispatchTouchEvent(cancel)
                    cancel.recycle()
                    if (toOverview) enterOverview() else exitOverview(modelPage(workspace.currentPage))
                    return true
                }
            }
        }
        if (pinchConsumed) return true
        return dispatchDrag(e)
    }

    /** Sum of the fingers' outward moves (minus the centre's move) between consecutive samples, px. */
    private fun pinchAmount(): Float {
        var sum = 0f
        var prev: Sample? = null
        for (s in pinchSamples) {
            val p = prev
            prev = s
            if (p == null) continue
            val common = p.ids.filter { id -> id in s.ids }
            if (common.size < 2) continue
            fun at(x: Sample, id: Int) = x.ids.indexOf(id)
            val pcx = common.map { p.xs[at(p, it)] }.average().toFloat()
            val pcy = common.map { p.ys[at(p, it)] }.average().toFloat()
            val scx = common.map { s.xs[at(s, it)] }.average().toFloat()
            val scy = common.map { s.ys[at(s, it)] }.average().toFloat()
            for (id in common) {
                val rx = p.xs[at(p, id)] - pcx
                val ry = p.ys[at(p, id)] - pcy
                val len = kotlin.math.hypot(rx, ry).takeIf { it > 0f } ?: continue
                val mx = (s.xs[at(s, id)] - scx) - rx
                val my = (s.ys[at(s, id)] - scy) - ry
                sum += (mx * rx + my * ry) / len
            }
        }
        return sum
    }

    private var dockDownX = 0f
    private var dockDownY = 0f
    private var dockLongPressed = false

    // ------------------------------------------------------------------ drag (A11 long press)

    /** Status bar height used by the layout, px: the desktop moves up by it while dragging (A11). */
    private fun liftShift(): Float = (spec?.statusBar ?: 0) * Design.scale(this)

    private fun startDrag(d: DragState, x: Float, y: Float) {
        drag = d
        performHapticFeedbackCompat()
        val shift = liftShift()
        // A11 hides the status bar while an icon is lifted (not the navigation bar: that would bring up
        // the system's full screen hint)
        window.insetsController?.hide(WindowInsets.Type.statusBars())
        scene.animate().translationY(-shift).setDuration(LIFT_MS).start()
        dock.dragMode = true
        dragLayer.item = d.item
        dragLayer.textureIndex = d.textureIndex
        dragLayer.showTrash = true
        moveDrag(x, y)
    }

    private fun performHapticFeedbackCompat() {
        root.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
    }

    private fun moveDrag(x: Float, y: Float) {
        val d = drag ?: return
        dragLayer.cellX = x - d.grabX
        dragLayer.cellY = y - d.grabY
        dragLayer.overTrash = dragLayer.inTrash(x, y)
        // hold at a side edge to change page (TODO(verify) A11 delay and edge width)
        val edge = EDGE * Design.scale(this)
        val dir = when {
            x < edge -> -1
            x > root.width - edge -> 1
            else -> 0
        }
        val now = android.os.SystemClock.uptimeMillis()
        if (dir != d.edgeDir) {
            d.edgeDir = dir
            d.edgeSince = now
        } else if (dir != 0 && now - d.edgeSince > EDGE_HOLD_MS) {
            val target = workspace.currentPage + dir
            if (target >= workspace.childCount && workspace.pages.lastOrNull()?.cells?.any { it != null } == true) app.model.addEmptyPage()
            workspace.snapTo(target)
            d.edgeSince = now
        }
        dragLayer.invalidate()
    }

    private fun endDrag(x: Float, y: Float, cancel: Boolean) {
        val d = drag ?: return
        drag = null
        val shift = liftShift()
        if (!cancel) {
            val sp = spec
            val sc = Design.scale(this)
            when {
                dragLayer.inTrash(x, y) -> confirmUninstall(d.item)
                sp != null && y + shift >= sp.dockTop * sc -> {
                    app.model.move(d.from, WorkspaceModel.Loc(org.smartiscan.launcher.model.Container.DOCK, 0, dock.dropSlot(x)))
                }
                else -> {
                    val page = workspace.currentPage
                    val cx = dragLayer.cellX + (sp?.cellWidth ?: 0f) * sc / 2
                    val cy = dragLayer.cellY + (sp?.cellHeight ?: 0f) * sc / 2 + shift
                    val cell = workspace.pages.getOrNull(page)?.cellAt(cx, cy) ?: -1
                    if (cell >= 0) app.model.move(d.from, WorkspaceModel.Loc(org.smartiscan.launcher.model.Container.DESKTOP, modelPage(page), cell))
                }
            }
        }
        app.model.trimPages()
        workspace.pages.forEach { it.liftedCell = -1 }
        dock.hidden = null
        dock.dragMode = false
        dragLayer.item = null
        dragLayer.showTrash = false
        dragLayer.overTrash = false
        dragLayer.invalidate()
        scene.animate().translationY(0f).setDuration(LIFT_MS).start()
        window.insetsController?.show(WindowInsets.Type.statusBars())
    }

    /** Touches while an item or a selection is dragged go to the drag (A11 DragLayer), the rest to the views. */
    private fun dispatchDrag(ev: android.view.MotionEvent): Boolean {
        if (drag == null) return super.dispatchTouchEvent(ev)
        if (selectionDrag) {
            val d = drag!!
            when (ev.actionMasked) {
                android.view.MotionEvent.ACTION_MOVE -> {
                    dragLayer.cellX = ev.x - d.grabX; dragLayer.cellY = ev.y - d.grabY; dragLayer.invalidate()
                    moveSelection(ev.x, ev.y)
                }
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                    drag = null
                    endSelectionDrag(ev.x, ev.y, ev.actionMasked == android.view.MotionEvent.ACTION_CANCEL)
                    super.dispatchTouchEvent(android.view.MotionEvent.obtain(ev).apply { action = android.view.MotionEvent.ACTION_CANCEL })
                }
            }
            return true
        }
        when (ev.actionMasked) {
            android.view.MotionEvent.ACTION_MOVE -> moveDrag(ev.x, ev.y)
            android.view.MotionEvent.ACTION_UP -> endDrag(ev.x, ev.y, false)
            android.view.MotionEvent.ACTION_CANCEL -> endDrag(ev.x, ev.y, true)
        }
        // let the views see the end of the gesture
        if (ev.actionMasked == android.view.MotionEvent.ACTION_UP || ev.actionMasked == android.view.MotionEvent.ACTION_CANCEL) {
            super.dispatchTouchEvent(android.view.MotionEvent.obtain(ev).apply { action = android.view.MotionEvent.ACTION_CANCEL })
        }
        return true
    }

    private fun confirmUninstall(item: Item) {
        if (item !is Item.App) return
        val pkg = item.component.packageName
        val info = try {
            packageManager.getApplicationInfo(pkg, 0)
        } catch (e: Exception) {
            return
        }
        val system = info.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM != 0
        if (system) {
            android.widget.Toast.makeText(this, R.string.uninstall_system_app, android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        org.smartiscan.ui.app.AlertDialog.Builder(this)
            .setMessage(getString(R.string.uninstall_app_message, item.title))
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.uninstall_confirm) { _, _ -> uninstall(pkg) }
            .show()
    }

    private fun uninstall(pkg: String) {
        val pi = android.app.PendingIntent.getBroadcast(
            this, 0, android.content.Intent("org.smartiscan.launcher.UNINSTALLED").setPackage(packageName),
            android.app.PendingIntent.FLAG_IMMUTABLE,
        )
        packageManager.packageInstaller.uninstall(pkg, pi.intentSender)
    }

    private fun dockSlots(grid: GridMode) = LauncherSettings.dockSlots(grid)

    private fun onThemeChanged() {
        painter.icons.clear()
        relayout()
        backdrop.onWallpaperChanged()
        updateDockBlur(force = true)
        statusBarColor.update()
    }

    private val dockBlur by lazy { WallpaperBlur(this) { dock.invalidate() } }
    private var dockBlurKey: String? = null

    /**
     * Transparent cells with the wallpaper blur switch on (A11 isTransWallpaperBlur): the dock shows the blurred
     * wallpaper; computed again when the wallpaper, the theme or the screen size changes.
     */
    private fun updateDockBlur(force: Boolean = false) {
        val on = transparent && LauncherSettings.wallpaperBlur(contentResolver) && root.width > 0
        if (!on) {
            dockBlurKey = null
            dockBlur.clear()
            dock.blur = null
            return
        }
        val sigma = WallpaperBlur.SIGMA_TRANSPARENT * Design.scale(this)
        val key = "${root.width}x${root.height}"
        if (force || key != dockBlurKey) {
            dockBlurKey = key
            dockBlur.update(root.width, root.height, sigma)
        }
        dock.blur = dockBlur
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
        val ov = LauncherSettings.overview(contentResolver, s.grid)
        val osp = LayoutSpec.create(app.tables, windowH, statusH, s.grid, ov, transparent)
        overviewSpec = osp
        overviewView.spec = osp; overviewView.pageSpec = sp; overviewView.overview = ov
        overviewView.scale = scale; overviewView.transparent = transparent; overviewView.grid = s.grid
        // A11 FloatPageNode: float_page_*_scale_need_div_2 / 2 - 0.1; the 81 overview grows like the 36 one
        var fx = (osp.values["float_page_x_scale_need_div_2"] ?: 3) / 2f - 0.1f
        var fy = (osp.values["float_page_y_scale_need_div_2"] ?: 3) / 2f - 0.1f
        if (ov == org.smartiscan.launcher.layout.Overview.O81) {
            val o36 = LayoutSpec.create(app.tables, windowH, statusH, s.grid, org.smartiscan.launcher.layout.Overview.O36, transparent)
            fx *= o36.pageWidth / osp.pageWidth
            fy *= o36.pageHeight / osp.pageHeight
        }
        overviewView.floatScaleX = fx
        overviewView.floatScaleY = fy
        // A11: the centre of the window (the whole screen), the scene being moved up by the status bar
        overviewView.floatCenterY = h / 2f
        val dockSpec = if (inOverview) osp else sp
        painter.configure(sp, scale)
        val gaussian = skin.gaussian && !transparent
        backdrop.windowHeight = h - navPx
        // the backdrop reaches below the screen so the lifted desktop (moved up by the status bar) stays covered
        (backdrop.layoutParams as FrameLayout.LayoutParams).height = h + (sp.statusBar * scale).roundToInt()
        val debug = android.provider.Settings.Secure.getInt(contentResolver, "smartiscan_launcher_debug_blur", 0)
        backdrop.blurRadius = (if (debug > 0) debug.toFloat() else BLUR_RADIUS) * scale
        backdrop.mode = when {
            transparent -> Backdrop.Mode.NONE
            gaussian -> Backdrop.Mode.BLURRED_WALLPAPER
            else -> Backdrop.Mode.TEXTURE
        }
        backdrop.invalidate()
        updateDockBlur()
        (dock.layoutParams as FrameLayout.LayoutParams).apply {
            height = (dockSpec.dockHeight * scale).roundToInt()
            topMargin = (dockSpec.dockTop * scale).roundToInt()
        }.also { dock.layoutParams = it }
        val dotsH = (sp.f("dot_height") * scale).roundToInt() * 3
        (dots.layoutParams as FrameLayout.LayoutParams).apply {
            height = dotsH
            topMargin = ((sp.dockTop + DOTS_BELOW_DOCK_TOP) * scale).roundToInt() - dotsH / 2
        }.also { dots.layoutParams = it }
        dock.spec = dockSpec; dock.pageSpec = sp; dock.scale = scale
        (toolbar.layoutParams as FrameLayout.LayoutParams).apply {
            height = (osp.dockHeight * scale).roundToInt()
            topMargin = (osp.dockTop * scale).roundToInt()
        }.also { toolbar.layoutParams = it }
        toolbar.spec = osp; toolbar.scale = scale
        (topLabel.layoutParams as FrameLayout.LayoutParams).apply {
            height = (osp.statusBar * scale).roundToInt()
        }.also { topLabel.layoutParams = it }; dock.transparent = transparent; dock.grid = s.grid
        dots.spec = sp; dots.scale = scale
        dragLayer.spec = sp; dragLayer.scale = scale; dragLayer.transparent = transparent; dragLayer.grid = s.grid
        dragLayer.windowHeight = h - navPx
        bind()
    }


    /** Desktop page i shows model page deskPages[i]: A11 keeps hidden and locked pages off the desktop. */
    private var deskPages = intArrayOf()

    // ------------------------------------------------------------------ hidden / locked pages (A11 PageTitleView)

    /** A11 C1086t.J: locked pages were verified since the screen was last locked (reset on screen off). */
    private var pagesVerified = false
    private val screenOff = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: android.content.Context, i: android.content.Intent) {
            pagesVerified = false
            armUnlock()
        }
    }

    // ------------------------------------------------------------------ live calendar icon (A11 CalendarView)

    private val dateChanged = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: android.content.Context, i: android.content.Intent) =
            onDateChanged(homeOnTop && hasWindowFocus() && !inOverview && folderView.visibility != View.VISIBLE)
    }

    /** A11 CalendarView.k/l: the page flips when the date changes while the desktop shows. */
    private fun onDateChanged(animate: Boolean) {
        if (!painter.calendar.update(animate, android.os.SystemClock.uptimeMillis())) return
        android.util.Log.d(TAG, "calendar day ${painter.calendar.day}, flip $animate")
        workspace.pages.forEach { it.invalidate() }
        dock.invalidate()
        overviewView.invalidate()
        folderView.invalidate()
    }

    // ------------------------------------------------------------------ unlock animation (A11 UnlockAnimationXML)

    /** We are the app on top (A11 isHome when the keyguard comes). */
    private var homeOnTop = false
    private var unlockPlayer: org.smartiscan.launcher.ui.UnlockPlayer? = null
    private var unlockPending = false
    private var unlockPendingSince = 0L
    private var unlockAnimator: android.animation.ValueAnimator? = null

    private val userPresent = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: android.content.Context, i: android.content.Intent) {
            if (unlockPlayer == null) return
            // A11 USER_PRESENT / keyguard_to_dismiss: play if the desktop shows, else drop the prepared state
            when {
                !homeOnTop -> endUnlock()
                hasWindowFocus() -> playUnlock()
                else -> { unlockPending = true; unlockPendingSince = android.os.SystemClock.uptimeMillis() }
            }
        }
    }

    /** A theme array, the _light one first on gaussian themes (A11 initGaussianTheme). */
    private fun unlockArray(name: String): IntArray {
        if (skin.gaussian) skin.ints("${name}_light", IntArray(0)).takeIf { it.isNotEmpty() }?.let { return it }
        return skin.ints(name, IntArray(0))
    }

    /**
     * A11 C1120a.a(boolean), on the keyguard coming over the desktop: the current page, the dock and the
     * background go to their first state (sunk and dark), to rise when the keyguard goes.
     */
    private fun armUnlock() {
        if (!LauncherSettings.unlockAnim(contentResolver) || !homeOnTop) return
        if (inOverview || folderView.visibility == View.VISIBLE || drag != null || unlockAnimator != null) return
        val s = snapshot ?: return
        val sp = spec ?: return
        val g = app.unlock.grid(s.grid.cells) ?: return
        val n = s.grid.cells
        val p = org.smartiscan.launcher.ui.UnlockPlayer(g, sp.cols, n, sp.cellWidth,
            unlockArray("cell_init_color_for_unlock_animation$n"), unlockArray("dock_init_color_for_unlock_animation$n"),
            unlockArray("background_init_color_for_unlock_animation"), unlockArray("shadow_init_color_for_unlock_animation"))
        unlockPlayer = p
        val page = workspace.pages.getOrNull(workspace.currentPage) ?: return
        // A11 camera: the bricks move in depth towards the centre of the window
        val cx = root.width / 2f
        val cy = (root.height - navPx) / 2f
        val rl = IntArray(2).also { root.getLocationInWindow(it) }
        val pl = IntArray(2).also { page.getLocationInWindow(it) }
        page.unlockPivotX = cx - (pl[0] - rl[0])
        page.unlockPivotY = cy - (pl[1] - rl[1])
        page.unlock = p
        val dl = IntArray(2).also { dock.getLocationInWindow(it) }
        dock.pivotX = cx - (dl[0] - rl[0])
        dock.pivotY = cy - (dl[1] - rl[1])
        dock.setLayerType(View.LAYER_TYPE_HARDWARE, android.graphics.Paint())
        dots.visibility = View.INVISIBLE
        applyUnlockFrame(0f, false)
    }

    private fun applyUnlockFrame(f: Float, ended: Boolean) {
        val p = unlockPlayer ?: return
        val k = p.dockScale(f)
        dock.scaleX = k
        dock.scaleY = k
        dock.setLayerPaint(android.graphics.Paint().apply {
            colorFilter = android.graphics.LightingColorFilter(p.dockColor(f), 0)
        })
        backdrop.tint = p.backgroundColor(f, ended)
    }

    private fun playUnlock() {
        val p = unlockPlayer ?: return
        if (unlockAnimator != null) return
        p.begin(android.os.SystemClock.uptimeMillis())
        workspace.pages.getOrNull(workspace.currentPage)?.invalidate()
        unlockAnimator = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = p.durationMs
            interpolator = null
            addUpdateListener { applyUnlockFrame(p.frame(android.os.SystemClock.uptimeMillis()), false) }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) = endUnlock()
            })
            start()
        }
    }

    /** A11 UnlockAnimationXML.b.f: every node back to normal. */
    private fun endUnlock() {
        unlockPending = false
        unlockAnimator?.let { unlockAnimator = null; it.removeAllListeners(); it.cancel() }
        unlockPlayer = null
        workspace.pages.forEach { it.unlock = null }
        dock.scaleX = 1f
        dock.scaleY = 1f
        dock.setLayerType(View.LAYER_TYPE_NONE, null)
        backdrop.tint = android.graphics.Color.WHITE
        dots.visibility = if (transparent && !inOverview) View.VISIBLE else View.INVISIBLE
    }

    private fun pageEmpty(page: Int) = snapshot?.cells?.getOrNull(page)?.all { it == null } != false

    /**
     * A11 Page.c0 / PageTitleView click: an open page is entered; a hidden page floats over the dimmed
     * overview (A11 FloatPageNode) with its apps usable; a locked page floats once verified.
     */
    private fun overviewPageTap(page: Int) {
        val pg = snapshot?.pages?.getOrNull(page)
        when {
            pg == null || (!pg.hidden && !pg.locked) -> exitOverview(page)
            pg.hidden -> openFloat(page)
            else -> verifyPages { openFloat(page) }
        }
    }

    private fun openFloat(page: Int) {
        if (overviewView.floatPage >= 0) return
        // A11 hides the status bar and moves the scene up by it while a page floats
        window.insetsController?.hide(WindowInsets.Type.statusBars())
        scene.animate().translationY(-liftShift()).setDuration(FLOAT_MS).start()
        overviewView.openFloat(page)
    }

    private fun onFloatClosed() {
        scene.animate().translationY(0f).setDuration(LIFT_MS).start()
        if (!inEdit) window.insetsController?.show(WindowInsets.Type.statusBars())
    }

    /** A11 clickOnEditModeHideIconLogic: open <-> hidden; nothing on empty or locked pages. */
    private fun eyeTap(page: Int) {
        val pg = snapshot?.pages?.getOrNull(page) ?: return
        if (pageEmpty(page) || pg.locked) return
        app.model.setPageFlags(page, hidden = !pg.hidden)
    }

    /**
     * A11 clickOnEditModeLockIconLogic, with the screen lock instead of the Smartisan privacy password:
     * no screen lock -> ask to set one; open -> locked; locked -> open once verified (A11 asks again
     * after the screen was locked). Nothing on empty or hidden pages.
     */
    private fun lockTap(page: Int) {
        val pg = snapshot?.pages?.getOrNull(page) ?: return
        if (pageEmpty(page) || pg.hidden) return
        val km = getSystemService(android.app.KeyguardManager::class.java)
        if (km?.isDeviceSecure != true) {
            if (!pg.locked) askForScreenLock()
            else app.model.setPageFlags(page, locked = false)
            return
        }
        if (!pg.locked) app.model.setPageFlags(page, locked = true)
        else verifyPages { app.model.setPageFlags(page, locked = false) }
    }

    /** A11 LockUtil.showDialog (change_pwd_title / btn_setting): the screen lock settings. */
    private fun askForScreenLock() {
        org.smartiscan.ui.app.AlertDialog.Builder(this)
            .setTitle(R.string.lock_page_title)
            .setMessage(R.string.lock_page_need_screen_lock)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.lock_page_settings) { _, _ ->
                try {
                    startActivity(android.content.Intent(android.app.admin.DevicePolicyManager.ACTION_SET_NEW_PASSWORD))
                } catch (e: android.content.ActivityNotFoundException) {
                    android.util.Log.w(TAG, "no screen lock settings", e)
                }
            }
            .show()
    }

    /** Runs [then] after the user proved the screen lock (biometric or credential), at most once per screen-off. */
    private fun verifyPages(then: () -> Unit) {
        if (pagesVerified) { then(); return }
        val prompt = android.hardware.biometrics.BiometricPrompt.Builder(this)
            .setTitle(getString(R.string.lock_page_verify))
            .setAllowedAuthenticators(android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_STRONG or
                android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL)
            .build()
        prompt.authenticate(android.os.CancellationSignal(), mainExecutor,
            object : android.hardware.biometrics.BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: android.hardware.biometrics.BiometricPrompt.AuthenticationResult) {
                    pagesVerified = true
                    then()
                }
            })
    }

    private fun modelPage(desk: Int): Int = deskPages.getOrElse(desk) { desk }

    private fun bind() {
        val s = snapshot ?: return
        val sp = spec ?: return relayout()
        val scale = Design.scale(this)
        deskPages = s.cells.indices.filter { i -> s.pages.getOrNull(i)?.let { !it.hidden && !it.locked } ?: true }.toIntArray()
        while (workspace.childCount < deskPages.size) workspace.addView(PageView(this, painter, skin))
        while (workspace.childCount > deskPages.size) workspace.removeViewAt(workspace.childCount - 1)
        workspace.pages.forEachIndexed { i, p ->
            p.spec = sp; p.scale = scale; p.transparent = transparent
            p.cells = s.cells[deskPages[i]]
            p.invalidate()
        }
        if (workspace.currentPage >= deskPages.size) workspace.setPage(deskPages.size - 1)
        dock.items = s.dock
        dock.invalidate()
        dots.count = deskPages.size
        dots.visibility = if (transparent && !inOverview) View.VISIBLE else View.INVISIBLE
        folderView.folder?.let { open -> (s.cells.flatten() + s.dock).firstOrNull { it?.id == open.id }.let { f -> if (f is Item.Folder) folderView.folder = f else closeFolder() } }
        overviewView.pages = s.pages
        if (previewSort == null) overviewView.cells = s.cells
        if (inEdit) {
            // the selection keeps only items that still exist
            val ids = s.cells.flatten().mapNotNull { it?.id }.toSet()
            selected.retainAll(ids)
            updateEditViews()
        }
        overviewView.invalidate()
        root.requestLayout()
    }

    private fun openFolder(f: Item.Folder, from: View? = null, cell: Int = -1) {
        val h = root.height
        val scale = Design.scale(this)
        val windowH = ((h - navPx) / scale).roundToInt()
        val forced = android.provider.Settings.Secure.getInt(contentResolver, LauncherSettings.DEBUG_STATUS_BAR, 0)
        val statusH = ((if (forced > 0) forced else statusPx) / scale).roundToInt()
        folderView.spec = LayoutSpec.folder(app.tables, windowH, statusH)
        folderView.scale = scale
        folderView.folder = f
        painter.configure(folderView.spec!!, scale)
        // A11 C1068b: the window grows out of the tapped folder icon — capture the icon geometry
        // before the desktop fades
        if (LauncherSettings.transitionAnim(contentResolver) && from != null) {
            val r = when (from) {
                is org.smartiscan.launcher.ui.PageView -> if (cell >= 0) from.iconRect(cell) else null
                is DockView -> from.iconRect(f)
                else -> null
            }
            if (r != null) {
                val loc = IntArray(2).also { from.getLocationOnScreen(it) }
                val bw = folderView.spec!!.f("folder_bookcase_width") * scale
                folderView.visibility = View.VISIBLE
                folderView.startOpen(loc[0] + (r.left + r.right) / 2, loc[1] + (r.top + r.bottom) / 2, r.width() / bw)
            } else folderView.visibility = View.VISIBLE
        } else folderView.visibility = View.VISIBLE
        showDesktop(false, animate = true)
    }

    /** A11: an open folder hides the desktop cells, dock and dots; only the backdrop stays. */
    private fun showDesktop(show: Boolean, animate: Boolean = false) {
        val a = if (show) 1f else 0f
        val dur = if (animate && LauncherSettings.transitionAnim(contentResolver)) DESKTOP_FADE_MS else 0L
        for (v in listOf(workspace, dock, dots)) {
            v.animate().cancel()
            if (dur > 0) v.animate().alpha(a).setDuration(dur).start() else v.alpha = a
        }
    }

    private fun closeFolder() {
        if (folderView.visibility != View.VISIBLE) return
        if (LauncherSettings.transitionAnim(contentResolver) && folderView.folder != null) {
            // A11: the window shrinks back into the icon; the view is hidden in onCloseDone
            if (!folderView.isAnimating) {
                folderView.startClose()
                showDesktop(true, animate = true)
            }
            return
        }
        finishCloseFolder()
    }

    private fun finishCloseFolder() {
        if (folderView.visibility != View.VISIBLE) return
        folderView.visibility = View.GONE
        folderView.folder = null
        spec?.let { painter.configure(it, Design.scale(this)) }
        showDesktop(true)
    }

    private fun editFolderTitle(f: Item.Folder) {
        // A11: an empty title falls back to folder_name
        org.smartiscan.launcher.ui.EditTitleDialog.show(this, skin, R.string.folder_title_dialog, f.title) {
            app.model.setFolderTitle(f.id, it.ifEmpty { getString(R.string.folder_name) })
        }
    }

    /** A11 C1105m.m9501a: the tapped icon's centre in [from] view px, or null if unknown. */
    private fun launchCenter(item: Item, from: View, cell: Int): IntArray? {
        val r: android.graphics.RectF? = when (from) {
            is org.smartiscan.launcher.ui.PageView -> if (cell >= 0) from.iconRect(cell) else null
            is org.smartiscan.launcher.ui.FolderView -> if (cell >= 0) from.iconRect(cell) else null
            is DockView -> from.iconRect(item)
            else -> null
        }
        if (r != null) return intArrayOf(((r.left + r.right) / 2).roundToInt(), ((r.top + r.bottom) / 2).roundToInt())
        if (from is OverviewView && cell >= 0) return from.floatIconCenter(cell)
        return null
    }

    private fun launch(item: Item, from: View, cell: Int) {
        if (item is Item.Folder) {
            openFolder(item, from, cell)
            return
        }
        // A11 C1105m: one app launch per 500 ms over the whole launcher
        val now = android.os.SystemClock.uptimeMillis()
        if (now - lastLaunchAt < LAUNCH_REJECT_MS) {
            android.util.Log.d(TAG, "launch app reject, time too close")
            return
        }
        val r = Rect()
        from.getGlobalVisibleRect(r)
        // A11 makeScaleUpAnimation(view, x, y, 0, 0): the window grows from the icon centre point;
        // x/y are relative to the source view (A16 adds the view's screen position)
        val options = if (LauncherSettings.transitionAnim(contentResolver)) {
            val c = launchCenter(item, from, cell)
            ActivityOptions.makeScaleUpAnimation(
                from,
                c?.get(0) ?: from.width / 2,
                c?.get(1) ?: from.height / 2,
                0,
                0,
            ).toBundle()
        } else null
        val la = getSystemService(LauncherApps::class.java)
        try {
            when (item) {
                is Item.App -> la.startMainActivity(item.component, item.user, r, options)
                is Item.Shortcut -> la.startShortcut(item.packageName, item.shortcutId, r, options, item.user)
                else -> return
            }
            lastLaunchAt = now
            homeOnTop = false
        } catch (e: Exception) {
            // a disabled or removed shortcut, a missing activity
            android.util.Log.w("SmtLauncher", "cannot start $item", e)
            if (item is Item.Shortcut) android.widget.Toast.makeText(this, R.string.shortcut_unavailable, android.widget.Toast.LENGTH_SHORT).show()
        }
    }


    companion object {
        private const val TAG = "SmtLauncher"
        /** Page dots centre below the top of the dock, design px (A11 measured). */
        const val DOTS_BELOW_DOCK_TOP = 33f
        /** Lift animation, ms. TODO(verify) A11 frames. */
        const val LIFT_MS = 200L
        /** A11 Dock fling threshold, design px/s. */
        const val DOCK_FLING = 600f
        /** A11 C1105m: app launches closer than this are rejected. */
        const val LAUNCH_REJECT_MS = 500L
        /** Desktop fade behind an opening folder, ms (A11 background dim 0.25 s). */
        const val DESKTOP_FADE_MS = 250L
        /** A11 C1136q overview transition, ms. */
        const val OVERVIEW_TRANS_MS = 280L
        /** A11 dock reverse bounce: 100 ms out + 300 ms back. */
        const val BOUNCE_MS = 400L
        /** A11 static timestamp of the last accepted launch. */
        var lastLaunchAt = 0L
        /** A11 pinch_scale_threshold (design px) over the last 800 ms. */
        const val PINCH_THRESHOLD = 200f
        const val PINCH_WINDOW_MS = 800L
        /** A11 FloatPageNode open/close, ms. */
        const val FLOAT_MS = 500L
        /** Side strip that turns the page while dragging, design px, and the hold time. */
        const val EDGE = 60f
        const val EDGE_HOLD_MS = 600L
        /** Blur of the wallpaper for the gaussian themes, design px (RenderEffect radius). Fitted to A11 aero. */
        /** A prepared unlock animation still plays if the desktop gets the focus this soon after USER_PRESENT. */
        private const val UNLOCK_PENDING_MS = 1000L
        const val BLUR_RADIUS = 120f
    }
}
