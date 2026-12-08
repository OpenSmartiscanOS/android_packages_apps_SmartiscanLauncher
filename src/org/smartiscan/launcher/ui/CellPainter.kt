package org.smartiscan.launcher.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.text.TextPaint
import android.text.TextUtils
import org.smartiscan.launcher.layout.LayoutSpec
import org.smartiscan.launcher.model.Item

/**
 * Draws one cell: icon with shadow and name (A11 C1052a). In A11 (GL, y up) the icon node is moved up
 * by icon_offset_y from the cell centre and the name node by name_off_set_y (negative: down).
 */
class CellPainter(private val ctx: Context, private val skin: LauncherSkin, val icons: IconFactory) {
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val darkText = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)

    /** Per spec and theme: call after a theme or layout change. */
    fun configure(spec: LayoutSpec, scale: Float) {
        text.textSize = spec.f("text_font_size") * scale
        text.typeface = skin.textTypeface()
        text.color = skin.textColor
        text.setShadowLayer(skin.textShadowRadius * scale, skin.textShadowDx * scale, skin.textShadowDy * scale, skin.textShadowColor)
        // names on a lifted brick (A11 *_light colours)
        darkText.set(text)
        darkText.color = skin.color("def_apps_text_color_light", 0x9E000000.toInt())
        darkText.setShadowLayer(skin.textShadowRadius * scale, skin.textShadowDx * scale, skin.textShadowDy * scale,
            skin.color("def_apps_shadow_color_light", 0))
    }

    fun drawTexture(c: Canvas, d: Drawable?, l: Float, t: Float, r: Float, b: Float) {
        d ?: return
        d.setBounds(l.toInt(), t.toInt(), r.toInt(), b.toInt())
        d.draw(c)
    }

    /** [l],[t],[w],[h]: the cell in px. [showName]: A11 SHOW_APP_NAME. */
    fun drawItem(
        c: Canvas, item: Item, l: Float, t: Float, w: Float, h: Float,
        spec: LayoutSpec, scale: Float, transparent: Boolean, showName: Boolean = true, dark: Boolean = false,
    ) {
        val text = if (dark) darkText else text
        val cx = l + w / 2f
        val cy = t + h / 2f
        val offset = spec.f(if (showName) "icon_offset_y" else "icon_offset_y_without_app_name") * scale
        val bmp = iconOf(item, spec, scale, transparent)
        if (bmp != null) c.drawBitmap(bmp, cx - bmp.width / 2f, cy - offset - bmp.height / 2f, bitmapPaint)
        if (!showName) return
        val maxW = spec.cellWidth * MAX_NAME_MODULUS * scale
        val label = TextUtils.ellipsize(item.title, text, maxW, TextUtils.TruncateAt.END).toString()
        val fm = text.fontMetrics
        val nameCy = cy - spec.f("name_off_set_y") * scale
        c.drawText(label, cx - text.measureText(label) / 2f, nameCy - (fm.ascent + fm.descent) / 2f, text)
    }

    private fun iconOf(item: Item, spec: LayoutSpec, scale: Float, transparent: Boolean) = when (item) {
        is Item.App -> icons.icon(item.component.flattenToString() + "#" + item.user.hashCode(), spec, scale, transparent) {
            icons.rawIcon(item.component, item.user)
        }
        // folders and shortcuts: stage 6
        else -> null
    }

    companion object {
        /** A11 dimen max_app_name_length_modulus. */
        const val MAX_NAME_MODULUS = 0.86f
    }
}
