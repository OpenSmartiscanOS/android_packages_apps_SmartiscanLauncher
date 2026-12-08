package org.smartiscan.launcher.ui

import android.content.Context
import android.graphics.Canvas
import android.view.View
import org.smartiscan.launcher.layout.GridMode
import org.smartiscan.launcher.layout.LayoutSpec
import org.smartiscan.launcher.model.Item

/**
 * The dock (A11 C1046h): dock_back stretched over the dock, dock_app_count equal slots. In the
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

    fun slotAt(x: Float): Int {
        val n = items.size.takeIf { it > 0 } ?: return -1
        return (x / (width.toFloat() / n)).toInt().coerceIn(0, n - 1)
    }

    override fun onDraw(canvas: Canvas) {
        val s = spec ?: return
        if (!transparent) painter.drawTexture(canvas, skin.grid("dock_back", grid), 0f, 0f, width.toFloat(), height.toFloat())
        val n = items.size.takeIf { it > 0 } ?: return
        val w = width.toFloat() / n
        val dy = -s.f("dock_cells_offset_y") * scale
        for (i in 0 until n) {
            val item = items[i] ?: continue
            painter.drawItem(canvas, item, i * w, dy, w, height.toFloat(), s, scale, transparent)
        }
    }
}
