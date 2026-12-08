package org.smartiscan.launcher.ui

import android.content.Context
import android.graphics.Canvas
import android.view.View

/**
 * What is behind the cells (A11 MainView background): launcher.tex.background for the plain themes;
 * nothing for the gaussian themes (the window blurs the wallpaper, see Launcher) and for transparent
 * cells (the wallpaper). Page dots on top (A11 C1051i, shown with more than one page).
 */
class Backdrop(context: Context, private val skin: LauncherSkin) : View(context) {
    var drawBackground = false
        set(v) { field = v; invalidate() }

    override fun onDraw(canvas: Canvas) {
        if (!drawBackground) return
        val d = skin.tex("background") ?: return
        d.setBounds(0, 0, width, height)
        d.draw(canvas)
    }

}
