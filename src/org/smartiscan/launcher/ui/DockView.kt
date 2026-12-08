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

    /** Dragging: names hidden, cells right aligned to leave room for the trash (A11 measured). */
    var dragMode = false
        set(v) { field = v; invalidate() }
    var hidden: Item? = null
        set(v) { field = v; invalidate() }
    private val shown: List<Item> get() = items.filterNotNull()

    private fun slotWidth(n: Int): Float = if (dragMode) (spec?.cellWidth ?: 270f) * scale else width.toFloat() / n
    private fun slotLeft(i: Int, n: Int): Float = if (dragMode) width - (n - i) * slotWidth(n) else i * slotWidth(n)

    /** Slot under x for a drop: 0..n. */
    fun dropSlot(x: Float): Int {
        val n = shown.size
        if (n == 0) return 0
        for (i in 0 until n) if (x < slotLeft(i, n) + slotWidth(n) / 2) return i
        return n
    }

    /** Index into [items] of the app under x, or -1. */
    fun slotAt(x: Float): Int {
        val list = shown
        val n = list.size.takeIf { it > 0 } ?: return -1
        val i = (0 until n).firstOrNull { x >= slotLeft(it, n) && x < slotLeft(it, n) + slotWidth(n) } ?: return -1
        return items.indexOf(list[i])
    }

    override fun onDraw(canvas: Canvas) {
        val s = spec ?: return
        if (!transparent) painter.drawTexture(canvas, skin.grid("dock_back", grid), 0f, 0f, width.toFloat(), height.toFloat())
        val list = shown
        val n = list.size.takeIf { it > 0 } ?: return
        val w = slotWidth(n)
        val dy = -s.f(if (dragMode) "dock_cells_offset_y_without_app_name" else "dock_cells_offset_y") * scale
        list.forEachIndexed { i, item ->
            if (item !== hidden) painter.drawItem(canvas, item, slotLeft(i, n), dy, w, height.toFloat(), s, scale, transparent, showName = !dragMode)
        }
    }
}
