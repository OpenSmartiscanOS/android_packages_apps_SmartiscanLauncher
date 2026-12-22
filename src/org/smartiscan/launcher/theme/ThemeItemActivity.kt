package org.smartiscan.launcher.theme

import org.smartiscan.themepicker.ThemeActions
import org.smartiscan.themepicker.ThemeCatalog
import org.smartiscan.launcher.LauncherSettings
import android.app.Activity
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.TextView
import org.smartiscan.launcher.R
import org.smartiscan.sdk.theme.ThemeInfo
import org.smartiscan.sdk.theme.ThemeManager
import org.smartiscan.ui.Design
import org.smartiscan.ui.widget.SmallButton
import org.smartiscan.ui.widget.TitleBar

/**
 * One theme (A11 ThemeItemActivity, layout activity_theme_item): white page, title bar "桌面主题" with back and
 * the highlight button "设定" (disabled for the current theme); the large preview 556x1154px centred in the phone
 * frame launcher.picker.phone_large (740x1536px, the R2 frame; A11 values-sw432dp-2242x1080) between the title bar and the strip; at the bottom
 * the strip (launcher.picker.slider_bg, 80dp high, scrolled to the shown theme) of theme dots (58dp wide, dot
 * 48dp 10dp from the top, launcher.picker.dot_selected over the shown one; name 9dp, #969696, #cc000000 shown,
 * the current one "当前" in #33000000). A dot shows that theme; "设定" starts the A11 switch ([ThemeSwitch]).
 */
class ThemeItemActivity : Activity() {
    private val tm get() = ThemeManager.from(this)
    private var themes: List<ThemeInfo> = emptyList()
    private var shown: ThemeInfo? = null
    private lateinit var preview: ImageView
    private lateinit var set: SmallButton
    private lateinit var dots: LinearLayout
    private lateinit var strip: HorizontalScrollView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        themes = ThemeCatalog.themes(this)
        shown = themes.firstOrNull { it.id == intent.getStringExtra(EXTRA_THEME) } ?: themes.firstOrNull { it.isCurrent }
        if (shown == null) {
            finish()
            return
        }
        val root = RelativeLayout(this).apply { setBackgroundColor(0xFFFFFFFF.toInt()) }
        val title = TitleBar(this).apply {
            id = View.generateViewId()
            setTitle(R.string.theme_title)
            addLeftIcon("widget.titlebar.back").setOnClickListener { finish() }
        }
        set = SmallButton(this).apply {
            buttonStyle = SmallButton.Style.HIGHLIGHT
            setText(R.string.theme_apply)
            setOnClickListener { onSet() }
        }
        title.addRightView(set)
        root.addView(title, RelativeLayout.LayoutParams(-1, -2).apply { addRule(RelativeLayout.ALIGN_PARENT_TOP) })
        strip = HorizontalScrollView(this).apply {
            id = View.generateViewId()
            background = tm.getDrawable("launcher.picker.slider_bg")
            isHorizontalScrollBarEnabled = false
        }
        dots = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        strip.addView(dots, FrameLayout.LayoutParams(-2, px(200f)))
        root.addView(strip, RelativeLayout.LayoutParams(-1, -2).apply { addRule(RelativeLayout.ALIGN_PARENT_BOTTOM) })
        val area = FrameLayout(this)
        preview = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_XY }
        area.addView(preview, FrameLayout.LayoutParams(px(556f), px(1154f), Gravity.CENTER))
        area.addView(ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_XY
            setImageDrawable(tm.getDrawable("launcher.picker.phone_large"))
        }, FrameLayout.LayoutParams(px(740f), px(1536f), Gravity.CENTER))
        root.addView(area, RelativeLayout.LayoutParams(-1, -1).apply {
            addRule(RelativeLayout.BELOW, title.id)
            addRule(RelativeLayout.ABOVE, strip.id)
        })
        root.setOnApplyWindowInsetsListener { v, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, 0)
            // A11 pads the strip by the navigation bar
            strip.setPadding(0, 0, 0, bars.bottom)
            insets
        }
        setContentView(root)
        window.insetsController?.setSystemBarsAppearance(WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
            WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
            WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS)
        buildDots()
        show(shown!!)
        val i = themes.indexOf(shown)
        strip.post { strip.scrollTo((px(145f) * i - (strip.width - px(145f)) / 2).coerceAtLeast(0), 0) }
    }

    override fun onResume() {
        super.onResume()
        org.smartiscan.launcher.StatusBarColor.clear(this)
    }

    private fun buildDots() {
        dots.removeAllViews()
        for (t in themes) {
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                tag = t.id
                setOnClickListener { show(t) }
            }
            val frame = FrameLayout(this)
            val dot = ImageView(this).apply { tag = "dot" }
            frame.addView(dot, FrameLayout.LayoutParams(px(120f), px(120f)))
            frame.addView(ImageView(this).apply {
                tag = "check"
                background = tm.getDrawable("launcher.picker.dot_selected")
                visibility = View.INVISIBLE
            }, FrameLayout.LayoutParams(px(120f), px(120f)))
            item.addView(frame, LinearLayout.LayoutParams(px(120f), px(120f)).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = px(25f) })
            item.addView(TextView(this).apply {
                tag = "name"
                // A11 9dp: not scaled with the font size
                setTextSize(TypedValue.COMPLEX_UNIT_PX, px(22.5f).toFloat())
                isSingleLine = true
                ellipsize = android.text.TextUtils.TruncateAt.END
                maxWidth = px(127.5f)
            }, LinearLayout.LayoutParams(-2, -2).apply { gravity = Gravity.CENTER })
            ThemeCatalog.preview(this, t.id, listOf("chooser_dot")) { dot.setImageDrawable(it) }
            dots.addView(item, LinearLayout.LayoutParams(px(145f), px(200f)))
        }
    }

    private fun show(t: ThemeInfo) {
        shown = t
        preview.setImageDrawable(null)
        ThemeCatalog.preview(this, t.id, ThemeCatalog.previewNames(LauncherSettings.grid(contentResolver).cells, true)) { if (shown == t) preview.setImageDrawable(it) }
        set.isEnabled = !t.isCurrent
        for (i in 0 until dots.childCount) {
            val item = dots.getChildAt(i)
            val th = themes.firstOrNull { it.id == item.tag } ?: continue
            val sel = th.id == t.id
            item.findViewWithTag<View>("check").visibility = if (sel) View.VISIBLE else View.INVISIBLE
            item.findViewWithTag<TextView>("name").apply {
                text = if (th.isCurrent) getString(R.string.theme_current) else ThemeCatalog.name(th)
                setTextColor(when {
                    sel -> 0xCC000000.toInt()
                    th.isCurrent -> 0x33000000
                    else -> 0xFF969696.toInt()
                })
            }
        }
    }

    private fun onSet() {
        val t = shown ?: return
        if (t.isCurrent || ThemeSwitch.running) return
        ThemeActions.ask(this, t) { wallpaper -> ThemeSwitch.start(this, t, wallpaper) }
    }

    private fun px(v: Float) = Design.px(this, v)

    companion object {
        const val EXTRA_THEME = "org.smartiscan.launcher.extra.THEME"
    }
}
