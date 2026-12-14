package org.smartiscan.themepicker

import android.app.Activity
import android.app.WallpaperManager
import android.content.Context
import android.media.RingtoneManager
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.provider.Settings
import android.util.Log
import org.json.JSONObject
import org.smartiscan.sdk.theme.ThemeInfo
import org.smartiscan.sdk.theme.ThemeManager
import org.smartiscan.ui.app.AlertDialog
import org.smartiscan.ui.app.ProgressDialog

/**
 * What choosing a theme does besides the switch itself (moved out of the desktop's ThemeSwitch for the setup
 * wizard, P1.6): the wallpaper question (THEME-SPEC 6, option B), the dark loading dialog, and the system actions:
 * the theme's wallpapers if the user said so, the Monet seed (system.seed_color) and the default sounds
 * (sound.<ringtone|notification|alarm>.default, served by the desktop's ThemeSoundProvider, see [ThemeSounds]).
 * Settings.Secure smartiscan_launcher_theme gets the theme id (A11 Settings.Global launcher_theme).
 */
object ThemeActions {
    private const val TAG = "SmtThemeActions"
    /** A theme change waits this long for the daemon to report it. */
    const val APPLY_TIMEOUT_MS = 60_000L
    /** Current launcher theme id (A11 Settings.Global launcher_theme); DEFAULTS.md. */
    const val THEME_SETTING = "smartiscan_launcher_theme"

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

    /** THEME-SPEC 6, after the theme is current. Off the main thread. */
    fun systemActions(ctx: Context, id: String, wallpaper: Boolean, done: (() -> Unit)? = null) {
        Settings.Secure.putString(ctx.contentResolver, THEME_SETTING, id)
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
            try {
                seedColor(ctx, tm)
            } catch (e: Exception) {
                Log.w(TAG, "seed colour", e)
            }
            for ((key, type) in listOf("sound.ringtone.default" to RingtoneManager.TYPE_RINGTONE,
                "sound.notification.default" to RingtoneManager.TYPE_NOTIFICATION, "sound.alarm.default" to RingtoneManager.TYPE_ALARM)) {
                try {
                    sound(ctx, tm, key, type)
                } catch (e: Exception) {
                    Log.w(TAG, "sound $key", e)
                }
            }
            if (done != null) main.post(done)
        }
    }

    /**
     * The theme sound [key] becomes the default of [type] (content://org.smartiscan.theme/sound/<key> always
     * plays the current theme's sound). The user's own choice is kept in smartiscan_theme_sound_prev_<type>
     * and put back when a later theme has no such sound, so the default never points at a missing sound.
     */
    private fun sound(ctx: Context, tm: ThemeManager, key: String, type: Int) {
        val cr = ctx.contentResolver
        val ours = ThemeSounds.uri(key)
        val now = RingtoneManager.getActualDefaultRingtoneUri(ctx, type)
        val isOurs = now != null && now.authority?.substringAfter('@') == ThemeSounds.AUTHORITY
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
