package org.smartiscan.launcher.ui

import android.content.Context
import android.graphics.Canvas
import android.view.View
import org.smartiscan.launcher.layout.GridMode
import org.smartiscan.launcher.layout.LayoutSpec
import org.smartiscan.launcher.model.Item

/**
 * Drawn above the desktop while an icon is dragged (A11 C1052a lifted cell): the brick_up_shadow
 * (cell_up_shadow_image_* around the cell), the cell's texture and the item with dark names
 * (def_apps_text_color_light), following the finger; and the trash at the bottom left
 * (launcher.tex.trash, trash_width x trash_height, trash_display_height of it visible, trash_float_up_height
 * higher while the finger is over it).
 */
class DragLayer(context: Context, private val painter: CellPainter, private val skin: LauncherSkin) : View(context) {
    var spec: LayoutSpec? = null
    var scale = 1f
    var transparent = false
    var grid = GridMode.G20
    var windowHeight = 0

    var item: Item? = null
    var pageSpec: LayoutSpec? = null
    var textureIndex = 0
    /** Top-left of the lifted cell, px. */
    var cellX = 0f
    var cellY = 0f
    /** Selection drag in edit mode: the icon alone, at the overview size (TODO(verify) the A11 stack). */
    var bare = false
    var showTrash = false
    var overTrash = false
        set(v) { if (field != v) { field = v; invalidate() } }

    fun trashLeft() = TRASH_LEFT * scale

    /** Touch area of the trash (A11 trash_react_width x trash_react_height, bottom left). */
    fun inTrash(x: Float, y: Float): Boolean {
        val s = spec ?: return false
        return x < s.f("trash_react_width") * scale + trashLeft() && y > windowHeight - s.f("trash_react_height") * scale
    }

    override fun onDraw(canvas: Canvas) {
        val s = spec ?: return
        if (showTrash) {
            val w = s.f("trash_width") * scale
            val h = s.f("trash_height") * scale
            val up = if (overTrash) s.f("trash_float_up_height") * scale else 0f
            val top = windowHeight - s.f("trash_display_height") * scale - up
            painter.drawTexture(canvas, skin.tex("trash"), trashLeft(), top, trashLeft() + w, top + h)
        }
        val it = item ?: return
        val cw = s.cellWidth * scale
        val ch = s.cellHeight * scale
        if (bare) {
            val ps = pageSpec ?: return
            val k = s.cellWidth / ps.cellWidth
            canvas.save()
            canvas.translate(cellX + cw / 2, cellY + ch / 2)
            canvas.scale(k * 1.2f, k * 1.2f)
            val pw = ps.cellWidth * scale
            val ph = ps.cellHeight * scale
            painter.drawItem(canvas, it, -pw / 2, -ph / 2, pw, ph, ps, scale, transparent, showName = false)
            canvas.restore()
            return
        }
        val sw = s.f("cell_up_shadow_image_width") * scale
        val sh = s.f("cell_up_shadow_image_height") * scale
        val cx = cellX + cw / 2f
        val cy = cellY + ch / 2f
        painter.drawTexture(canvas, skin.grid("brick_up_shadow", grid), cx - sw / 2f, cy - sh / 2f, cx + sw / 2f, cy + sh / 2f)
        if (!transparent) painter.drawTexture(canvas, skin.cellTexture(textureIndex, grid), cellX, cellY, cellX + cw, cellY + ch)
        painter.drawItem(canvas, it, cellX, cellY, cw, ch, s, scale, transparent, dark = true)
    }

    companion object {
        /** Left of the trash, design px (measured on A11). TODO(verify) from the A11 trash node. */
        const val TRASH_LEFT = 48f
    }
}
