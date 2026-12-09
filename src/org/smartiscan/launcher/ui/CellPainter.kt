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
    private val folderText = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)

    /** The A11 live calendar icon of the calendar app. */
    val calendar = CalendarIcon(ctx, skin)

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
        // names in an open folder (A11 TextNode folder paint): app_name_color_in_folder, no shadow
        folderText.set(text)
        folderText.color = skin.color("app_name_color_in_folder", 0x9A262638.toInt())
        folderText.clearShadowLayer()
    }

    fun drawTexture(c: Canvas, d: Drawable?, l: Float, t: Float, r: Float, b: Float) {
        d ?: return
        d.setBounds(l.toInt(), t.toInt(), r.toInt(), b.toInt())
        d.draw(c)
    }

    /** [l],[t],[w],[h]: the cell in px. [showName]: A11 SHOW_APP_NAME. */
    /**
     * Where [drawItem] puts the icon square of [item] in the cell (l, t, w, h): the bitmap is centred and lifted by
     * icon_offset_y; the square sits centred in it horizontally and a quarter of the shadow margin from its top
     * (IconFactory.withShadow). Null if the item has no icon.
     */
    fun iconRect(item: Item, l: Float, t: Float, w: Float, h: Float, spec: LayoutSpec, scale: Float,
        transparent: Boolean, showName: Boolean = true): android.graphics.RectF? {
        val bmp = iconOf(item, spec, scale, transparent) ?: return null
        val offset = spec.f(if (showName) "icon_offset_y" else "icon_offset_y_without_app_name") * scale
        val bl = l + w / 2f - bmp.width / 2f
        val bt = t + h / 2f - offset - bmp.height / 2f
        val icon = spec.f("icon_size_origin") * scale
        val margin = (bmp.width - icon) / 2f
        return android.graphics.RectF(bl + margin, bt + margin / 2f, bl + margin + icon, bt + margin / 2f + icon)
    }

    fun drawItem(
        c: Canvas, item: Item, l: Float, t: Float, w: Float, h: Float,
        spec: LayoutSpec, scale: Float, transparent: Boolean, showName: Boolean = true, dark: Boolean = false,
        inFolder: Boolean = false, hideIcon: Boolean = false,
    ) {
        val text = if (inFolder) folderText else if (dark) darkText else text
        val cx = l + w / 2f
        val cy = t + h / 2f
        val offset = spec.f(if (showName) "icon_offset_y" else "icon_offset_y_without_app_name") * scale
        val bmp = if (hideIcon) null else iconOf(item, spec, scale, transparent)
        if (bmp != null) {
            val bl = cx - bmp.width / 2f
            val bt = cy - offset - bmp.height / 2f
            c.drawBitmap(bmp, bl, bt, bitmapPaint)
            if (item is Item.App && item.component.packageName == calendar.packageName) {
                val now = android.os.SystemClock.uptimeMillis()
                if (calendar.flipping(now)) {
                    // the icon square inside the shadowed bitmap (IconFactory.withShadow)
                    val icon = spec.f("icon_size_origin") * scale
                    val left = (bmp.width - icon) / 2f
                    calendar.drawFlip(c, spec, bl + left, bt + left / 2f, icon, now)
                }
            }
        }
        if (!showName) return
        val maxW = spec.cellWidth * MAX_NAME_MODULUS * scale
        val label = TextUtils.ellipsize(item.title, text, maxW, TextUtils.TruncateAt.END).toString()
        val fm = text.fontMetrics
        val nameCy = cy - spec.f("name_off_set_y") * scale
        c.drawText(label, cx - text.measureText(label) / 2f, nameCy - (fm.ascent + fm.descent) / 2f, text)
    }

    private fun iconOf(item: Item, spec: LayoutSpec, scale: Float, transparent: Boolean) = when (item) {
        is Item.App -> if (item.component.packageName == calendar.packageName && calendar.available()) {
            icons.icon("calendar:" + calendar.day + "#" + item.user.hashCode(), spec, scale, transparent) {
                calendar.compose(spec) ?: icons.rawIcon(item.component, item.user)
            }
        } else icons.icon(item.component.flattenToString() + "#" + item.user.hashCode(), spec, scale, transparent) {
            icons.rawIcon(item.component, item.user)
        }
        is Item.Folder -> folderIcon(item, spec, scale, transparent)
        is Item.Shortcut -> icons.icon("shortcut:" + item.packageName + "/" + item.shortcutId + "#" + item.user.hashCode(), spec, scale, transparent) {
            icons.rawShortcutIcon(item.packageName, item.shortcutId, item.user)
        }
    }

    /**
     * Folder icon (A11 folder preview): launcher.folder_<variant>_<2_2|3_3> over icon_size_with_shadow, the
     * first 4 (2x2, up to 4 items) or 9 (3x3) icons at folder_preview_* (side, margins, spaces).
     * TODO(verify): A11 chooses dark or light from the wallpaper; dark is used except transparent cells.
     */
    private fun folderIcon(f: Item.Folder, spec: LayoutSpec, scale: Float, transparent: Boolean): android.graphics.Bitmap? {
        val small = f.items.size <= 4
        val n = if (small) "2_2" else "3_3"
        val key = "folder:" + f.items.take(9).joinToString(",") { (it as? Item.App)?.component?.flattenToShortString() ?: it.title } + ":$n"
        return icons.cached("$key|${spec.i("icon_size_with_shadow")}|$scale|$transparent") {
            val side = spec.f("icon_size_with_shadow") * scale
            val b = android.graphics.Bitmap.createBitmap(side.toInt().coerceAtLeast(1), side.toInt().coerceAtLeast(1), android.graphics.Bitmap.Config.ARGB_8888)
            val c = Canvas(b)
            val grid = org.smartiscan.launcher.layout.GridMode.of(spec.rows * spec.cols) ?: org.smartiscan.launcher.layout.GridMode.G20
            skin.grid("folder_${if (transparent) "trans" else "dark"}_$n", grid)?.let { it.setBounds(0, 0, b.width, b.height); it.draw(c) }
            val per = if (small) 2 else 3
            val sl = spec.f("folder_preview_icon_side_length_$n") * scale
            val left = spec.f("folder_preview_left_margin_$n") * scale
            val top = spec.f("folder_preview_top_margin_$n") * scale
            val hs = spec.f("folder_preview_icon_horizontal_space_$n") * scale
            val vs = spec.f("folder_preview_icon_vertical_space_$n") * scale
            f.items.take(per * per).forEachIndexed { i, it ->
                val d = (it as? Item.App)?.let { a -> icons.rawIcon(a.component, a.user) } ?: return@forEachIndexed
                val x = left + (i % per) * (sl + hs)
                val y = top + (i / per) * (sl + vs)
                d.setBounds(x.toInt(), y.toInt(), (x + sl).toInt(), (y + sl).toInt())
                d.draw(c)
            }
            b
        }
    }

    companion object {
        /** A11 dimen max_app_name_length_modulus. */
        const val MAX_NAME_MODULUS = 0.86f
    }
}
