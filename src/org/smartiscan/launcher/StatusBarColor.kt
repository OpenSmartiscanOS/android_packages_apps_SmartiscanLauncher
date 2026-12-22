package org.smartiscan.launcher

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Handler
import android.os.HandlerThread
import android.provider.Settings
import android.util.Log
import org.smartiscan.launcher.ui.LauncherSkin

/**
 * The status bar icon colour while the desktop is on top (A11 LauncherSmartisanNew C0915b: the window asks the
 * status bar for launcher.status_bar_icon_color, USER_CUSTOMIZED). On the gaussian themes (aero, trans, glime) A11
 * uses the "_light" colour when the top of the wallpaper is light (Constants.initGaussianDarkLight: top 90 px,
 * scaled to 1/5, mean of 0.21 R + 0.72 G + 0.07 B, light from 0.6 x 256 up).
 *
 * Published as Settings.Secure [KEY] = "<package>:#AARRGGBB" (empty: none), only when the theme or the wallpaper
 * changes; SystemUI applies it while this package owns the status bar (P1.3, docs/rebuild/systemui-p13.md).
 */
class StatusBarColor(private val ctx: Context, private val skin: LauncherSkin) {
    fun update() {
        worker.removeCallbacksAndMessages(null)
        worker.post {
            val value = compute()?.let { ctx.packageName + ":#" + String.format("%08X", it) } ?: ""
            val cr = ctx.contentResolver
            if (Settings.Secure.getString(cr, KEY) != value) Settings.Secure.putString(cr, KEY, value)
        }
    }

    private fun compute(): Int? {
        val base = skin.color("status_bar_icon_color", 0).takeIf { it != 0 } ?: return null
        if (!skin.gaussian) return base
        val light = skin.color("status_bar_icon_color_light", 0).takeIf { it != 0 } ?: return base
        return if (topIsLight() == true) light else base
    }

    /** A11 C0915b.m6363f + m6262a on the current wallpaper. Null when it cannot be read. */
    private fun topIsLight(): Boolean? = try {
        val d = WallpaperManager.getInstance(ctx).drawable
        if (d == null) null else {
            val m = ctx.resources.displayMetrics
            val w = (m.widthPixels / 5).coerceAtLeast(1)
            val h = (m.heightPixels / 5).coerceAtLeast(1)
            val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            d.setBounds(0, 0, w, h)
            d.draw(Canvas(b))
            val rows = (90f * m.widthPixels / 1080f / 5f).toInt().coerceIn(1, h)
            var sum = 0.0
            for (y in 0 until rows) for (x in 0 until w) {
                val p = b.getPixel(x, y)
                sum += 0.21 * Color.red(p) + 0.72 * Color.green(p) + 0.07 * Color.blue(p)
            }
            b.recycle()
            sum / (rows * w) >= 0.6 * 256
        }
    } catch (e: Exception) {
        Log.w("SmtLauncher", "wallpaper not readable for the status bar colour", e)
        null
    }

    companion object {
        const val KEY = "smartiscan_statusbar_home_color"
        private val worker by lazy { Handler(HandlerThread("launcher-statusbar").apply { start() }.looper) }

        /**
         * Clear the desktop status bar override when a light non-home activity in the same package
         * (ThemeChooserActivity / ThemeItemActivity) is on top, so SystemUI honours light status bars.
         */
        fun clear(ctx: Context) {
            val app = ctx.applicationContext
            worker.removeCallbacksAndMessages(null)
            worker.post {
                val cr = app.contentResolver
                if (!Settings.Secure.getString(cr, KEY).isNullOrEmpty()) {
                    Settings.Secure.putString(cr, KEY, "")
                }
            }
        }
    }
}
