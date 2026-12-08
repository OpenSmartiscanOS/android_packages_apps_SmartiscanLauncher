package org.smartiscan.launcher.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.TextPaint
import android.text.TextUtils
import android.view.MotionEvent
import android.view.View
import org.smartiscan.launcher.layout.GridMode
import org.smartiscan.launcher.layout.LayoutSpec
import org.smartiscan.launcher.layout.Overview
import org.smartiscan.launcher.model.Item
import org.smartiscan.launcher.model.Page

/**
 * Page overview (A11 板块视图, MENU key; modes 36/48/64/80/81): pageRows x pageCols pages per screen.
 * Each page: the title bar (launcher.title, page_title_height, the title text left at
 * page_title_name_spacing_left, the edit pencil launcher.edit_icon at the right) over the page body
 * with the cells (the single page drawing scaled by overview cell / page cell, no names).
 * TODO(verify): the page body of A11 (blurred background under launcher.page_mask), the zoom animation.
 */
private const val UNSELECTED_ALPHA = 140

class OverviewView(context: Context, private val painter: CellPainter, private val skin: LauncherSkin) : View(context) {
    interface Callbacks {
        fun onPageTap(page: Int)
        fun onTitleEdit(page: Int)
        /** Edit mode: an icon tapped (selects it), the eye or the lock of a page. */
        fun onIconTap(page: Int, cell: Int) {}
        fun onEyeTap(page: Int) {}
        fun onLockTap(page: Int) {}
        /** Edit mode: long press on an icon; true if a drag starts. */
        fun onIconLongPress(page: Int, cell: Int, x: Float, y: Float): Boolean = false
    }

    /** A11 edit mode (the gear of the overview): eye and lock per page, selection, faded icons. */
    var editMode = false
        set(v) { field = v; invalidate() }
    var selected: Set<Long> = emptySet()
        set(v) { field = v; invalidate() }
    /** Page under a dragged selection (A11 draws it lighter with a frame). */
    var hoverPage = -1
        set(v) { if (field != v) { field = v; invalidate() } }
    /** Items being dragged: not drawn in their cells. */
    var lifted: Set<Long> = emptySet()
        set(v) { field = v; invalidate() }

    var callbacks: Callbacks? = null
    var spec: LayoutSpec? = null
    var pageSpec: LayoutSpec? = null
    var overview = Overview.O80
    var scale = 1f
    var transparent = false
    var grid = GridMode.G20
    var pages: List<Page> = emptyList()
    var cells: List<List<Item?>> = emptyList()
    /** First page shown (screens of pageRows x pageCols). */
    var firstPage = 0
        set(v) { field = v; invalidate() }

    private val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG)

    val perScreen: Int get() = overview.pageRows * overview.pageCols

    /** Page tile i of the screen: title bar and body, px. */
    private fun tile(i: Int): Pair<RectF, RectF> {
        val s = spec!!
        val r = i / overview.pageCols
        val c = i % overview.pageCols
        val pw = s.pageWidth
        val ph = s.pageHeight
        val th = s.f("page_title_height")
        val l = s.marginLeft + c * (pw + s.f("page_spacing_h"))
        val t = s.statusBar + s.marginTop + r * (th + s.f("title_page_spacing") + ph + s.f("page_spacing_v"))
        val title = RectF(l * scale, t * scale, (l + pw) * scale, (t + th) * scale)
        val body = RectF(l * scale, (t + th + s.f("title_page_spacing")) * scale, (l + pw) * scale, (t + th + ph) * scale)
        return title to body
    }

    override fun onDraw(canvas: Canvas) {
        val s = spec ?: return
        val ps = pageSpec ?: return
        titlePaint.textSize = s.f("text_font_size") * scale
        titlePaint.color = skin.color("page_title_text_color", 0xFFFFFFFF.toInt())
        titlePaint.typeface = skin.textTypeface()
        for (i in 0 until perScreen) {
            val p = firstPage + i
            val (title, body) = tile(i)
            painter.drawTexture(canvas, skin.grid("title", grid), title.left, title.top, title.right, title.bottom)
            pages.getOrNull(p)?.title?.takeIf { it.isNotEmpty() && !editMode }?.let { t ->
                val fm = titlePaint.fontMetrics
                val x = title.left + s.f("page_title_name_spacing_left") * scale
                val maxW = s.f("max_title_name_length") * scale
                canvas.drawText(TextUtils.ellipsize(t, titlePaint, maxW, TextUtils.TruncateAt.END).toString(), x,
                    title.centerY() - (fm.ascent + fm.descent) / 2, titlePaint)
            }
            val ew = s.f("edit_icon_width") * scale
            val eh = s.f("edit_icon_height") * scale
            if (editMode) {
                if (p < cells.size) {
                    val pg = pages.getOrNull(p)
                    val yw = s.f("eye_icon_width") * scale
                    val yh = s.f("eye_icon_height") * scale
                    painter.drawTexture(canvas, skin.grid(if (pg?.hidden == true) "eye_close" else "eye_open", grid), title.left, title.centerY() - yh / 2, title.left + yw, title.centerY() + yh / 2)
                    val lw = s.f("lock_icon_width") * scale
                    val lh = s.f("lock_icon_height") * scale
                    painter.drawTexture(canvas, skin.grid(if (pg?.locked == true) "lock_close" else "lock_open", grid), title.right - lw, title.centerY() - lh / 2, title.right, title.centerY() + lh / 2)
                }
            } else if (p < cells.size) {
                // A11: the pencil only on pages that exist
                painter.drawTexture(canvas, skin.grid("edit_icon", grid), title.right - ew, title.centerY() - eh / 2, title.right, title.centerY() + eh / 2)
            }
            if (p == hoverPage) canvas.drawRect(RectF(title.left, title.top, body.right, body.bottom), hoverPaint)
            // the body: the page as on the desktop, scaled into the tile
            val k = (s.cellWidth / ps.cellWidth)
            canvas.save()
            canvas.clipRect(body)
            if (transparent) canvas.drawRect(body, bodyPaint)
            val page = cells.getOrNull(p) ?: emptyList()
            for (row in 0 until ps.rows) for (col in 0 until ps.cols) {
                val idx = row * ps.cols + col
                val l = body.left + col * s.cellWidth * scale
                val t = body.top + row * s.cellHeight * scale
                val w = s.cellWidth * scale
                val h = s.cellHeight * scale
                if (!transparent) painter.drawTexture(canvas, skin.cellTexture(idx, grid), l, t, l + w, t + h)
                val item = page.getOrNull(idx) ?: continue
                if (item.id in lifted) continue
                val sel = item.id in selected
                // TODO(verify): A11 fade of the unselected icons in edit mode
                if (editMode && !sel) canvas.saveLayerAlpha(l, t, l + w, t + h, UNSELECTED_ALPHA) else canvas.save()
                canvas.translate(l + w / 2, t + h / 2)
                canvas.scale(k, s.cellHeight / ps.cellHeight)
                val pw = ps.cellWidth * scale
                val ph = ps.cellHeight * scale
                painter.drawItem(canvas, item, -pw / 2, -ph / 2, pw, ph, ps, scale, transparent, showName = false)
                if (editMode && sel) {
                    // the check (launcher.brick_selected, brick_selected_* of the page) at the icon's top right
                    val bw = ps.f("brick_selected_width") * scale
                    val bh = ps.f("brick_selected_height") * scale
                    val icon = ps.f("icon_size_origin") * scale
                    val cx = icon * 0.42f - bw * 0.16f
                    val cy = -ps.f("icon_offset_y") * scale - icon * 0.5f - bh * 0.1f
                    painter.drawTexture(canvas, skin.grid("brick_selected", grid), cx - bw / 2, cy, cx + bw / 2, cy + bh)
                }
                canvas.restore()
            }
            canvas.restore()
        }
    }

    private val bodyPaint = Paint().apply { color = 0x24FFFFFF }
    private val hoverPaint = Paint().apply { color = 0x30FFFFFF }

    /** Page tile (index on the whole desktop) at a point, or -1. */
    fun pageAt(x: Float, y: Float): Int {
        if (spec == null) return -1
        for (i in 0 until perScreen) {
            val (title, body) = tile(i)
            if (x >= title.left && x <= body.right && y >= title.top && y <= body.bottom) return firstPage + i
        }
        return -1
    }

    /** Cell under a point in tile of page [p], or -1. */
    private fun cellAt(p: Int, x: Float, y: Float): Int {
        val s = spec ?: return -1
        val ps = pageSpec ?: return -1
        val (_, body) = tile(p - firstPage)
        if (!body.contains(x, y)) return -1
        val col = ((x - body.left) / (s.cellWidth * scale)).toInt().coerceIn(0, ps.cols - 1)
        val row = ((y - body.top) / (s.cellHeight * scale)).toInt().coerceIn(0, ps.rows - 1)
        return row * ps.cols + col
    }

    private var downX = 0f
    private var downY = 0f
    private var longPressed = false
    private val longPress = Runnable {
        val p = pageAt(downX, downY)
        if (!editMode || p < 0 || p >= cells.size) return@Runnable
        val c = cellAt(p, downX, downY)
        if (c >= 0 && cells[p].getOrNull(c) != null && callbacks?.onIconLongPress(p, c, downX, downY) == true) longPressed = true
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // outside the tiles (the dock below) is not ours
                if (pageAt(e.x, e.y) < 0) return false
                downX = e.x; downY = e.y; longPressed = false
                postDelayed(longPress, android.view.ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_MOVE -> if (kotlin.math.abs(e.x - downX) > 20 || kotlin.math.abs(e.y - downY) > 20) removeCallbacks(longPress)
            MotionEvent.ACTION_CANCEL -> removeCallbacks(longPress)
        }
        if (e.actionMasked != MotionEvent.ACTION_UP) return true
        removeCallbacks(longPress)
        if (longPressed) return true
        if (spec == null) return true
        if (editMode) {
            val p = pageAt(e.x, e.y)
            if (p < 0 || p >= cells.size) return true
            val (title, _) = tile(p - firstPage)
            when {
                title.contains(e.x, e.y) && e.x < title.left + spec!!.f("eye_icon_width") * scale -> callbacks?.onEyeTap(p)
                title.contains(e.x, e.y) && e.x > title.right - spec!!.f("lock_icon_width") * scale -> callbacks?.onLockTap(p)
                else -> cellAt(p, e.x, e.y).takeIf { it >= 0 }?.let { callbacks?.onIconTap(p, it) }
            }
            return true
        }
        for (i in 0 until perScreen) {
            val p = firstPage + i
            val (title, body) = tile(i)
            if (title.contains(e.x, e.y) && e.x > title.right - (spec!!.f("edit_icon_width") * scale)) {
                callbacks?.onTitleEdit(p); return true
            }
            if (title.contains(e.x, e.y) || body.contains(e.x, e.y)) {
                callbacks?.onPageTap(p); return true
            }
        }
        return true
    }
}
