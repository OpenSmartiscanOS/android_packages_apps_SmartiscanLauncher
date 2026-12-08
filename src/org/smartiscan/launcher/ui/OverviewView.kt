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
class OverviewView(context: Context, private val painter: CellPainter, private val skin: LauncherSkin) : View(context) {
    interface Callbacks {
        fun onPageTap(page: Int)
        fun onTitleEdit(page: Int)
    }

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
            pages.getOrNull(p)?.title?.takeIf { it.isNotEmpty() }?.let { t ->
                val fm = titlePaint.fontMetrics
                val x = title.left + s.f("page_title_name_spacing_left") * scale
                val maxW = s.f("max_title_name_length") * scale
                canvas.drawText(TextUtils.ellipsize(t, titlePaint, maxW, TextUtils.TruncateAt.END).toString(), x,
                    title.centerY() - (fm.ascent + fm.descent) / 2, titlePaint)
            }
            val ew = s.f("edit_icon_width") * scale
            val eh = s.f("edit_icon_height") * scale
            // A11: the pencil only on pages that exist
            if (p < cells.size) painter.drawTexture(canvas, skin.grid("edit_icon", grid), title.right - ew, title.centerY() - eh / 2, title.right, title.centerY() + eh / 2)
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
                canvas.save()
                canvas.translate(l + w / 2, t + h / 2)
                canvas.scale(k, s.cellHeight / ps.cellHeight)
                val pw = ps.cellWidth * scale
                val ph = ps.cellHeight * scale
                painter.drawItem(canvas, item, -pw / 2, -ph / 2, pw, ph, ps, scale, transparent, showName = false)
                canvas.restore()
            }
            canvas.restore()
        }
    }

    private val bodyPaint = Paint().apply { color = 0x24FFFFFF }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked != MotionEvent.ACTION_UP) return true
        if (spec == null) return true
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
