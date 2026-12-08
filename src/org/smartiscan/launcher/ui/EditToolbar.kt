package org.smartiscan.launcher.ui

import android.content.Context
import android.graphics.Canvas
import android.view.MotionEvent
import android.view.View
import org.smartiscan.launcher.layout.LayoutSpec

/**
 * The dock in A11 edit mode: the gear (leave) and the four sorts (usage, colour, install time,
 * category); in the sort preview cancel and confirm; while a selection is dragged the trash (left)
 * and the new folder target (launcher.tex.folder, right). Button centres measured on A11 (1080 px).
 * TODO(verify): button sizes, the pressed look (*_cover textures).
 */
class EditToolbar(context: Context, private val painter: CellPainter, private val skin: LauncherSkin) : View(context) {
    enum class Mode { TOOLS, PREVIEW, DRAG }
    enum class Button { GEAR, SORT_USAGE, SORT_COLOR, SORT_INSTALL, SORT_CATEGORY, CANCEL, CONFIRM, TRASH, FOLDER }

    var spec: LayoutSpec? = null
    var scale = 1f
    var mode = Mode.TOOLS
        set(v) { field = v; invalidate() }
    var hover: Button? = null
        set(v) { if (field != v) { field = v; invalidate() } }
    var onButton: ((Button) -> Unit)? = null

    private fun buttons(): List<Pair<Button, Float>> = when (mode) {
        Mode.TOOLS -> listOf(Button.GEAR to 132f, Button.SORT_USAGE to 372f, Button.SORT_COLOR to 576f,
            Button.SORT_INSTALL to 776f, Button.SORT_CATEGORY to 976f)
        Mode.PREVIEW -> listOf(Button.CANCEL to 256f, Button.CONFIRM to 824f)
        Mode.DRAG -> listOf(Button.TRASH to 100f, Button.FOLDER to 944f)
    }

    private fun size(b: Button): Float = when (b) {
        Button.TRASH -> (spec?.f("trash_width") ?: 179f)
        Button.FOLDER -> 192f
        else -> (spec?.f("setting_button") ?: 108f)
    }

    fun buttonAt(x: Float, y: Float): Button? {
        for ((b, cx) in buttons()) {
            val half = size(b) * scale / 2 + 30 * scale
            if (kotlin.math.abs(x - cx * scale) < half && y >= 0 && y <= height) return b
        }
        return null
    }

    override fun onDraw(canvas: Canvas) {
        val cy = height / 2f
        for ((b, x) in buttons()) {
            val cx = x * scale
            val g = size(b) * scale
            when (b) {
                Button.GEAR -> {
                    painter.drawTexture(canvas, skin.tex("edit_btn_bg"), cx - g / 2, cy - g / 2, cx + g / 2, cy + g / 2)
                    painter.drawTexture(canvas, skin.tex("edit_btn_gear"), cx - g / 2, cy - g / 2, cx + g / 2, cy + g / 2)
                }
                Button.TRASH -> {
                    val h = (spec?.f("trash_height") ?: 238f) * scale
                    val up = if (hover == b) (spec?.f("trash_float_up_height") ?: 60f) * scale else 0f
                    val top = height - (spec?.f("trash_display_height") ?: 102f) * scale - up
                    painter.drawTexture(canvas, skin.tex("trash"), cx - g / 2, top, cx + g / 2, top + h)
                }
                else -> {
                    val name = when (b) {
                        Button.SORT_USAGE -> "sort_by_usage_frequency_icon"
                        Button.SORT_COLOR -> "sort_by_color_icon"
                        Button.SORT_INSTALL -> "sort_by_install_time_icon"
                        Button.SORT_CATEGORY -> "sort_by_category_icon"
                        Button.CANCEL -> if (hover == b) "sort_cancel_cover" else "sort_cancel"
                        Button.CONFIRM -> if (hover == b) "sort_confirm_cover" else "sort_confirm"
                        else -> "folder"
                    }
                    val d = skin.tex(name)
                    // the A11 sort textures are 288 px (cancel/confirm 148), drawn at the gear size
                    val w = g
                    val h = g
                    val k = if (hover == b && b == Button.FOLDER) 1.1f else 1f
                    // the sort buttons sit on the same round button as the gear (A11 capture)
                    if (mode == Mode.TOOLS) painter.drawTexture(canvas, skin.tex("edit_btn_bg"), cx - g / 2, cy - g / 2, cx + g / 2, cy + g / 2)
                    painter.drawTexture(canvas, d, cx - w * k / 2, cy - h * k / 2, cx + w * k / 2, cy + h * k / 2)
                }
            }
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (mode == Mode.DRAG) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> hover = buttonAt(e.x, e.y)
            MotionEvent.ACTION_UP -> {
                val b = buttonAt(e.x, e.y)
                hover = null
                if (b != null) onButton?.invoke(b)
            }
            MotionEvent.ACTION_CANCEL -> hover = null
        }
        return true
    }
}
