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
    }

    var callbacks: Callbacks? = null
    var spec: LayoutSpec? = null
    var scale = 1f
    var folder: Item.Folder? = null
        set(v) { field = v; page = 0; invalidate() }
    var page = 0
    var hiddenIndex = -1
        set(v) { field = v; invalidate() }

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
        val bw = s.f("folder_bookcase_width") * scale
        val bh = s.f("folder_bookcase_height") * scale
        val cy = (s.pageTop + s.pageHeight / 2) * scale
        val l = (width - bw) / 2
        val t = cy - bh / 2
        painter.drawTexture(canvas, skin.tex("folder_open_3_3"), l, t, l + bw, t + bh)
        title.textSize = s.f("folder_text_font_size") * 2 * scale
        title.color = skin.textColor
        title.typeface = android.graphics.Typeface.DEFAULT
        title.setShadowLayer(skin.textShadowRadius * scale, skin.textShadowDx * scale, skin.textShadowDy * scale, skin.textShadowColor)
        val tx = android.text.TextUtils.ellipsize(f.title, title, s.f("folder_title_font_max_width") * scale,
            android.text.TextUtils.TruncateAt.END).toString()
        val fm = title.fontMetrics
        val ty = s.f("folder_title_location_y") * scale - (fm.ascent + fm.descent) / 2
        canvas.drawText(tx, (width - title.measureText(tx)) / 2, ty, title)
        for (i in 0 until 9) {
            val idx = page * 9 + i
            val item = f.items.getOrNull(idx) ?: break
            if (idx == hiddenIndex) continue
            val r = cellRect(i)
            painter.drawItem(canvas, item, r[0], r[1], r[2], r[3], s, scale, false, inFolder = true)
        }
        painter.drawTexture(canvas, skin.tex("folder_open_3_3_cover"), l, t, l + bw, t + bh)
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
}
