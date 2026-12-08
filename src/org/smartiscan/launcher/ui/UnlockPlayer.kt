package org.smartiscan.launcher.ui

import android.graphics.Color
import org.smartiscan.launcher.layout.UnlockTable

/**
 * One run of the A11 unlock animation (UnlockAnimationXML) on the current page. Times in A11 frames
 * since [start]; before the start every node is in its first state (A11 prepares it when the screen
 * locks, so the desktop is already sunk and dark when the keyguard goes).
 *
 * - bricks: apparent scale (A11 moves them in depth, so they shrink towards the screen centre), darkened
 *   by 1 - alpha and tinted by cell_init_color_for_unlock_animation<N> (tint -> white linearly over the
 *   node); a brick lower than a neighbour gets an inner shadow on that side, (z(neighbour) - z(brick)) /
 *   (3 * cell_width) of the brick, in shadow_init_color_for_unlock_animation (A11 CellOnPage.t);
 * - the dock (888) like a brick with dock_init_color_for_unlock_animation<N>;
 * - the background (999): background_init_color_for_unlock_animation from its first to its second colour,
 *   white when the animation ends.
 *
 * [cellTints] 3 per cell, [dockTint] 3, [background] 6, [shadow] 4 values, percent.
 */
class UnlockPlayer(
    private val grid: UnlockTable.Grid,
    private val cols: Int,
    private val count: Int,
    private val cellWidth: Float,
    private val cellTints: IntArray,
    private val dockTint: IntArray,
    private val background: IntArray,
    shadow: IntArray,
) {
    var start = -1L
        private set
    private val tmp = FloatArray(2)

    val shadowColor: Int = Color.argb(p255(shadow, 3, 50), p255(shadow, 0, 0), p255(shadow, 1, 0), p255(shadow, 2, 0))

    fun begin(now: Long) { start = now }

    fun frame(now: Long): Float = if (start < 0) 0f else (now - start) / grid.frameMs

    fun done(now: Long): Boolean = start >= 0 && now - start >= grid.durationMs

    val durationMs: Long get() = grid.durationMs

    /** Apparent scale of brick [i]. */
    fun cellScale(i: Int, f: Float): Float {
        val n = grid.nodes[i] ?: return 1f
        n.at(f, tmp)
        return tmp[1]
    }

    /** Colour multiplied into brick [i] (opaque, RGB). */
    fun cellColor(i: Int, f: Float): Int = color(grid.nodes[i], f, cellTints, i * 3)

    fun dockScale(f: Float): Float {
        val n = grid.nodes[UnlockTable.DOCK] ?: return 1f
        n.at(f, tmp)
        return tmp[1]
    }

    fun dockColor(f: Float): Int = color(grid.nodes[UnlockTable.DOCK], f, dockTint, 0)

    /** Background colour (A11 setBGModulateColor), white once the animation is over. */
    fun backgroundColor(f: Float, ended: Boolean): Int {
        val n = grid.nodes[UnlockTable.BACKGROUND]
        if (ended || n == null) return Color.WHITE
        var t = f - n.delay
        var k = 0f
        if (t > 0f) {
            // one colour change over the passes (A11 c.b animates every pass from the first to the second colour)
            for (p in n.passes) {
                if (t < p.frames) { k = p.interpolator(t / p.frames); break }
                t -= p.frames
                k = 1f
            }
        }
        return Color.rgb(mix(background, 0, k), mix(background, 1, k), mix(background, 2, k))
    }

    /**
     * Inner shadow widths of brick [i] as fractions of the brick (left, right, top, bottom) into [out]:
     * a neighbour nearer the camera than the brick shades it on that side.
     */
    fun shadows(i: Int, f: Float, out: FloatArray) {
        val z = z(cellScale(i, f))
        val col = i % cols
        fun side(n: Int): Float {
            if (n < 0 || n >= count) return 0f
            val d = z(cellScale(n, f)) - z
            return if (d > 0f) (d / (3f * cellWidth)).coerceAtMost(1f) else 0f
        }
        out[0] = if (col > 0) side(i - 1) else 0f
        out[1] = if (col < cols - 1) side(i + 1) else 0f
        out[2] = side(i - cols)
        out[3] = side(i + cols)
    }

    private fun color(n: UnlockTable.Node?, f: Float, tints: IntArray, at: Int): Int {
        n ?: return Color.WHITE
        n.at(f, tmp)
        val gray = 1f - tmp[0]
        val k = if (n.tintFrames > 0) (f / n.tintFrames).coerceIn(0f, 1f) else 1f
        fun ch(c: Int): Int {
            val tint = pc(tints, at + c, 100) / 100f
            return (255f * gray * (tint + (1f - tint) * k)).toInt().coerceIn(0, 255)
        }
        return Color.rgb(ch(0), ch(1), ch(2))
    }

    private fun mix(a: IntArray, c: Int, k: Float): Int {
        val from = pc(a, c, 0)
        val to = pc(a, c + 3, 100)
        return ((from + (to - from) * k) * 2.55f).toInt().coerceIn(0, 255)
    }

    companion object {
        /** A11 mainCameraZ: depth of the plane where bricks have their size. */
        private const val CAMERA_Z = 3800f

        /** A11 Workspace.a(1, 0, cameraZ, scale): the depth that shows a brick at [scale]. */
        fun z(scale: Float): Float = if (scale == 1f) 0f else CAMERA_Z * (1f - 1f / scale)

        private fun pc(a: IntArray, i: Int, fallback: Int): Int = a.getOrElse(i) { fallback }

        private fun p255(a: IntArray, i: Int, fallback: Int): Int = (pc(a, i, fallback) * 2.55f).toInt().coerceIn(0, 255)
    }
}
