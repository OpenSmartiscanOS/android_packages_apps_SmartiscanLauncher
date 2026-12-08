package org.smartiscan.launcher.ui

import android.content.Context
import android.graphics.Canvas
import android.view.View
import org.smartiscan.launcher.layout.GridMode
import org.smartiscan.launcher.layout.LayoutSpec
import org.smartiscan.launcher.model.Item

/**
 * The dock (A11 C1046h): dock_back stretched over the dock; the apps share it in equal slots, as many
 * as there are apps (at most dock_app_count; A11 with 3 apps in the 16 grid uses thirds). In the
 * transparent theme the cells move by dock_cells_offset_y (A11 GL units, y up).
 */
class DockView(context: Context, private val painter: CellPainter, private val skin: LauncherSkin) : View(context) {
    var spec: LayoutSpec? = null
    var scale = 1f
    var transparent = false
    var grid = GridMode.G20
    var items: List<Item?> = emptyList()
        set(v) {
            field = v
            invalidate()
        }

    private val shown: List<Item> get() = items.filterNotNull()

    /** Index into [items] of the app under x, or -1. */
    fun slotAt(x: Float): Int {
        val list = shown
        val n = list.size.takeIf { it > 0 } ?: return -1
        val i = (x / (width.toFloat() / n)).toInt().coerceIn(0, n - 1)
        return items.indexOf(list[i])
    }

    override fun onDraw(canvas: Canvas) {
        val s = spec ?: return
        if (!transparent) painter.drawTexture(canvas, skin.grid("dock_back", grid), 0f, 0f, width.toFloat(), height.toFloat())
        val list = shown
        val n = list.size.takeIf { it > 0 } ?: return
        val w = width.toFloat() / n
        val dy = -s.f("dock_cells_offset_y") * scale
        list.forEachIndexed { i, item -> painter.drawItem(canvas, item, i * w, dy, w, height.toFloat(), s, scale, transparent) }
    }
}
