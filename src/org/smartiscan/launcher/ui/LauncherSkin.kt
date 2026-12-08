package org.smartiscan.launcher.ui

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import org.smartiscan.launcher.layout.GridMode
import org.smartiscan.sdk.theme.ThemeManager
import org.smartiscan.ui.Fonts

/**
 * Theme lookups of the launcher (contract launcher.toml). Per grid textures are "launcher.<name>" with
 * a g<N> qualifier, the others "launcher.tex.<name>". Fallbacks are the A11 launcher apk defaults.
 */
class LauncherSkin(private val ctx: Context) {
    private val tm get() = ThemeManager.from(ctx)

    fun grid(name: String, grid: GridMode): Drawable? = tm.getDrawable("launcher.$name", grid.cells)

    /** Cell texture of cell [index] on a page: A11 back((row*cols+col) % N + 1). */
    fun cellTexture(index: Int, grid: GridMode): Drawable? = grid("back${index % grid.cells + 1}", grid)

    private val framesCache = HashMap<String, List<Drawable>>()
    private var framesGeneration = -1L

    /** Frames of a per grid frame animation (launcher.eye_anim / lock_anim), decoded once per theme. */
    fun frames(name: String, grid: GridMode): List<Drawable> {
        val gen = tm.current?.generation ?: 0
        if (gen != framesGeneration) { framesCache.clear(); framesGeneration = gen }
        return framesCache.getOrPut("$name|${grid.cells}") { tm.getFrames("launcher.$name", grid.cells) }
    }

    /** Frames of a frame key that is not per grid (launcher.calendar_day). */
    fun frames0(name: String): List<Drawable> {
        val gen = tm.current?.generation ?: 0
        if (gen != framesGeneration) { framesCache.clear(); framesGeneration = gen }
        return framesCache.getOrPut("$name|0") { tm.getFrames("launcher.$name") }
    }

    fun tex(name: String): Drawable? = tm.getDrawable("launcher.tex.$name")

    /** A launcher resource outside the textures (launcher.<name>). */
    fun drawable(name: String): Drawable? = tm.getDrawable("launcher.$name")

    /** A11 aero/trans/glime: cells over the blurred wallpaper instead of launcher.tex.background. */
    val gaussian: Boolean get() = tm.getInt("launcher.gaussian", 0) == 1

    fun color(name: String, fallback: Int): Int = tm.getColor("launcher.$name", fallback)

    fun int(name: String, fallback: Int): Int = tm.getInt("launcher.$name", fallback)

    fun ints(name: String, fallback: IntArray): IntArray {
        val a = tm.getArray("launcher.$name")
        if (a.isEmpty()) return fallback
        return IntArray(a.size) { i ->
            when (val v = a[i]) {
                is Number -> v.toInt()
                is String -> parseInt(v) ?: fallback.getOrElse(i) { 0 }
                else -> fallback.getOrElse(i) { 0 }
            }
        }
    }

    private fun parseInt(s: String): Int? = when {
        s.startsWith("#") -> s.substring(1).toLongOrNull(16)?.toInt()
        s.startsWith("0x") -> s.substring(2).toLongOrNull(16)?.toInt()
        else -> s.toIntOrNull()
    }

    // --- app names (A11 Constants.app_text_*; launcher.def_apps_* in the theme)

    val textColor get() = color("def_apps_text_color", 0xFFFFFFFF.toInt())
    val textShadowColor get() = color("def_apps_shadow_color", 0x4C000000)
    val textShadowDx get() = int("text_shadow_dx", 0).toFloat()
    val textShadowDy get() = int("text_shadow_dy", 3).toFloat()
    val textShadowRadius get() = int("text_shadow_radius", 1).toFloat()

    fun textTypeface(): Typeface =
        Fonts.typeface(ctx, if (int("text_typeface_bold", 1) == 1) Fonts.WEIGHT_BOLD else Fonts.WEIGHT_REGULAR)

    // --- icon shadow (A11 res arrays icon_shadow_radius / icon_shadow_color[_transparent])

    fun iconShadowRadius(): IntArray = ints("icon_shadow_radius", intArrayOf(9, 3))

    fun iconShadowColors(transparent: Boolean): IntArray =
        if (transparent) intArrayOf(0x0b000000, 0x0f000000)
        else ints("icon_shadow_color", intArrayOf(0x2f000000, 0x3f000000))
}
