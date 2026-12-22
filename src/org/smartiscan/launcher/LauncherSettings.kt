package org.smartiscan.launcher

import android.content.ContentResolver
import android.provider.Settings
import org.smartiscan.launcher.layout.GridMode
import org.smartiscan.launcher.layout.Overview

/**
 * Launcher settings in Settings.Secure (A11 kept them in Settings.Global: launcher_mode,
 * multi_block_mode, launcher_grid_theme, ...). Written by the launcher and by Settings (P3.2).
 */
object LauncherSettings {
    /** Cells per page: 9, 12, 16 or 20 (A11 launcher_mode). */
    const val MODE = "smartiscan_launcher_mode"
    /** Page overview: 36/81 (9 grid), 48, 64, 80 (A11 multi_block_mode). */
    const val OVERVIEW = "smartiscan_launcher_overview"
    /** Cell theme: 0 = material (cell textures), 1 = transparent, no textures (A11 launcher_grid_theme; default 1). */
    const val GRID_THEME = "smartiscan_launcher_grid_theme"

    /** Current launcher theme id (A11 Settings.Global launcher_theme), written by the theme picker; DEFAULTS.md. */
    const val THEME = org.smartiscan.themepicker.ThemeActions.THEME_SETTING
    /** Debug: lay out as if the status bar were this many px high (A11 comparisons). 0: real height. */
    const val DEBUG_STATUS_BAR = "smartiscan_launcher_debug_status_bar"

    fun grid(cr: ContentResolver): GridMode = GridMode.of(Settings.Secure.getInt(cr, MODE, 20)) ?: GridMode.G20

    fun overview(cr: ContentResolver, grid: GridMode): Overview =
        Overview.of(Settings.Secure.getInt(cr, OVERVIEW, 0))?.takeIf { it.grid == grid } ?: Overview.defaultFor(grid)

    /** A11 dock_app_count per grid. */
    fun dockSlots(grid: GridMode) = if (grid.cells >= 16) 4 else 3

    fun transparent(cr: ContentResolver): Boolean = Settings.Secure.getInt(cr, GRID_THEME, 1) == 1

    /**
     * A11 Settings.Global launcher_switching_orientation (SLIDE_DOCK_ACTION_TYPE): 0 = a fling to the right on
     * the dock opens the page overview and to the left goes back; 1 = the other way round.
     */
    const val SWITCHING_ORIENTATION = "smartiscan_launcher_switching_orientation"

    /** A11 Settings.Global unlock animation switch (UnlockAnimationXML after the keyguard); 1 = on. */
    const val UNLOCK_ANIM = "smartiscan_launcher_unlock_anim"

    /**
     * A11 PinShortcutUtil: 1 = only the A11 whitelist may pin shortcuts; 0 (default, user 2026-12-08) = every
     * app may ask, with the A11 dialog. A per-app permission may replace this later.
     */
    const val PIN_WHITELIST = "smartiscan_launcher_pin_whitelist"

    /**
     * A11 Settings.Global original_launcher_wallpaper_blur_on: with transparent cells the dock shows the blurred
     * wallpaper; 1 (default) = on, 0 = the plain wallpaper (DEFAULTS.md).
     */
    const val WALLPAPER_BLUR = "smartiscan_launcher_wallpaper_blur"

    fun wallpaperBlur(cr: ContentResolver): Boolean = Settings.Secure.getInt(cr, WALLPAPER_BLUR, 1) == 1

    fun unlockAnim(cr: ContentResolver): Boolean = Settings.Secure.getInt(cr, UNLOCK_ANIM, 1) == 1

    /**
     * Desktop transition animations (P1 stage A): the scale-up start point, folder open/close, overview
     * transitions, workspace snap/edge resistance/dock bounce. 1 (default) = A11 animations, 0 = hard cuts
     * and the OverScroller path. Cached and observed: never read on an animation frame.
     */
    const val TRANSITION_ANIM = "smartiscan_launcher_transition_anim"

    @Volatile private var transitionCached: Boolean? = null
    private var transitionObserving = false

    fun transitionAnim(cr: ContentResolver): Boolean {
        transitionCached?.let { return it }
        observeTransition(cr)
        return (Settings.Secure.getInt(cr, TRANSITION_ANIM, 1) == 1).also { transitionCached = it }
    }

    @Synchronized
    private fun observeTransition(cr: ContentResolver) {
        if (transitionObserving) return
        transitionObserving = true
        cr.registerContentObserver(Settings.Secure.getUriFor(TRANSITION_ANIM), false,
            object : android.database.ContentObserver(android.os.Handler(android.os.Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) {
                    transitionCached = Settings.Secure.getInt(cr, TRANSITION_ANIM, 1) == 1
                }
            })
    }
}
