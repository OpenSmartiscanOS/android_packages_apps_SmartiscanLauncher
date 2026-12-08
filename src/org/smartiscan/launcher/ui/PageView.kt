package org.smartiscan.launcher.ui

import android.content.Context
import android.graphics.Canvas
import android.view.View
import org.smartiscan.launcher.layout.LayoutSpec
import org.smartiscan.launcher.model.Item

/** One desktop page: the cell textures and the items (A11 C1069c per cell). */
class PageView(context: Context, private val painter: CellPainter, private val skin: LauncherSkin) : View(context) {
    var spec: LayoutSpec? = null
    var scale = 1f
    var transparent = false
    /** Cell whose item is being dragged: drawn as the A11 hole (brick_shadow). */
    var liftedCell = -1
        set(v) { field = v; invalidate() }
    var cells: List<Item?> = emptyList()
        set(v) {
            field = v
            invalidate()
        }

    /** Cell index at a point of this view, or -1. */
    fun cellAt(x: Float, y: Float): Int {
        val s = spec ?: return -1
        for (row in 0 until s.rows) for (col in 0 until s.cols) {
            val l = s.cellLeft(col) * scale
            val t = s.cellTop(row) * scale
            if (x >= l && x < l + s.cellWidth * scale && y >= t && y < t + s.cellHeight * scale) return row * s.cols + col
        }
        return -1
    }

    override fun onDraw(canvas: Canvas) {
        val s = spec ?: return
        val grid = org.smartiscan.launcher.layout.GridMode.of(s.rows * s.cols) ?: return
        for (row in 0 until s.rows) for (col in 0 until s.cols) {
            val i = row * s.cols + col
            val l = s.cellLeft(col) * scale
            val t = s.cellTop(row) * scale
            val w = s.cellWidth * scale
            val h = s.cellHeight * scale
            if (!transparent) painter.drawTexture(canvas, skin.cellTexture(i, grid), l, t, l + w, t + h)
            if (i == liftedCell) {
                val sw = s.f("cell_normal_shadow_image_width") * scale
                val sh = s.f("cell_normal_shadow_image_height") * scale
                painter.drawTexture(canvas, skin.grid("brick_shadow", grid), l + w / 2 - sw / 2, t + h / 2 - sh / 2, l + w / 2 + sw / 2, t + h / 2 + sh / 2)
                continue
            }
            cells.getOrNull(i)?.let { painter.drawItem(canvas, it, l, t, w, h, s, scale, transparent) }
        }
    }
}
