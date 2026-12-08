package org.smartiscan.launcher.ui

import android.content.Context
import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.os.UserHandle
import android.util.LruCache
import org.smartiscan.launcher.layout.LayoutSpec
import org.smartiscan.sdk.theme.ThemeManager
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Icons with the A11 drop shadow (A11 C0933g.m6705a): the icon at icon_size_origin inside a square of
 * icon_size_with_shadow, (side - icon)/2 from the left and half that from the top; below it, for each
 * radius r of icon_shadow_radius, the icon's alpha blurred by r in the matching colour, moved down by
 * r + round(sqrt(r)). Sizes are design pixels times [scale]. TODO(verify): A11 also cut the outer blur
 * (BlurMaskFilter OUTER); compared on screen in stage 4.
 */
class IconFactory(private val ctx: Context, private val skin: LauncherSkin) {
    private val cache = LruCache<String, Bitmap>(256)
    private val launcherApps = ctx.getSystemService(LauncherApps::class.java)

    fun clear() = cache.evictAll()

    /** Theme icon (icons/<package>), else the app's own icon (A11 drew unknown apps the same way). */
    fun rawIcon(component: android.content.ComponentName, user: UserHandle): Drawable? {
        ThemeManager.from(ctx).getAppIcon(component.packageName)?.let { return it }
        val info = launcherApps.resolveActivity(android.content.Intent().setComponent(component), user) ?: return null
        return ctx.packageManager.getUserBadgedIcon(info.getIcon(0), user)
    }

    /** Icon of a pinned shortcut (the app draws it; A11 gives it the app icon shadow too). */
    fun rawShortcutIcon(packageName: String, shortcutId: String, user: UserHandle): Drawable? = try {
        val info = launcherApps.getShortcuts(android.content.pm.LauncherApps.ShortcutQuery().setPackage(packageName)
            .setShortcutIds(listOf(shortcutId)).setQueryFlags(android.content.pm.LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED), user)
            ?.firstOrNull()
        info?.let { launcherApps.getShortcutIconDrawable(it, ctx.resources.displayMetrics.densityDpi) }
    } catch (e: Exception) {
        // no shortcut host permission (not the default home) or the app is gone
        null
    }

    fun icon(key: String, spec: LayoutSpec, scale: Float, transparent: Boolean, source: () -> Drawable?): Bitmap? {
        val ck = "$key|${spec.i("icon_size_origin")}|${spec.i("icon_size_with_shadow")}|$scale|$transparent"
        cache.get(ck)?.let { return it }
        val d = source() ?: return null
        val b = withShadow(d, spec.f("icon_size_origin") * scale, spec.f("icon_size_with_shadow") * scale, scale, transparent)
        cache.put(ck, b)
        return b
    }

    /** A ready bitmap under [key] (folder previews). */
    fun cached(key: String, make: () -> Bitmap?): Bitmap? {
        cache.get(key)?.let { return it }
        val b = make() ?: return null
        cache.put(key, b)
        return b
    }

    private fun withShadow(d: Drawable, iconPx: Float, sidePx: Float, scale: Float, transparent: Boolean): Bitmap {
        val icon = iconPx.roundToInt().coerceAtLeast(1)
        val side = sidePx.roundToInt().coerceAtLeast(icon)
        val out = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val src = Bitmap.createBitmap(icon, icon, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, icon, icon)
        d.draw(Canvas(src))
        val left = (side - icon) / 2f
        val top = left / 2f
        val radius = skin.iconShadowRadius()
        val colors = skin.iconShadowColors(transparent)
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val alpha = src.extractAlpha()
        for (i in radius.indices) {
            val r = radius[i].toFloat()
            p.color = colors.getOrElse(i) { colors.last() }
            p.maskFilter = BlurMaskFilter(r * scale * 1.5f, BlurMaskFilter.Blur.NORMAL)
            val dy = (r + sqrt(r).roundToInt()) * scale + if (transparent) 2f * scale else 0f
            c.drawBitmap(alpha, left, top + dy, p)
        }
        alpha.recycle()
        c.drawBitmap(src, left, top, Paint(Paint.FILTER_BITMAP_FLAG))
        src.recycle()
        return out
    }
}
