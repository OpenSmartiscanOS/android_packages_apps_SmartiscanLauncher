package org.smartiscan.launcher.ui

import android.content.Context
import android.graphics.Canvas
import android.view.View
import org.smartiscan.launcher.layout.LayoutSpec

/**
 * Page indicator (A11 C1051i "DotView"): dot_fix for every page, dot_move over the current one,
 * dot_width x dot_height, dot_spacing apart, centred. Centre at the top of the dock + 33 design px
 * (measured on A11, transparent theme; TODO(verify) from C1051i). Hidden with a single page.
 */
class PageDots(context: Context, private val skin: LauncherSkin) : View(context) {
    var spec: LayoutSpec? = null
    var scale = 1f
    var count = 0
        set(v) { field = v; invalidate() }
    var position = 0f
        set(v) { field = v; invalidate() }

    override fun onDraw(canvas: Canvas) {
        val s = spec ?: return
        if (count < 2) return
        val w = s.f("dot_width") * scale
        val h = s.f("dot_height") * scale
        val gap = s.f("dot_spacing") * scale
        val total = count * w + (count - 1) * gap
        val left = (width - total) / 2f
        val top = height / 2f - h / 2f
        val fix = skin.tex("dot_fix")
        for (i in 0 until count) {
            val l = left + i * (w + gap)
            fix?.setBounds(l.toInt(), top.toInt(), (l + w).toInt(), (top + h).toInt())
            fix?.draw(canvas)
        }
        val mv = skin.tex("dot_move") ?: return
        val l = left + position.coerceIn(0f, (count - 1).toFloat()) * (w + gap)
        mv.setBounds(l.toInt(), top.toInt(), (l + w).toInt(), (top + h).toInt())
        mv.draw(canvas)
    }
}
