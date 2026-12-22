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
 * transparent theme the cells move by dock_cells_offset_y (A11 GL units, y up), and the dock shows the
 * blurred wallpaper under the Trans theme dock_back (A11 dock_trans node).
 */
class DockView(context: Context, private val painter: CellPainter, private val skin: LauncherSkin) : View(context) {
    var spec: LayoutSpec? = null
    var scale = 1f
    var transparent = false
    var grid = GridMode.G20
    /** Transparent cells with the wallpaper blur switch on: the blur under the dock (null: none). */
    var blur: WallpaperBlur? = null
        set(v) { field = v; invalidate() }
    private val loc = IntArray(2)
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
    /** App whose window is flying home into its icon (gesture navigation contract): its icon is not drawn. */
    var landing: Item? = null
        set(v) { field = v; invalidate() }

    /** Icon square of [item] in the dock (not while dragging or in the overview), view px. */
    fun iconRect(item: Item): android.graphics.RectF? {
        val s = spec ?: return null
        if (gear || dragMode) return null
        val list = shown
        val i = list.indexOf(item).takeIf { it >= 0 } ?: return null
        val n = list.size
        val dy = -s.f("dock_cells_offset_y") * scale
        return painter.iconRect(item, slotLeft(i, n), dy, slotWidth(n), height.toFloat(), s, scale, transparent)
    }
    /** The desktop spec, for the icons of the overview dock (drawn at the overview / page cell ratio). */
    var pageSpec: LayoutSpec? = null
    /** Page overview: the settings gear takes the first slot, names hidden (A11 板块视图 dock). */
    var gear = false
        set(v) { field = v; invalidate() }
    /** Overview transition progress (0 desktop .. 1 overview), -1 when settled (A11 dock reduce/revert). */
    var transQ = -1f
        set(v) { field = v; invalidate() }
    private val shown: List<Item> get() = items.filterNotNull()
    private val lead: Int get() = if (gear) 1 else 0

    private fun slotWidth(n: Int): Float = if (dragMode) (spec?.cellWidth ?: 270f) * scale else width.toFloat() / (n + lead)
    private fun slotLeft(i: Int, n: Int): Float = if (dragMode) width - (n - i) * slotWidth(n) else (i + lead) * slotWidth(n)

    /** True if x is on the gear. */
    fun onGear(x: Float): Boolean = gear && x < slotWidth(shown.size)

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
        if (painter.calendar.flipping(android.os.SystemClock.uptimeMillis())) postInvalidateOnAnimation()
        if (!transparent) {
            painter.drawTexture(canvas, skin.grid("dock_back", grid), 0f, 0f, width.toFloat(), height.toFloat())
        } else {
            // A11 C1046h dock_trans: the screen-fixed blurred wallpaper under the dock (opaque), then the Trans
            // theme dock_back (divider line and a faint white veil); both stretched over the dock
            blur?.let { b ->
                getLocationOnScreen(loc)
                b.draw(canvas, loc[0], loc[1], width, height)
            }
            painter.drawTexture(canvas, skin.grid("dock_back_trans", grid), 0f, 0f, width.toFloat(), height.toFloat())
        }
        val list = shown
        val n = list.size
        if (gear) {
            val g = s.f("setting_button") * scale
            val cx = slotWidth(n) / 2
            val cy = height / 2f
            // the gear fades in with the overview transition
            if (transQ in 0f..0.999f) {
                canvas.saveLayerAlpha(cx - g / 2, cy - g / 2, cx + g / 2, cy + g / 2, (transQ.coerceIn(0f, 1f) * 255).toInt())
                painter.drawTexture(canvas, skin.tex("edit_btn_bg"), cx - g / 2, cy - g / 2, cx + g / 2, cy + g / 2)
                painter.drawTexture(canvas, skin.tex("edit_btn_gear"), cx - g / 2, cy - g / 2, cx + g / 2, cy + g / 2)
                canvas.restore()
            } else {
                painter.drawTexture(canvas, skin.tex("edit_btn_bg"), cx - g / 2, cy - g / 2, cx + g / 2, cy + g / 2)
                painter.drawTexture(canvas, skin.tex("edit_btn_gear"), cx - g / 2, cy - g / 2, cx + g / 2, cy + g / 2)
            }
        }
        if (n == 0) return
        val w = slotWidth(n)
        val dy = -s.f(if (dragMode) "dock_cells_offset_y_without_app_name" else "dock_cells_offset_y") * scale
        val ps = pageSpec
        list.forEachIndexed { i, item ->
            if (item === hidden) return@forEachIndexed
            if (gear && ps != null) {
                // TODO(verify): A11 overview dock icon size and position
                val k0 = s.cellWidth / ps.cellWidth
                val k = if (transQ >= 0f) 1f + (k0 - 1f) * transQ else k0
                canvas.save()
                canvas.translate(slotLeft(i, n) + w / 2, height / 2f)
                canvas.scale(k, k)
                val pw = ps.cellWidth * scale
                val ph = ps.cellHeight * scale
                painter.drawItem(canvas, item, -pw / 2, -ph / 2, pw, ph, ps, scale, transparent, showName = false)
                canvas.restore()
            } else {
                painter.drawItem(canvas, item, slotLeft(i, n), dy, w, height.toFloat(), s, scale, transparent,
                    showName = !dragMode, hideIcon = item === landing)
            }
        }
    }
}
