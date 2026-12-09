package org.smartiscan.launcher.recents

import android.app.Activity
import android.app.WallpaperManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Log
import android.view.PixelCopy
import android.view.ViewTreeObserver
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * A small picture of the desktop for the Smartisan recents (P1.2): A11 RecentsPsp blurs the real desktop
 * behind its window, an A16 recents activity cannot (the home task is stopped and has no snapshot when
 * recents opens from an app), so it draws this picture blurred instead (Launcher3 SmartiscanBackdrop).
 *
 * Taken while the desktop is resumed and has been idle for [IDLE_MS] after its last frame: PixelCopy of our
 * window at 1/[DOWNSCALE] size (asynchronous, no work on the frame or launch path), put over the wallpaper
 * the way the system shows it behind us (centre crop, we set no offsets), written to
 * files/recents/home.png. [HomeSnapshotProvider] serves it.
 */
class HomeSnapshot(private val activity: Activity) {
    private val main = Handler(Looper.getMainLooper())
    private val worker by lazy { Handler(HandlerThread("home-snapshot").apply { start() }.looper) }
    private var resumed = false
    private var wallpaper: Bitmap? = null
    @Volatile private var wallpaperDirty = true

    private val capture = Runnable { take() }
    private val drawListener = ViewTreeObserver.OnDrawListener { if (resumed) schedule() }

    fun onCreate() {
        activity.window.decorView.viewTreeObserver.addOnDrawListener(drawListener)
    }

    fun onResume() {
        resumed = true
        schedule()
    }

    fun onPause() {
        resumed = false
        main.removeCallbacks(capture)
    }

    fun onWallpaperChanged() {
        wallpaperDirty = true
        if (resumed) schedule()
    }

    fun onDestroy() {
        onPause()
        if (activity.window.decorView.viewTreeObserver.isAlive) {
            activity.window.decorView.viewTreeObserver.removeOnDrawListener(drawListener)
        }
    }

    private fun schedule() {
        main.removeCallbacks(capture)
        main.postDelayed(capture, IDLE_MS)
    }

    private fun take() {
        if (!resumed || !activity.hasWindowFocus()) return
        val decor = activity.window.decorView
        if (decor.width == 0 || decor.height == 0) return
        val w = max(1, (decor.width / DOWNSCALE.toFloat()).roundToInt())
        val h = max(1, (decor.height / DOWNSCALE.toFloat()).roundToInt())
        val window = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        try {
            PixelCopy.request(activity.window, window, { result ->
                if (result == PixelCopy.SUCCESS) worker.post { compose(window, decor.width, decor.height) }
                else window.recycle()
            }, worker)
        } catch (e: IllegalArgumentException) {
            // no surface yet
            window.recycle()
        }
    }

    /** Worker thread: wallpaper (centre crop to the screen) under the window pixels, then the file. */
    private fun compose(window: Bitmap, screenW: Int, screenH: Int) {
        val out = Bitmap.createBitmap(window.width, window.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(android.graphics.Color.BLACK)
        smallWallpaper(window.width, window.height, screenW, screenH)?.let { c.drawBitmap(it, 0f, 0f, null) }
        c.drawBitmap(window, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
        window.recycle()
        try {
            val dir = File(activity.filesDir, "recents").apply { mkdirs() }
            val tmp = File(dir, "home.png.tmp")
            FileOutputStream(tmp).use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
            if (!tmp.renameTo(File(dir, FILE))) tmp.delete()
        } catch (e: Exception) {
            Log.w(TAG, "home snapshot not written", e)
        } finally {
            out.recycle()
        }
    }

    private fun smallWallpaper(w: Int, h: Int, screenW: Int, screenH: Int): Bitmap? {
        if (!wallpaperDirty && wallpaper?.width == w && wallpaper?.height == h) return wallpaper
        wallpaperDirty = false
        val d = try {
            WallpaperManager.getInstance(activity).drawable
        } catch (e: Exception) {
            Log.w(TAG, "wallpaper not readable", e)
            null
        } ?: return null.also { wallpaper = null }
        val dw = d.intrinsicWidth.takeIf { it > 0 } ?: screenW
        val dh = d.intrinsicHeight.takeIf { it > 0 } ?: screenH
        // ImageWallpaper: scale to cover the screen, centred (no offsets set)
        val s = max(screenW / dw.toFloat(), screenH / dh.toFloat()) * w / screenW.toFloat()
        val bw = (dw * s).roundToInt()
        val bh = (dh * s).roundToInt()
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        d.bounds = Rect((w - bw) / 2, (h - bh) / 2, (w - bw) / 2 + bw, (h - bh) / 2 + bh)
        d.draw(Canvas(b))
        wallpaper?.recycle()
        wallpaper = b
        return b
    }

    companion object {
        private const val TAG = "SmtHomeSnapshot"
        const val FILE = "home.png"
        /** 1/4 size: blurred by up to 200 px on screen, finer detail is never seen. */
        const val DOWNSCALE = 4
        const val IDLE_MS = 400L
    }
}
