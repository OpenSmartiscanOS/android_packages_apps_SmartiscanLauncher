package org.smartiscan.launcher.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.text.TextPaint
import android.view.MotionEvent
import android.view.View
import org.smartiscan.launcher.layout.LayoutSpec
import org.smartiscan.launcher.model.Item

/**
 * An open folder (A11 bookcase): the desktop hidden (the launcher drops it, only the backdrop stays), the
 * folder title (A11 C1068b: folder_text_font_size * 2, default typeface, app text colour and shadow, centred
 * on folder_title_location_y), the
 * bookcase launcher.tex.folder_open_3_3 (folder_bookcase_width x height) centred on the 3x3 cells of the
 * _folder layout, the items with folder names (app_name_color_in_folder, no shadow), the shelf fronts
 * (folder_open_3_3_cover) on top. More than 9 items: further pages (TODO(verify) A11 paging and dots).
 * TODO(verify): the open animation. A11 on the emulator cuts the icon tops at a line in the first shelf
 * (GL scissor); not copied.
 */
class FolderView(context: Context, private val painter: CellPainter, private val skin: LauncherSkin) : View(context) {
    interface Callbacks {
        fun onItemTap(folder: Item.Folder, index: Int)
        fun onItemLongPress(folder: Item.Folder, index: Int, x: Float, y: Float): Boolean
        fun onTitleTap(folder: Item.Folder)
        fun onClose()
        /** The close animation finished: the launcher hides the view and restores the desktop. */
        fun onCloseDone() {}
    }

    var callbacks: Callbacks? = null
    var spec: LayoutSpec? = null
    var scale = 1f
    var folder: Item.Folder? = null
        set(v) { field = v; page = 0; invalidate() }
    var page = 0
    var hiddenIndex = -1
        set(v) { field = v; invalidate() }

    // ---- open/close animation (A11 C1068b; smartiscan_launcher_transition_anim) ----
    private var animStart = 0L
    private var animating = false
    private var opening = true
    /** Tapped folder icon centre and scale (icon width / bookcase width), view px. */
    private var srcCx = 0f
    private var srcCy = 0f
    private var srcScale = 1f

    val isAnimating: Boolean get() = animating

    /** A11: the window grows out of the tapped icon (300 ms Cubic.OUT). */
    fun startOpen(cx: Float, cy: Float, scale: Float) {
        srcCx = cx; srcCy = cy; srcScale = scale.coerceIn(0.02f, 1f)
        animating = true; opening = true
        animStart = android.os.SystemClock.uptimeMillis()
        invalidate()
    }

    /** A11: the window shrinks back into the icon (300 ms Quad.OUT). */
    fun startClose() {
        if (animating && !opening) return
        animating = true; opening = false
        animStart = android.os.SystemClock.uptimeMillis()
        invalidate()
    }

    /** Skips a running animation (e.g. the folder content changed). */
    fun finishAnimation() {
        if (!animating) return
        animating = false
        if (!opening) callbacks?.onCloseDone()
        invalidate()
    }

    private fun cubicOut(t: Float): Float { val f = t - 1f; return f * f * f + 1f }
    private fun quadOut(t: Float): Float { val f = t - 1f; return 1f - f * f }
    private fun sineOut(t: Float): Float = kotlin.math.sin(t * kotlin.math.PI.toFloat() / 2f)

    /** Bookcase final rect (as in onDraw), px. */
    private fun windowRect(): FloatArray {
        val s = spec!!
        val bw = s.f("folder_bookcase_width") * scale
        val bh = s.f("folder_bookcase_height") * scale
        val cy = (s.pageTop + s.pageHeight / 2) * scale
        return floatArrayOf((width - bw) / 2, cy - bh / 2, bw, bh)
    }

    /** Icon square of the item at folder [index] (first page), view px. */
    fun iconRect(index: Int): android.graphics.RectF? {
        val s = spec ?: return null
        val i = index - page * 9
        if (i < 0 || i > 8) return null
        val item = folder?.items?.getOrNull(index) ?: return null
        val r = cellRect(i)
        return painter.iconRect(item, r[0], r[1], r[2], r[3], s, scale, transparent = false)
    }

    /**
     * Animation state at [now]: openness 0 (at the icon) .. 1 (final), item alpha, title alpha.
     * Ends the animation when the time is up.
     */
    private fun animState(now: Long): FloatArray {
        val t = (now - animStart).toFloat()
        val openness: Float
        val itemA: Float
        val titleA: Float
        if (opening) {
            openness = cubicOut((t / OPEN_MS).coerceIn(0f, 1f))
            itemA = cubicOut((t / OPEN_ITEMS_MS).coerceIn(0f, 1f))
            titleA = if (t < TITLE_DELAY_MS) 0f else sineOut(((t - TITLE_DELAY_MS) / OPEN_ITEMS_MS).coerceIn(0f, 1f))
        } else {
            openness = 1f - quadOut((t / CLOSE_MS).coerceIn(0f, 1f))
            itemA = 1f - cubicOut((t / OPEN_ITEMS_MS).coerceIn(0f, 1f))
            titleA = 1f - cubicOut((t / CLOSE_TITLE_MS).coerceIn(0f, 1f))
        }
        val done = if (opening) t >= OPEN_MS else t >= CLOSE_MS
        return floatArrayOf(if (done) (if (opening) 1f else 0f) else openness, itemA.coerceIn(0f, 1f), titleA.coerceIn(0f, 1f), if (done) 1f else 0f)
    }

    private val title = TextPaint(Paint.ANTI_ALIAS_FLAG)

    private fun cellRect(i: Int): FloatArray {
        val s = spec!!
        val l = s.cellLeft(i % 3) * scale
        val t = s.cellTop(i / 3) * scale
        return floatArrayOf(l, t, s.cellWidth * scale, s.cellHeight * scale)
    }

    override fun onDraw(canvas: Canvas) {
        val s = spec ?: return
        val f = folder ?: return
        val r0 = windowRect()
        val l = r0[0]; val t = r0[1]; val bw = r0[2]; val bh = r0[3]
        val now = android.os.SystemClock.uptimeMillis()
        var openness = 1f
        var itemA = 1f
        var titleA = 1f
        if (animating) {
            val st = animState(now)
            openness = st[0]; itemA = st[1]; titleA = st[2]
            if (st[3] == 1f) {
                animating = false
                if (!opening) {
                    callbacks?.onCloseDone()
                    return
                }
            } else postInvalidateOnAnimation()
        }
        val cx = width / 2f
        val wcy = t + bh / 2
        canvas.save()
        if (openness < 1f) {
            // A11: the window sprite scales and translates between the tapped icon and its final place
            val sc = srcScale + (1f - srcScale) * openness
            val px = srcCx + (cx - srcCx) * openness
            val py = srcCy + (wcy - srcCy) * openness
            canvas.translate(px, py)
            canvas.scale(sc, sc)
            canvas.translate(-cx, -wcy)
        }
        painter.drawTexture(canvas, skin.tex("folder_open_3_3"), l, t, l + bw, t + bh)
        if (titleA > 0f) {
            title.textSize = s.f("folder_text_font_size") * 2 * scale
            title.color = skin.textColor
            title.typeface = android.graphics.Typeface.DEFAULT
            title.alpha = (titleA * 255).toInt()
            title.setShadowLayer(skin.textShadowRadius * scale, skin.textShadowDx * scale, skin.textShadowDy * scale, skin.textShadowColor)
            val tx = android.text.TextUtils.ellipsize(f.title, title, s.f("folder_title_font_max_width") * scale,
                android.text.TextUtils.TruncateAt.END).toString()
            val fm = title.fontMetrics
            val ty = s.f("folder_title_location_y") * scale - (fm.ascent + fm.descent) / 2
            canvas.drawText(tx, (width - title.measureText(tx)) / 2, ty, title)
            title.alpha = 255
        }
        for (i in 0 until 9) {
            val idx = page * 9 + i
            val item = f.items.getOrNull(idx) ?: break
            if (idx == hiddenIndex) continue
            val r = cellRect(i)
            if (openness < 1f || itemA < 1f) {
                // A11: the cells spread out of the folder centre and fade in
                val spread = openness
                val cl = cx + (r[0] + r[2] / 2 - cx) * spread - r[2] / 2
                val ct = wcy + (r[1] + r[3] / 2 - wcy) * spread - r[3] / 2
                if (itemA >= 1f) {
                    painter.drawItem(canvas, item, cl, ct, r[2], r[3], s, scale, false, inFolder = true)
                } else {
                    canvas.saveLayerAlpha(cl, ct, cl + r[2], ct + r[3], (itemA * 255).toInt().coerceIn(0, 255))
                    painter.drawItem(canvas, item, cl, ct, r[2], r[3], s, scale, false, inFolder = true)
                    canvas.restore()
                }
            } else {
                painter.drawItem(canvas, item, r[0], r[1], r[2], r[3], s, scale, false, inFolder = true)
            }
        }
        // the shelf fronts; A11 fades the closed cover separately (TODO(verify) frames), kept static here
        painter.drawTexture(canvas, skin.tex("folder_open_3_3_cover"), l, t, l + bw, t + bh)
        canvas.restore()
    }

    private fun indexAt(x: Float, y: Float): Int {
        val f = folder ?: return -1
        for (i in 0 until 9) {
            val r = cellRect(i)
            if (x >= r[0] && x < r[0] + r[2] && y >= r[1] && y < r[1] + r[3]) {
                val idx = page * 9 + i
                return if (idx < f.items.size) idx else -1
            }
        }
        return -1
    }

    private var downX = 0f
    private var downY = 0f
    private var longPressed = false
    private val longPress = Runnable {
        val f = folder ?: return@Runnable
        val i = indexAt(downX, downY)
        if (i >= 0 && callbacks?.onItemLongPress(f, i, downX, downY) == true) longPressed = true
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val f = folder ?: return false
        if (animating) return true
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; downY = e.y; longPressed = false
                postDelayed(longPress, android.view.ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_MOVE -> if (kotlin.math.abs(e.x - downX) > 20 || kotlin.math.abs(e.y - downY) > 20) removeCallbacks(longPress)
            MotionEvent.ACTION_CANCEL -> removeCallbacks(longPress)
            MotionEvent.ACTION_UP -> {
                removeCallbacks(longPress)
                if (longPressed) return true
                val s = spec ?: return true
                val i = indexAt(e.x, e.y)
                val titleY = s.f("folder_title_location_y") * scale
                when {
                    i >= 0 -> callbacks?.onItemTap(f, i)
                    kotlin.math.abs(e.y - titleY) < 60 * scale -> callbacks?.onTitleTap(f)
                    else -> callbacks?.onClose()
                }
            }
        }
        return true
    }

    companion object {
        /** A11 C1068b X=0.3 s: the window scale/translate, open and close. */
        const val OPEN_MS = 300f
        const val CLOSE_MS = 300f
        /** A11 the cells fade over 250 ms, the title over 250 ms after 100 ms, closing title 150 ms. */
        const val OPEN_ITEMS_MS = 250f
        const val TITLE_DELAY_MS = 100f
        const val CLOSE_TITLE_MS = 150f
    }
}
