package org.smartiscan.launcher.ui

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.View

/**
 * What is behind the cells (A11 MainView background node "background"):
 * - plain themes: launcher.tex.background, stretched;
 * - gaussian themes (aero, trans, glime): the wallpaper stretched to the window (A11 C0915b.m6342c,
 *   createScaledBitmap to window_width x window_height, not cropped), blurred (A11 GaussianBlurEffect
 *   on a 1/6 size texture);
 * - transparent cells: nothing, the window shows the wallpaper.
 */
class Backdrop(context: Context, private val skin: LauncherSkin) : View(context) {
    enum class Mode { NONE, TEXTURE, BLURRED_WALLPAPER }

    var mode = Mode.NONE
        set(v) {
            if (field == v) return
            field = v
            if (v == Mode.BLURRED_WALLPAPER) loadWallpaper() else small = null
            updateEffect()
            invalidate()
        }

    /** Window height without a 3-button bar, px: the A11 window the wallpaper is stretched to. */
    var windowHeight = 0
        set(v) { field = v; replicaDirty = true; invalidate() }

    /** Blur radius in px (RenderEffect radius). */
    var blurRadius = 0f
        set(v) { field = v; replicaDirty = true; updateEffect() }

    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)

    /** A11 unlock animation: colour multiplied into the background (white = none). */
    var tint = android.graphics.Color.WHITE
        set(v) { if (field != v) { field = v; invalidate() } }
    private var small: Bitmap? = null
    private val worker by lazy { Handler(HandlerThread("launcher-wallpaper").apply { start() }.looper) }

    fun onWallpaperChanged() {
        if (mode == Mode.BLURRED_WALLPAPER) loadWallpaper()
    }

    private fun loadWallpaper() {
        worker.post {
            val b = try {
                val wm = WallpaperManager.getInstance(context)
                val d = wm.drawable ?: return@post
                val w = (resources.displayMetrics.widthPixels / DOWNSCALE).coerceAtLeast(1)
                val h = ((if (windowHeight > 0) windowHeight else resources.displayMetrics.heightPixels) / DOWNSCALE).coerceAtLeast(1)
                Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
                    d.setBounds(0, 0, w, h)
                    d.draw(Canvas(it))
                }
            } catch (e: Exception) {
                Log.w("SmtLauncher", "wallpaper not readable", e)
                null
            }
            post {
                small = b
                replicaDirty = true
                invalidate()
            }
        }
    }

    private fun updateEffect() {
        setRenderEffect(
            if (mode == Mode.BLURRED_WALLPAPER && blurRadius > 0f)
                RenderEffect.createBlurEffect(blurRadius, blurRadius, Shader.TileMode.CLAMP) else null,
        )
    }

    override fun onDraw(canvas: Canvas) {
        when (mode) {
            Mode.NONE -> {}
            Mode.TEXTURE -> skin.tex("background")?.let {
                it.setBounds(0, 0, width, height)
                it.draw(canvas)
            }
            Mode.BLURRED_WALLPAPER -> small?.let {
                val h = if (windowHeight > 0) windowHeight else height
                canvas.drawBitmap(it, null, Rect(0, 0, width, h), paint)
            }
        }
        if (tint != android.graphics.Color.WHITE) {
            if (mode == Mode.NONE) {
                // the system wallpaper behind the window: darken it by the mean of the tint
                val c = tint
                val k = (android.graphics.Color.red(c) + android.graphics.Color.green(c) + android.graphics.Color.blue(c)) / 3
                canvas.drawColor(android.graphics.Color.argb(255 - k, 0, 0, 0))
            } else {
                canvas.drawColor(tint, android.graphics.PorterDuff.Mode.MULTIPLY)
            }
        }
    }

    private val replica = android.graphics.RenderNode("launcher-backdrop-replica")
    private var replicaDirty = true

    /**
     * Draws the blurred wallpaper as this view shows it (window coordinates), for nodes A11 draws with
     * the blur texture (TEXTURE_ID_BLUR_BACKGROUND, e.g. the lock cover of gaussian themes). False when
     * there is none (other modes, not loaded, software canvas).
     */
    fun drawBlurred(canvas: Canvas): Boolean {
        val b = small ?: return false
        if (mode != Mode.BLURRED_WALLPAPER || !canvas.isHardwareAccelerated || width == 0) return false
        if (replicaDirty || replica.width != width || replica.height != height) {
            replica.setPosition(0, 0, width, height)
            replica.setRenderEffect(if (blurRadius > 0f) RenderEffect.createBlurEffect(blurRadius, blurRadius, Shader.TileMode.CLAMP) else null)
            val c = replica.beginRecording(width, height)
            c.drawBitmap(b, null, Rect(0, 0, width, if (windowHeight > 0) windowHeight else height), paint)
            replica.endRecording()
            replicaDirty = false
        }
        canvas.drawRenderNode(replica)
        return true
    }

    companion object {
        /** A11 blur texture: window * 0.5 / 3. */
        const val DOWNSCALE = 6
    }
}
