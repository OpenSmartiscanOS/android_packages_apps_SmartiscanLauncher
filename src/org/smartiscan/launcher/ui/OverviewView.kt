package org.smartiscan.launcher.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.TextPaint
import android.text.TextUtils
import android.view.MotionEvent
import android.view.View
import kotlin.math.roundToInt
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
 * Hidden and locked pages (A11 Page 1/2) are covered by launcher.eye_cover / lock_cover; in edit mode the
 * eye and the lock (A11 PageTitleView) play their 16 frames (launcher.eye_anim / lock_anim, one per 60 Hz
 * tick, backwards when cleared) while the cover slides down over the page body (0.3 s, Cubic.OUT, from
 * one page height above, ending 2 px low; clipped to the body) and the other icon fades to 0.2.
 * Gaussian themes fade the icons of a hidden page to 0.1.
 * TODO(verify): the page body of A11 (blurred background under launcher.page_mask), the zoom animation;
 * the cover colour of gaussian themes (A11 sEyeCoverPageColor, lock cover over the blurred background).
 */
private const val UNSELECTED_ALPHA = 140
/** A11 C1136q SHOW_MULTI_PAGE / SHOW_SINGLE_PAGE: 280 ms. */
private const val TRANS_MS = 280f
/** A11 PageTitleView: the eye/lock frames advance one per engine tick (60 Hz), 16 frames. */
private const val FRAMES_MS = 16 * 1000L / 60
/** A11 Page cover slide and icon fade: 0.3 s. */
private const val FADE_MS = 300L
/** A11 C1081o: 0.5 s, the dim layer floatPage/dark80 (black 0.8) at alpha 0.7. */
private const val FLOAT_MS = 500L
private const val FLOAT_DIM = 0.8f * 0.7f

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
        /** An app of the floating page tapped. */
        fun onFloatItemTap(page: Int, cell: Int) {}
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
    /** For the lock cover of gaussian themes. */
    var backdrop: Backdrop? = null
    var spec: LayoutSpec? = null
    var pageSpec: LayoutSpec? = null
    var overview = Overview.O80
    var scale = 1f
    var transparent = false
    var grid = GridMode.G20
    var pages: List<Page> = emptyList()
        set(v) {
            val old = field
            field = v
            if (isShown) {
                val now = android.os.SystemClock.uptimeMillis()
                for (i in v.indices) {
                    val o = old.getOrNull(i) ?: continue
                    if (o.hidden != v[i].hidden || o.locked != v[i].locked) {
                        // a running transition continues from where it is
                        trans[i] = Trans(hiddenAt(i, now, o), lockedAt(i, now, o), now)
                    }
                }
            }
            invalidate()
        }

    /** A page state change in progress: the amounts (0 open .. 1 hidden/locked) it started from. */
    private class Trans(val hidden: Float, val locked: Float, val start: Long)
    private val trans = HashMap<Int, Trans>()

    private fun cubicOut(t: Float): Float { val f = t - 1f; return f * f * f + 1f }

    /** Linear amount for the frames (16 frames at 60 Hz). */
    private fun amount(from: Float, to: Boolean, start: Long, now: Long, dur: Long, eased: Boolean): Float {
        val target = if (to) 1f else 0f
        val t = ((now - start).toFloat() / dur).coerceIn(0f, 1f)
        val k = if (eased) cubicOut(t) else t
        return from + (target - from) * k
    }

    private fun hiddenAt(p: Int, now: Long, page: Page? = pages.getOrNull(p), eased: Boolean = true): Float {
        val to = page?.hidden == true
        val t = trans[p] ?: return if (to) 1f else 0f
        return amount(t.hidden, to, t.start, now, if (eased) FADE_MS else FRAMES_MS, eased)
    }

    private fun lockedAt(p: Int, now: Long, page: Page? = pages.getOrNull(p), eased: Boolean = true): Float {
        val to = page?.locked == true
        val t = trans[p] ?: return if (to) 1f else 0f
        return amount(t.locked, to, t.start, now, if (eased) FADE_MS else FRAMES_MS, eased)
    }

    /** Frame [a] (0..1) of a frame animation, or the static open/close texture. */
    private fun frame(anim: String, open: String, close: String, a: Float): android.graphics.drawable.Drawable? {
        val f = skin.frames(anim, grid)
        if (f.isEmpty()) return skin.grid(if (a >= 0.5f) close else open, grid)
        return f[(a * (f.size - 1)).roundToInt().coerceIn(0, f.size - 1)]
    }

    private fun drawFaded(canvas: Canvas, d: android.graphics.drawable.Drawable?, l: Float, t: Float, r: Float, b: Float, alpha: Float) {
        d ?: return
        d.alpha = (alpha * 255).roundToInt().coerceIn(0, 255)
        painter.drawTexture(canvas, d, l, t, r, b)
        d.alpha = 255
    }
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
        val now = android.os.SystemClock.uptimeMillis()
        trans.entries.removeAll { now - it.value.start > FADE_MS }
        val q = transProgress(now)
        // the transition ends by the clock in both directions; the saturated end value is kept for
        // the handoff frame and invalidation stops
        if (transActive && now - transStart >= TRANS_MS.toLong()) transActive = false
        val qq = if (q >= 0f) q else 1f
        for (i in 0 until perScreen) {
            val p = firstPage + i
            if (p == floatPage) continue
            if (qq < 1f) {
                val (title, body) = tile(i)
                val tcx = body.centerX()
                val tcy = (title.top + body.bottom) / 2
                // desktop position of the page: pages side by side, the centre page in the middle
                val startCx = width / 2f + (p - transPage) * width
                val startCy = height / 2f
                val s0 = width / body.width().coerceAtLeast(1f)
                val sc = s0 + (1f - s0) * qq
                val px = startCx + (tcx - startCx) * qq
                val py = startCy + (tcy - startCy) * qq
                canvas.save()
                canvas.translate(px, py)
                canvas.scale(sc, sc)
                canvas.translate(-tcx, -tcy)
                drawTile(canvas, i, p, now, false, titleAlpha = qq)
                canvas.restore()
            } else drawTile(canvas, i, p, now, false)
        }
        if (transActive) postInvalidateOnAnimation()
        if (floatPage >= 0) {
            val k = floatAmount(now)
            dimPaint.alpha = (255 * FLOAT_DIM * k).roundToInt()
            canvas.drawRect(0f, 0f, width.toFloat(), height * 1.2f, dimPaint)
            val i = floatPage - firstPage
            val (title, body) = tile(i)
            val cx = title.centerX()
            val cy = (title.top + body.bottom) / 2
            canvas.save()
            canvas.translate(cx + (width / 2f - cx) * k, cy + (floatCenterY - cy) * k)
            canvas.scale(1f + (floatScaleX - 1f) * k, 1f + (floatScaleY - 1f) * k)
            canvas.translate(-cx, -cy)
            drawTile(canvas, i, floatPage, now, true)
            canvas.restore()
            if (!floatOpen && now - floatStart >= FLOAT_MS) { floatPage = -1; onFloatClosed?.invoke() }
        }
        if (trans.isNotEmpty() || (floatPage >= 0 && now - floatStart < FLOAT_MS + 20)) postInvalidateOnAnimation()
    }

    // ------------------------------------------------------------------ floating page (A11 C1081o Float_Page_Node)

    /** Hidden/locked page shown over the dimmed overview, its apps usable; -1 if none. */
    var floatPage = -1
        private set
    private var floatOpen = false
    private var floatStart = 0L
    /** A11 float_page_{x,y}_scale_need_div_2 / 2 - 0.1 (the 81 overview scaled like 36). */
    var floatScaleX = 1.4f
    var floatScaleY = 1.4f
    /** Centre of the floating page, view px (A11: the window centre). */
    var floatCenterY = 0f
    var onFloatClosed: (() -> Unit)? = null
    private val dimPaint = Paint().apply { color = 0xFF000000.toInt() }

    private fun cubicInOut(t: Float): Float {
        val f = t * 2f
        if (f < 1f) return 0.5f * f * f * f
        val g = f - 2f
        return (g * g * g + 2f) * 0.5f
    }

    private fun floatAmount(now: Long): Float {
        val t = cubicInOut(((now - floatStart).toFloat() / FLOAT_MS).coerceIn(0f, 1f))
        return if (floatOpen) t else 1f - t
    }

    /** A11 showFloatPageNode: the page tile moves to the centre and grows (0.5 s, Cubic.INOUT), the rest dims. */
    fun openFloat(page: Int) {
        if (page < firstPage || page >= firstPage + perScreen) return
        floatPage = page
        floatOpen = true
        floatStart = android.os.SystemClock.uptimeMillis()
        invalidate()
    }

    /** Drops a floating page at once (leaving the overview). */
    fun dropFloat() {
        if (floatPage < 0) return
        floatPage = -1
        floatOpen = false
        invalidate()
    }

    /** A11 resetPage: back to its tile. */
    fun closeFloat() {
        if (floatPage < 0 || !floatOpen) return
        val now = android.os.SystemClock.uptimeMillis()
        // reverse from where an opening animation is
        val done = ((now - floatStart).coerceIn(0L, FLOAT_MS))
        floatOpen = false
        floatStart = now - (FLOAT_MS - done)
        invalidate()
    }

    /** Centre of [cell]'s icon on the open floating page, view px (animation settled). */
    fun floatIconCenter(cell: Int): IntArray? {
        if (floatPage < 0) return null
        val s = spec ?: return null
        val ps = pageSpec ?: return null
        if (cell < 0 || cell >= ps.rows * ps.cols) return null
        val (title, body) = tile(floatPage - firstPage)
        val col = cell % ps.cols
        val row = cell / ps.cols
        val lx = body.left + (col + 0.5f) * s.cellWidth * scale
        val ly = body.top + (row + 0.5f) * s.cellHeight * scale
        val cx = title.centerX()
        val cy = (title.top + body.bottom) / 2
        return intArrayOf(
            (width / 2f + (lx - cx) * floatScaleX).roundToInt(),
            (floatCenterY + (ly - cy) * floatScaleY).roundToInt(),
        )
    }

    // ------------------------------------------------------------------ enter/exit transition (A11 C1136q)

    /** 280 ms Cubic.OUT: the pages fly between their desktop positions and the tiles. */
    private var transActive = false
    private var transEntering = true
    private var transStart = 0L
    /** Model page at the desktop centre. */
    private var transPage = 0

    val inTransition: Boolean get() = transActive

    fun startEnter(currentModelPage: Int) {
        transActive = true; transEntering = true; transPage = currentModelPage
        transStart = android.os.SystemClock.uptimeMillis()
        invalidate()
    }

    fun startExit(targetModelPage: Int) {
        transActive = true; transEntering = false; transPage = targetModelPage
        transStart = android.os.SystemClock.uptimeMillis()
        invalidate()
    }

    /** Ends the transition at once (state already final). */
    fun finishTransition() {
        transActive = false
        invalidate()
    }

    /** Tile-space progress at [now]: 0 = desktop positions, 1 = tiles. -1 when no transition. */
    private fun transProgress(now: Long): Float {
        if (!transActive) return -1f
        val t = ((now - transStart).toFloat() / TRANS_MS).coerceIn(0f, 1f)
        val e = cubicOut(t)
        return if (transEntering) e else 1f - e
    }

    private fun drawTile(canvas: Canvas, i: Int, p: Int, now: Long, floating: Boolean, titleAlpha: Float = 1f) {
        val s = spec ?: return
        val ps = pageSpec ?: return
        run {
            val (title, body) = tile(i)
            // the title bar appears as the pages shrink into their tiles (A11 zoom); hard cut mid-fade
            val showTitle = titleAlpha > 0.3f
            if (showTitle) painter.drawTexture(canvas, skin.grid("title", grid), title.left, title.top, title.right, title.bottom)
            pages.getOrNull(p)?.title?.takeIf { showTitle && it.isNotEmpty() && !editMode }?.let { t ->
                val fm = titlePaint.fontMetrics
                val x = title.left + s.f("page_title_name_spacing_left") * scale
                val maxW = s.f("max_title_name_length") * scale
                canvas.drawText(TextUtils.ellipsize(t, titlePaint, maxW, TextUtils.TruncateAt.END).toString(), x,
                    title.centerY() - (fm.ascent + fm.descent) / 2, titlePaint)
            }
            val ew = s.f("edit_icon_width") * scale
            val eh = s.f("edit_icon_height") * scale
            if (!showTitle) {
                // no title icons while the transition starts
            } else if (floating) {
                // A11 PageTitleView.g: no pencil on the floating page
            } else if (editMode) {
                if (p < cells.size) {
                    val yw = s.f("eye_icon_width") * scale
                    val yh = s.f("eye_icon_height") * scale
                    // the eye fades while the page is locked, the lock while it is hidden (A11 0.2)
                    drawFaded(canvas, frame("eye_anim", "eye_open", "eye_close", hiddenAt(p, now, eased = false)),
                        title.left, title.centerY() - yh / 2, title.left + yw, title.centerY() + yh / 2, 1f - 0.8f * lockedAt(p, now))
                    val lw = s.f("lock_icon_width") * scale
                    val lh = s.f("lock_icon_height") * scale
                    drawFaded(canvas, frame("lock_anim", "lock_open", "lock_close", lockedAt(p, now, eased = false)),
                        title.right - lw, title.centerY() - lh / 2, title.right, title.centerY() + lh / 2, 1f - 0.8f * hiddenAt(p, now))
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
            // TODO(verify): A11 draws the floating page of gaussian themes opaque (sampled on lightblue)
            if (floating && skin.gaussian) canvas.drawRect(body, floatBodyPaint)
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
                var alpha = if (editMode && !sel) UNSELECTED_ALPHA else 255
                if (skin.gaussian && !floating) alpha = (alpha * (1f - 0.9f * hiddenAt(p, now))).roundToInt()
                if (alpha < 255) canvas.saveLayerAlpha(l, t, l + w, t + h, alpha) else canvas.save()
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
            // the eye / lock cover slides down over the body
            for ((name, a) in listOf("eye_cover" to hiddenAt(p, now), "lock_cover" to lockedAt(p, now))) {
                if (a <= 0f || floating) continue
                val top = body.top + 2 * scale - (1f - a) * (body.height() + 2 * scale)
                if (name == "lock_cover" && skin.gaussian) {
                    // A11 TwoTexDifferentTexColorMaterial: the cover over the blurred wallpaper (transparent
                    // mode: launcher.tex.background) in window coordinates. TODO(verify) the exact blend.
                    canvas.save()
                    canvas.clipRect(body.left, top, body.right + scale, top + body.height())
                    if (transparent || backdrop?.drawBlurred(canvas) != true) skin.tex("background")?.let {
                        it.setBounds(0, 0, width, height); it.draw(canvas)
                    }
                    canvas.restore()
                }
                painter.drawTexture(canvas, skin.grid(name, grid), body.left, top, body.right + scale, top + body.height())
            }
            canvas.restore()
        }
    }

    private val bodyPaint = Paint().apply { color = 0x24FFFFFF }
    private val floatBodyPaint = Paint().apply { color = 0xFFBAC1C8.toInt() }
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

    /** Cell of the open floating page under a point (inverse of its transform), or -1. */
    private fun floatCellAt(x: Float, y: Float): Int {
        val (title, body) = tile(floatPage - firstPage)
        val cx = title.centerX()
        val cy = (title.top + body.bottom) / 2
        val lx = cx + (x - width / 2f) / floatScaleX
        val ly = cy + (y - floatCenterY) / floatScaleY
        return cellAt(floatPage, lx, ly)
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
                // outside the tiles (the dock below) is not ours, except over a floating page
                if (floatPage >= 0) return true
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
        if (floatPage >= 0) {
            // A11 C1081o.f: a tap on an app of the floating page opens it, anywhere else closes the page
            if (floatOpen) {
                val c = floatCellAt(e.x, e.y)
                val item = cells.getOrNull(floatPage)?.getOrNull(c)
                if (c >= 0 && item != null) callbacks?.onFloatItemTap(floatPage, c) else closeFloat()
            }
            return true
        }
        if (editMode) {
            val p = pageAt(e.x, e.y)
            if (p < 0 || p >= cells.size) return true
            val (title, _) = tile(p - firstPage)
            when {
                title.contains(e.x, e.y) && e.x < title.left + spec!!.f("eye_icon_width") * scale -> callbacks?.onEyeTap(p)
                title.contains(e.x, e.y) && e.x > title.right - spec!!.f("lock_icon_width") * scale -> callbacks?.onLockTap(p)
                // A11 Page.n in edit mode: the cover of a hidden page shows it again, of a locked page unlocks it
                pages.getOrNull(p)?.hidden == true -> callbacks?.onEyeTap(p)
                pages.getOrNull(p)?.locked == true -> callbacks?.onLockTap(p)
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
