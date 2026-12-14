package org.smartiscan.launcher.ui

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Log
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.roundToInt

/**
 * The blurred wallpaper the transparent cells put under the dock (A11 C1086t.m9209a "t_blur_background", rebound
 * to "background.png" and shown by the dock_trans node of C1046h): the wallpaper stretched to the screen, blurred
 * once on a 1/6 size bitmap (A11: radius 10 in the transparent theme, i.e. gaussian sigma 3.3 texels at full size,
 * then twice on the 1/6 texture, about 28.5 design px in all) and drawn opaque under the dock, fixed to the screen.
 *
 * Computed on a worker thread when the wallpaper, the screen size or the switch changes; drawing is one small
 * bitmap scaled into the dock (no RenderEffect, nothing per frame).
 */
class WallpaperBlur(private val context: Context, private val onReady: () -> Unit) {

    private val worker by lazy { Handler(HandlerThread("launcher-dock-blur").apply { start() }.looper) }
    private val main = Handler(Looper.getMainLooper())
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC) }
    private var bitmap: Bitmap? = null
    private var screenW = 0
    private var screenH = 0
    private var generation = 0

    /** Recompute for a screen of [w] x [h] px; [sigmaPx] is the blur in screen px. */
    fun update(w: Int, h: Int, sigmaPx: Float) {
        if (w <= 0 || h <= 0) return
        val gen = ++generation
        worker.post {
            val b = try {
                build(w, h, sigmaPx)
            } catch (e: Exception) {
                Log.w("SmtLauncher", "dock blur: wallpaper not readable", e)
                null
            }
            main.post {
                if (gen != generation) return@post
                bitmap = b
                screenW = w
                screenH = h
                onReady()
            }
        }
    }

    fun clear() {
        generation++
        bitmap = null
    }

    /**
     * Draws the part of the screen-fixed blur under the rect ([left], [top]) .. + [w] x [h] (screen px) into
     * 0, 0, w, h of [canvas]. False when there is nothing to draw.
     */
    fun draw(canvas: Canvas, left: Int, top: Int, w: Int, h: Int): Boolean {
        val b = bitmap ?: return false
        if (screenW == 0 || screenH == 0) return false
        val kx = b.width.toFloat() / screenW
        val ky = b.height.toFloat() / screenH
        val src = Rect((left * kx).roundToInt(), (top * ky).roundToInt(),
            ((left + w) * kx).roundToInt(), ((top + h) * ky).roundToInt())
        canvas.drawBitmap(b, src, Rect(0, 0, w, h), paint)
        return true
    }

    private fun build(w: Int, h: Int, sigmaPx: Float): Bitmap? {
        val d = WallpaperManager.getInstance(context).drawable ?: return null
        val sw = (w / DOWNSCALE).coerceAtLeast(1)
        val sh = (h / DOWNSCALE).coerceAtLeast(1)
        val small = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, sw, sh)
        d.draw(Canvas(small))
        val px = IntArray(sw * sh)
        small.getPixels(px, 0, sw, 0, 0, sw, sh)
        blur(px, sw, sh, sigmaPx / DOWNSCALE)
        small.setPixels(px, 0, sw, 0, 0, sw, sh)
        return small
    }

    companion object {
        /** A11 blur texture: window * 0.5 / 3. */
        const val DOWNSCALE = 6

        /** A11 transparent cells: radius 10 (sigma 10/3 texels) at full size, then two passes on 1/6: design px. */
        const val SIGMA_TRANSPARENT = 28.5f

        /** Separable gaussian, edges clamped, opaque result. */
        internal fun blur(px: IntArray, w: Int, h: Int, sigma: Float) {
            if (sigma <= 0.01f) return
            val r = ceil(sigma * 3f).toInt().coerceAtLeast(1)
            val k = FloatArray(2 * r + 1) { val x = (it - r).toFloat(); exp(-x * x / (2f * sigma * sigma)) }
            val sum = k.sum()
            for (i in k.indices) k[i] /= sum
            val tmp = IntArray(px.size)
            pass(px, tmp, w, h, k, r, horizontal = true)
            pass(tmp, px, w, h, k, r, horizontal = false)
        }

        private fun pass(src: IntArray, dst: IntArray, w: Int, h: Int, k: FloatArray, r: Int, horizontal: Boolean) {
            val n = if (horizontal) w else h
            val lines = if (horizontal) h else w
            for (line in 0 until lines) {
                for (i in 0 until n) {
                    var rr = 0f; var gg = 0f; var bb = 0f
                    for (j in -r..r) {
                        val t = (i + j).coerceIn(0, n - 1)
                        val c = if (horizontal) src[line * w + t] else src[t * w + line]
                        val f = k[j + r]
                        rr += ((c shr 16) and 0xff) * f
                        gg += ((c shr 8) and 0xff) * f
                        bb += (c and 0xff) * f
                    }
                    val out = (0xff shl 24) or (rr.roundToInt().coerceIn(0, 255) shl 16) or
                        (gg.roundToInt().coerceIn(0, 255) shl 8) or bb.roundToInt().coerceIn(0, 255)
                    if (horizontal) dst[line * w + i] = out else dst[i * w + line] = out
                }
            }
        }
    }
}
