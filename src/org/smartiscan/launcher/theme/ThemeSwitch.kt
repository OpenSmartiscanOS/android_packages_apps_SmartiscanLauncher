package org.smartiscan.launcher.theme

import android.app.Activity
import android.app.WallpaperManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.RingtoneManager
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.view.animation.AccelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import org.json.JSONObject
import org.smartiscan.launcher.Launcher
import org.smartiscan.launcher.LauncherSettings
import org.smartiscan.launcher.R
import org.smartiscan.sdk.theme.ThemeInfo
import org.smartiscan.sdk.theme.ThemeManager
import org.smartiscan.ui.app.AlertDialog
import org.smartiscan.ui.app.ProgressDialog

/**
 * Switching the theme as A11 does it (ThemeItemActivity.onClickSettingToChangeTheme, ThemeChangeHandler):
 * 1. the dark loading dialog (SmartisanProgressDialog, launcher.picker.loading frames, 13 ms each) over the theme
 *    page; 2. the page is captured and closed, the desktop comes to the front with the capture on top; 3. the capture
 *    slides down off the screen, the old desktop shows; 4. the desktop fades to black, the theme is applied while
 *    black (the loading dialog again if that takes long); 5. the new desktop fades in.
 * Then the system actions of THEME-SPEC 6 (user 2026-12-08, option B; A11 launcher themes do none of them): the
 * theme's wallpapers if the user said so, the Monet seed (system.seed_color) and the default sounds
 * (sound.<ringtone|notification|alarm>.default, served by [ThemeSoundProvider]). Settings.Secure
 * smartiscan_launcher_theme gets the theme id (A11 Settings.Global launcher_theme).
 * TODO(verify): the durations are read off A11 screen captures (about 120 ms apart), not from the A11 engine code.
 */
object ThemeSwitch {
    private const val TAG = "SmtThemeSwitch"
    /** A11 shows the loading dialog for about 3 captures before the page goes. */
    private const val LOADING_MS = 400L
    private const val SLIDE_MS = 300L
    private const val TO_BLACK_MS = 500L
    private const val FROM_BLACK_MS = 300L
    /** Black longer than this: the loading dialog shows on it. */
    private const val SLOW_MS = 800L
    private const val APPLY_TIMEOUT_MS = 60_000L

    @Volatile var running = false
        private set

    private class Pending(val id: String, val capture: Bitmap?, val wallpaper: Boolean)
    private var pending: Pending? = null
    private val main = Handler(Looper.getMainLooper())
    private val worker by lazy { Handler(HandlerThread("theme-switch").apply { start() }.looper) }

    /** Option B: asks whether the theme's wallpapers replace the current ones, then [then] with the answer. */
    fun ask(ctx: Activity, t: ThemeInfo, then: (Boolean) -> Unit) {
        AlertDialog.Builder(ctx)
            .setTitle(R.string.theme_wallpaper_title)
            .setMessage(ctx.getString(R.string.theme_wallpaper_message, ThemeCatalog.name(t)))
            .setNegativeButton(R.string.theme_wallpaper_keep) { _, _ -> then(false) }
            .setPositiveButton(R.string.theme_wallpaper_change) { _, _ -> then(true) }
            .show()
    }

    fun loadingDialog(ctx: Context): ProgressDialog = ProgressDialog(ctx).apply {
        setDarkTheme(true)
        setCancelable(false)
        setCanceledOnTouchOutside(false)
        setIndeterminateFrames(ThemeManager.from(ctx).getFrames("launcher.picker.loading"), 13)
    }

    /** Steps 1 and 2, on the theme page. */
    fun start(page: Activity, t: ThemeInfo, wallpaper: Boolean) {
        if (running) return
        running = true
        val dialog = loadingDialog(page)
        dialog.show()
        main.postDelayed({
            dialog.dismiss()
            // the next frame: the page without the dialog
            page.window.decorView.post {
                pending = Pending(t.id, capture(page.window.decorView), wallpaper)
                // explicit, so it cannot pick another home app; the switch is carried by [pending]
                page.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                    .setClass(page, Launcher::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED))
                page.overridePendingTransition(0, 0)
                page.finishAffinity()
                page.overridePendingTransition(0, 0)
            }
        }, LOADING_MS)
    }

    private fun capture(v: View): Bitmap? = try {
        Bitmap.createBitmap(v.width.coerceAtLeast(1), v.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888).also { v.draw(Canvas(it)) }
    } catch (e: Exception) {
        null
    }

    /** Steps 3 to 5, on the desktop: [root] is the launcher's root view. False if there is no switch to finish. */
    fun onHome(launcher: Activity, root: ViewGroup): Boolean {
        val p = pending ?: return false
        pending = null
        val shot = ImageView(launcher).apply {
            scaleType = ImageView.ScaleType.FIT_START
            setImageBitmap(p.capture)
            isClickable = true
        }
        val black = View(launcher).apply { setBackgroundColor(0xFF000000.toInt()); alpha = 0f; isClickable = true }
        root.addView(black, FrameLayout.LayoutParams(-1, -1))
        root.addView(shot, FrameLayout.LayoutParams(-1, -1))
        val h = root.height.takeIf { it > 0 } ?: launcher.resources.displayMetrics.heightPixels
        shot.animate().translationY(h.toFloat()).setDuration(SLIDE_MS).setInterpolator(AccelerateInterpolator()).withEndAction {
            root.removeView(shot)
            black.animate().alpha(1f).setDuration(TO_BLACK_MS).withEndAction { applyWhileBlack(launcher, root, black, p) }.start()
        }.start()
        return true
    }

    private fun applyWhileBlack(launcher: Activity, root: ViewGroup, black: View, p: Pending) {
        val tm = ThemeManager.from(launcher)
        var done = false
        var slow: ProgressDialog? = null
        lateinit var listener: ThemeManager.ThemeListener
        val finish = Runnable {
            if (done) return@Runnable
            done = true
            tm.removeListener(listener)
            slow?.dismiss()
            systemActions(launcher.applicationContext, p.id, p.wallpaper)
            black.animate().alpha(0f).setDuration(FROM_BLACK_MS).withEndAction {
                root.removeView(black)
                running = false
            }.start()
        }
        listener = ThemeManager.ThemeListener { info -> if (info.id == p.id) main.post(finish) }
        tm.addListener(launcher.mainExecutor, listener)
        main.postDelayed({ if (!done) slow = loadingDialog(launcher).also { it.show() } }, SLOW_MS)
        main.postDelayed(finish, APPLY_TIMEOUT_MS)
        try {
            if (tm.current?.id == p.id) main.post(finish) else tm.apply(p.id)
        } catch (e: Exception) {
            Log.w(TAG, "apply ${p.id}", e)
            main.post(finish)
        }
    }

    /** THEME-SPEC 6, after the theme is current. Off the main thread. */
    private fun systemActions(ctx: Context, id: String, wallpaper: Boolean) {
        Settings.Secure.putString(ctx.contentResolver, LauncherSettings.THEME, id)
        worker.post {
            val tm = ThemeManager.from(ctx)
            if (wallpaper) {
                val wm = WallpaperManager.getInstance(ctx)
                for ((key, which) in listOf("wallpaper.home.default" to WallpaperManager.FLAG_SYSTEM, "wallpaper.lock.default" to WallpaperManager.FLAG_LOCK)) {
                    try {
                        tm.openWallpaper(key)?.use { wm.setStream(it, null, true, which) }
                    } catch (e: Exception) {
                        Log.w(TAG, "wallpaper $key", e)
                    }
                }
            }
            seedColor(ctx, tm)
            for ((key, type) in listOf("sound.ringtone.default" to RingtoneManager.TYPE_RINGTONE,
                "sound.notification.default" to RingtoneManager.TYPE_NOTIFICATION, "sound.alarm.default" to RingtoneManager.TYPE_ALARM)) {
                try {
                    sound(ctx, tm, key, type)
                } catch (e: Exception) {
                    Log.w(TAG, "sound $key", e)
                }
            }
        }
    }

    /**
     * The theme sound [key] becomes the default of [type] (content://org.smartiscan.theme/sound/<key> always
     * plays the current theme's sound). The user's own choice is kept in smartiscan_theme_sound_prev_<type>
     * and put back when a later theme has no such sound, so the default never points at a missing sound.
     */
    private fun sound(ctx: Context, tm: ThemeManager, key: String, type: Int) {
        val cr = ctx.contentResolver
        val ours = ThemeSoundProvider.uri(key)
        val now = RingtoneManager.getActualDefaultRingtoneUri(ctx, type)
        val isOurs = now != null && now.authority?.substringAfter('@') == ThemeSoundProvider.AUTHORITY
        val prevKey = "smartiscan_theme_sound_prev_$type"
        val has = try { tm.openSound(key)?.also { it.close() } != null } catch (e: Exception) { false }
        if (has) {
            if (!isOurs) Settings.Secure.putString(cr, prevKey, now?.toString() ?: "")
            RingtoneManager.setActualDefaultRingtoneUri(ctx, type, ours)
        } else if (isOurs) {
            // nothing saved (or the user had silence): leave it; a missing theme sound plays the system fallback
            val prev = Settings.Secure.getString(cr, prevKey)?.takeIf { it.isNotEmpty() } ?: return
            RingtoneManager.setActualDefaultRingtoneUri(ctx, type, Uri.parse(prev))
        }
    }

    /**
     * system.seed_color into the A16 Monet setting (theme_customization_overlay_packages, no RRO). As with the
     * sounds, the user's palette is kept (smartiscan_theme_palette_prev, the whole setting) before a theme colours
     * the system, and put back when a later theme has no seed (user 2026-12-09). The palette counts as the theme's
     * while the setting still carries the seed we wrote (smartiscan_theme_palette_applied); if the user picked
     * another palette since, that one is theirs and is left alone.
     */
    private fun seedColor(ctx: Context, tm: ThemeManager) {
        val cr = ctx.contentResolver
        val seed = tm.getColor("system.seed_color", 0)
        val nowStr = Settings.Secure.getString(cr, SEED_SETTING)
        val now = try { JSONObject(nowStr ?: "{}") } catch (e: Exception) { JSONObject() }
        val applied = Settings.Secure.getString(cr, PALETTE_APPLIED)?.takeIf { it.isNotEmpty() }
        val isOurs = applied != null && now.optString(KEY_SOURCE) == "preset" && now.optString(KEY_PALETTE).equals(applied, true)
        if (seed != 0) {
            if (!isOurs) Settings.Secure.putString(cr, PALETTE_PREV, nowStr ?: "")
            val hex = String.format("%08X", seed)
            now.put(KEY_PALETTE, hex)
            now.put(KEY_SOURCE, "preset")
            now.remove("android.theme.customization.color_index")
            now.put(KEY_TIME, System.currentTimeMillis())
            Settings.Secure.putString(cr, PALETTE_APPLIED, hex)
            Settings.Secure.putString(cr, SEED_SETTING, now.toString())
        } else if (isOurs) {
            // back to what the user had; nothing kept = the A16 default (colours from the wallpaper)
            val prev = Settings.Secure.getString(cr, PALETTE_PREV)
            val back = try { JSONObject(prev?.takeIf { it.isNotEmpty() } ?: "{}") } catch (e: Exception) { JSONObject() }
            back.put(KEY_TIME, System.currentTimeMillis())
            Settings.Secure.putString(cr, PALETTE_APPLIED, "")
            Settings.Secure.putString(cr, SEED_SETTING, back.toString())
        }
    }

    private const val SEED_SETTING = "theme_customization_overlay_packages"
    private const val KEY_PALETTE = "android.theme.customization.system_palette"
    private const val KEY_SOURCE = "android.theme.customization.color_source"
    private const val KEY_TIME = "_applied_timestamp"
    private const val PALETTE_PREV = "smartiscan_theme_palette_prev"
    private const val PALETTE_APPLIED = "smartiscan_theme_palette_applied"
}
