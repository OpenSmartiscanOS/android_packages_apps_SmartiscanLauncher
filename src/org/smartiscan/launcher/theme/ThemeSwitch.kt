package org.smartiscan.launcher.theme

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.view.animation.AccelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import org.smartiscan.launcher.Launcher
import org.smartiscan.sdk.theme.ThemeInfo
import org.smartiscan.sdk.theme.ThemeManager
import org.smartiscan.themepicker.ThemeActions
import org.smartiscan.ui.app.ProgressDialog

/**
 * Switching the theme as A11 does it (ThemeItemActivity.onClickSettingToChangeTheme, ThemeChangeHandler):
 * 1. the dark loading dialog (SmartisanProgressDialog, launcher.picker.loading frames, 13 ms each) over the theme
 *    page; 2. the page is captured and closed, the desktop comes to the front with the capture on top; 3. the capture
 *    slides down off the screen, the old desktop shows; 4. the desktop fades to black, the theme is applied while
 *    black (the loading dialog again if that takes long); 5. the new desktop fades in.
 * Then the system actions of THEME-SPEC 6 (wallpaper, Monet seed, sounds, smartiscan_launcher_theme), which live in
 * the shared library as [ThemeActions] (P1.6, the setup wizard does them too).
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

    @Volatile var running = false
        private set

    private class Pending(val id: String, val capture: Bitmap?, val wallpaper: Boolean)
    private var pending: Pending? = null
    private val main = Handler(Looper.getMainLooper())

    /** Steps 1 and 2, on the theme page. */
    fun start(page: Activity, t: ThemeInfo, wallpaper: Boolean) {
        if (running) return
        running = true
        val dialog = ThemeActions.loadingDialog(page)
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
            ThemeActions.systemActions(launcher.applicationContext, p.id, p.wallpaper)
            black.animate().alpha(0f).setDuration(FROM_BLACK_MS).withEndAction {
                root.removeView(black)
                running = false
            }.start()
        }
        listener = ThemeManager.ThemeListener { info -> if (info.id == p.id) main.post(finish) }
        tm.addListener(launcher.mainExecutor, listener)
        main.postDelayed({ if (!done) slow = ThemeActions.loadingDialog(launcher).also { it.show() } }, SLOW_MS)
        main.postDelayed(finish, ThemeActions.APPLY_TIMEOUT_MS)
        try {
            if (tm.current?.id == p.id) main.post(finish) else tm.apply(p.id)
        } catch (e: Exception) {
            Log.w(TAG, "apply ${p.id}", e)
            main.post(finish)
        }
    }
}
