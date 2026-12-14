package org.smartiscan.themepicker

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.LruCache
import org.smartiscan.sdk.theme.ThemeInfo
import org.smartiscan.sdk.theme.ThemeManager
import java.util.Locale

/**
 * The themes of the picker (A11 ThemeChooserActivity "本地主题"): every installed theme (user 2026-12-08: a theme
 * whose apk was removed can still be chosen back), the A11 launcher themes first in the A11 order, then the others
 * by name. Previews come from the daemon (any theme, not only the current one), loaded off the main thread.
 */
object ThemeCatalog {
    /** A11 local theme order: 经典黑 (the A11 common pack), 经典蓝, 毛玻璃, 叶绿, 竹青, 鸦青. */
    private val ORDER = listOf(
        "org.smartiscan.a11.common", "org.smartiscan.a11.launcher.lightblue", "org.smartiscan.a11.launcher.aero",
        "org.smartiscan.a11.launcher.leaf", "org.smartiscan.a11.launcher.bamboo", "org.smartiscan.a11.launcher.raven",
    )

    fun themes(ctx: Context): List<ThemeInfo> {
        val loc = Locale.getDefault()
        val all = try {
            ThemeManager.from(ctx).installed
        } catch (e: SecurityException) {
            emptyList()
        }
        return all.sortedWith(compareBy<ThemeInfo>({ ORDER.indexOf(it.id).let { i -> if (i < 0) Int.MAX_VALUE else i } }, { it.getName(loc) }))
    }

    /** The placeholder default theme the daemon always has (daemon theme.rs DEFAULT_ID); it has no pictures of its own. */
    const val DEFAULT_ID = "org.smartiscan.default"

    /**
     * The themes a chooser outside the desktop offers (setup wizard): [themes] without the placeholder default
     * (it has no pictures), the ones with an error, and the ones without any preview. Previews are read (and kept
     * in the cache the tiles use), so call it off the hot path.
     */
    fun pickable(ctx: Context, cells: Int): List<ThemeInfo> {
        val tm = ThemeManager.from(ctx)
        val names = previewNames(cells, false)
        return themes(ctx).filter { t ->
            t.id != DEFAULT_ID && t.error == null && (cache.get("${t.id}|${names.joinToString(",")}") != null ||
                names.firstNotNullOfOrNull { n -> try { tm.getPreview(t.id, n) } catch (e: Exception) { null } }
                    ?.also { cache.put("${t.id}|${names.joinToString(",")}", it) } != null)
        }
    }

    fun name(t: ThemeInfo): String = t.getName(Locale.getDefault()).ifEmpty { t.id }

    /** A11 previews come for the 12 and the 20 grid; 9 shows the 12 ones, 16 the 20 ones. [cells]: the desktop grid. */
    fun gridSuffix(cells: Int): String = if (cells >= 16) "20" else "12"

    /** Preview names to try for a tile (small) or the theme page (large), first match wins. */
    fun previewNames(cells: Int, large: Boolean): List<String> {
        val g = gridSuffix(cells)
        return listOf(if (large) "chooser_large_$g" else "chooser_small_$g", "preview_$cells", "preview_16", "preview_9")
    }

    private val cache = object : LruCache<String, Drawable>(24) {}
    private val worker by lazy { Handler(HandlerThread("theme-previews").apply { start() }.looper) }
    private val main = Handler(Looper.getMainLooper())

    /** Loads the first preview of [names] of theme [id] and hands it (or null) to [done] on the main thread. */
    fun preview(ctx: Context, id: String, names: List<String>, done: (Drawable?) -> Unit) {
        val key = "$id|${names.joinToString(",")}"
        cache.get(key)?.let { done(it.constantState?.newDrawable() ?: it); return }
        val app = ctx.applicationContext
        worker.post {
            val tm = ThemeManager.from(app)
            val d = names.firstNotNullOfOrNull { n ->
                try {
                    tm.getPreview(id, n)
                } catch (e: Exception) {
                    null
                }
            }
            if (d != null) cache.put(key, d)
            main.post { done(d) }
        }
    }

    /** A11 drawable/background: the framework common_bg tiled (launcher.picker.background, a nine-patch at rest). */
    fun tiledBackground(ctx: Context): Drawable? {
        val d = ThemeManager.from(ctx).getDrawable("launcher.picker.background") ?: return null
        val w = d.intrinsicWidth.takeIf { it > 0 } ?: return d
        val h = d.intrinsicHeight.takeIf { it > 0 } ?: return d
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, w, h)
        d.draw(Canvas(b))
        return BitmapDrawable(ctx.resources, b).apply { setTileModeXY(Shader.TileMode.REPEAT, Shader.TileMode.REPEAT) }
    }

    fun clearCache() = cache.evictAll()
}
