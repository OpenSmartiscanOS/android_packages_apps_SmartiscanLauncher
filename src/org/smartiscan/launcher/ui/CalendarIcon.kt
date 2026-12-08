package org.smartiscan.launcher.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import org.smartiscan.launcher.layout.LayoutSpec
import java.util.Calendar
import kotlin.math.roundToInt

/**
 * The A11 live calendar icon (CalendarView) of the calendar app.
 *
 * The icon is launcher.tex.calendar_bg, _flip, _ring and the day image (launcher.calendar_day frame
 * day - 1) at calendar_day_offsetx/y, calendar_day_w x _h on a calendar_back_size square (A11
 * CalendarView.a(): the texture the cell shows, with the usual icon shadow).
 *
 * When the date changes while the desktop shows, A11 plays the page flip (CalendarView.b(boolean)) over
 * the icon: bg, ring and the page underneath stay, the flip sheet with the page on top moves right by
 * calendar_right_distance (0.6 s from 0.12 s, Cubic.INOUT), down by calendar_down_distance (0.72 s,
 * Cubic.INOUT), turns by calendar_rotation_angenle (0.6 s from 0.12 s) and fades out (0.36 s from 0.36 s,
 * Cubic.OUT). Forward: the old day flies off the new one; back in time: the new day flies in, reversed.
 * Checked against A11 emulator-5582 at midnight (the sheet turns counter-clockwise going down-right).
 * TODO(verify): the gaussian variant (A11 fades the parts in first there).
 */
class CalendarIcon(private val ctx: Context, private val skin: LauncherSkin) {
    /** Package of the calendar app (A11: its CalendarSmartisan), or null. */
    val packageName: String? by lazy {
        ctx.packageManager.resolveActivity(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALENDAR), 0)
            ?.activityInfo?.packageName
    }

    /** Day of month the icons show. */
    var day = today()
        private set

    private class Flip(val top: Int, val under: Int, val forward: Boolean, val start: Long)
    private var flip: Flip? = null

    fun today(): Int = Calendar.getInstance().get(Calendar.DAY_OF_MONTH)

    private fun dayImage(d: Int): Drawable? = skin.frames0("calendar_day").getOrNull(d - 1)

    /** False if the theme has no calendar textures: then the app's icon is used. */
    fun available(): Boolean = skin.tex("calendar_bg") != null && dayImage(day) != null

    /** The static icon for [day] at calendar_back_size (design px of the spec, drawn at [RES] px). */
    fun compose(spec: LayoutSpec, d: Int = day): Drawable? {
        val bg = skin.tex("calendar_bg") ?: return null
        val img = dayImage(d) ?: return null
        val bs = spec.f("calendar_back_size").takeIf { it > 0f } ?: return null
        val b = Bitmap.createBitmap(RES, RES, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.scale(RES / bs, RES / bs)
        draw(c, bg, 0f, 0f, bs, bs)
        draw(c, skin.tex("calendar_flip"), 0f, 0f, bs, bs)
        draw(c, skin.tex("calendar_ring"), 0f, 0f, bs, bs)
        drawDay(c, spec, img)
        return BitmapDrawable(ctx.resources, b)
    }

    /**
     * The date changed (A11 CalendarView.l): [animate] plays the flip, else the icons just show the new day.
     * True if the day is different.
     */
    fun update(animate: Boolean, now: Long): Boolean {
        val d = today()
        if (d == day) return false
        val forward = isForward(day, d)
        flip = if (animate) Flip(if (forward) day else d, if (forward) d else day, forward, now) else null
        day = d
        return true
    }

    /** A11 CalendarView compares the midnights: a later date flips forward, an earlier one back. */
    private var lastMidnight = midnight()

    private fun isForward(@Suppress("UNUSED_PARAMETER") old: Int, @Suppress("UNUSED_PARAMETER") new: Int): Boolean {
        val m = midnight()
        val forward = m >= lastMidnight
        lastMidnight = m
        return forward
    }

    private fun midnight(): Long = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    fun flipping(now: Long): Boolean {
        val f = flip ?: return false
        if (now - f.start >= FLIP_MS) { flip = null; return false }
        return true
    }

    /**
     * Draws the flip over the calendar icon whose icon square is at [l], [t], [size] px (the icon without
     * its shadow). Nothing when no flip is playing.
     */
    fun drawFlip(c: Canvas, spec: LayoutSpec, l: Float, t: Float, size: Float, now: Long) {
        val f = flip ?: return
        val bs = spec.f("calendar_back_size").takeIf { it > 0f } ?: return
        val s = ((now - f.start) / 1000f).coerceAtLeast(0f)
        fun seg(t0: Float, d: Float, ease: (Float) -> Float): Float = ease(((s - t0) / d).coerceIn(0f, 1f))
        // forward: 0 -> 1 with the A11 delays; back: 1 -> 0 without them
        val mx = if (f.forward) seg(0.12f, 0.6f, ::inOut) else 1f - seg(0f, 0.6f, ::inOut)
        val my = if (f.forward) seg(0f, 0.72f, ::inOut) else 1f - seg(0f, 0.72f, ::inOut)
        val rot = mx
        val alpha = if (f.forward) 1f - seg(0.36f, 0.36f, ::out) else seg(0f, 0.36f, ::out)
        c.save()
        c.translate(l, t)
        c.scale(size / bs, size / bs)
        draw(c, skin.tex("calendar_bg"), 0f, 0f, bs, bs)
        draw(c, skin.tex("calendar_ring"), 0f, 0f, bs, bs)
        dayImage(f.under)?.let { drawDay(c, spec, it) }
        c.save()
        c.translate(bs / 2 + spec.f("calendar_right_distance") * mx, bs / 2 + spec.f("calendar_down_distance") * my)
        // A11 turns about z (GL, y up): counter-clockwise there is the same on screen
        c.rotate(-spec.f("calendar_rotation_angenle") * rot)
        c.translate(-bs / 2, -bs / 2)
        c.saveLayerAlpha(-bs, -bs, 2 * bs, 2 * bs, (alpha * 255).roundToInt().coerceIn(0, 255))
        draw(c, skin.tex("calendar_flip"), 0f, 0f, bs, bs)
        dayImage(f.top)?.let { drawDay(c, spec, it) }
        c.restore()
        c.restore()
        c.restore()
    }

    private fun drawDay(c: Canvas, spec: LayoutSpec, d: Drawable) {
        val x = spec.f("calendar_day_offsetx")
        val y = spec.f("calendar_day_offsety")
        draw(c, d, x, y, x + spec.f("calendar_day_w"), y + spec.f("calendar_day_h"))
    }

    private fun draw(c: Canvas, d: Drawable?, l: Float, t: Float, r: Float, b: Float) {
        d ?: return
        d.setBounds(l.roundToInt(), t.roundToInt(), r.roundToInt(), b.roundToInt())
        d.draw(c)
    }

    companion object {
        /** Resolution of the composed icon, px (the A11 textures are 256). */
        const val RES = 256
        const val FLIP_MS = 720L

        private fun inOut(t: Float): Float {
            val f = t * 2f
            if (f < 1f) return 0.5f * f * f * f
            val g = f - 2f
            return (g * g * g + 2f) * 0.5f
        }

        private fun out(t: Float): Float { val f = t - 1f; return f * f * f + 1f }
    }
}
