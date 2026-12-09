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
    /** A11 unlock animation on this page, and its pivot (the screen centre, view px). */
    var unlock: UnlockPlayer? = null
        set(v) { field = v; invalidate() }
    var unlockPivotX = 0f
    var unlockPivotY = 0f
    private val unlockPaint = android.graphics.Paint()
    private val shadowPaint = android.graphics.Paint()
    private val edges = FloatArray(4)

    /** App whose window is flying home into its icon (gesture navigation contract): its icon is not drawn. */
    var landing: Item? = null
        set(v) { field = v; invalidate() }

    /** Icon square of the item in [cell], view px. */
    fun iconRect(cell: Int): android.graphics.RectF? {
        val s = spec ?: return null
        val item = cells.getOrNull(cell) ?: return null
        val col = cell % s.cols
        val row = cell / s.cols
        return painter.iconRect(item, s.cellLeft(col) * scale, s.cellTop(row) * scale, s.cellWidth * scale,
            s.cellHeight * scale, s, scale, transparent)
    }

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
        val fx = unlock
        val now = android.os.SystemClock.uptimeMillis()
        val f = fx?.frame(now) ?: 0f
        for (row in 0 until s.rows) for (col in 0 until s.cols) {
            val i = row * s.cols + col
            val l = s.cellLeft(col) * scale
            val t = s.cellTop(row) * scale
            val w = s.cellWidth * scale
            val h = s.cellHeight * scale
            if (fx != null) {
                val k = fx.cellScale(i, f)
                canvas.save()
                canvas.scale(k, k, unlockPivotX, unlockPivotY)
                unlockPaint.colorFilter = android.graphics.LightingColorFilter(fx.cellColor(i, f), 0)
                canvas.saveLayer(l, t, l + w, t + h, unlockPaint)
            }
            if (!transparent) painter.drawTexture(canvas, skin.cellTexture(i, grid), l, t, l + w, t + h)
            if (fx != null) drawInnerShadow(canvas, fx, i, f, l, t, w, h)
            if (i == liftedCell) {
                val sw = s.f("cell_normal_shadow_image_width") * scale
                val sh = s.f("cell_normal_shadow_image_height") * scale
                painter.drawTexture(canvas, skin.grid("brick_shadow", grid), l + w / 2 - sw / 2, t + h / 2 - sh / 2, l + w / 2 + sw / 2, t + h / 2 + sh / 2)
                if (fx != null) { canvas.restore(); canvas.restore() }
                continue
            }
            cells.getOrNull(i)?.let { painter.drawItem(canvas, it, l, t, w, h, s, scale, transparent, hideIcon = it === landing) }
            if (fx != null) { canvas.restore(); canvas.restore() }
        }
        if ((fx != null && !fx.done(now)) || painter.calendar.flipping(now)) postInvalidateOnAnimation()
    }

    /** A11 CellOnPage inner shadow: from each edge next to a higher brick, fading inwards. */
    private fun drawInnerShadow(c: Canvas, fx: UnlockPlayer, i: Int, f: Float, l: Float, t: Float, w: Float, h: Float) {
        fx.shadows(i, f, edges)
        val col = fx.shadowColor
        val clear = col and 0x00FFFFFF
        fun grad(x0: Float, y0: Float, x1: Float, y1: Float) =
            android.graphics.LinearGradient(x0, y0, x1, y1, col, clear, android.graphics.Shader.TileMode.CLAMP)
        if (edges[0] > 0f) { shadowPaint.shader = grad(l, t, l + w * edges[0], t); c.drawRect(l, t, l + w * edges[0], t + h, shadowPaint) }
        if (edges[1] > 0f) { shadowPaint.shader = grad(l + w, t, l + w * (1 - edges[1]), t); c.drawRect(l + w * (1 - edges[1]), t, l + w, t + h, shadowPaint) }
        if (edges[2] > 0f) { shadowPaint.shader = grad(l, t, l, t + h * edges[2]); c.drawRect(l, t, l + w, t + h * edges[2], shadowPaint) }
        if (edges[3] > 0f) { shadowPaint.shader = grad(l, t + h, l, t + h * (1 - edges[3])); c.drawRect(l, t + h * (1 - edges[3]), l + w, t + h, shadowPaint) }
    }
}
