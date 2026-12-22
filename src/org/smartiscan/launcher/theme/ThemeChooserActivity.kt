package org.smartiscan.launcher.theme

import org.smartiscan.themepicker.ThemeCatalog
import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.smartiscan.launcher.LauncherSettings
import org.smartiscan.launcher.R
import org.smartiscan.sdk.theme.ThemeInfo
import org.smartiscan.sdk.theme.ThemeManager
import org.smartiscan.ui.Design
import org.smartiscan.ui.widget.TitleBar

/**
 * The theme list (A11 com.smartisanos.launcher.theme.ThemeChooserActivity, layout theme_preview_gridview):
 * title bar "桌面主题" with back, then on the tiled page background the "本地主题" header (15sp #80000000, 30dp
 * from the left, 11dp/1dp above/below) and a 2 column grid of tiles (theme_preview_block: the small preview
 * 71x140dp 8dp under the top of the phone frame launcher.picker.phone_small, 27dp from the top of the tile; the
 * name 15sp #cc000000 8dp below; "当前" 10sp #66000000 under the current theme; at least 242.5dp high) on the
 * card pieces launcher.picker.tile_<single|top|mid|bottom>_<left|right>. A tap opens [ThemeItemActivity].
 * "在线主题" (online themes) is not shown (no Smartisan server); [onlineThemes] is where it would go.
 * Sizes are the A11 values-sw432dp-2242x1080 / -2340x1080 ones (the R2 and the 1080x2280 reference at 2.5 px
 * per dp), not the plain xxhdpi ones.
 * As in A11 the page closes at once in the transparent mode (Constants.isTransparentTheme).
 */
class ThemeChooserActivity : Activity() {
    private lateinit var grid: LinearLayout
    private val tm get() = ThemeManager.from(this)
    private val listener = ThemeManager.ThemeListener { refresh() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (LauncherSettings.transparent(contentResolver)) {
            finish()
            return
        }
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.background = ThemeCatalog.tiledBackground(this)
        val status = View(this).apply { setBackgroundColor(0xFFFFFFFF.toInt()) }
        root.addView(status, LinearLayout.LayoutParams(-1, 0))
        val title = TitleBar(this).apply {
            setTitle(R.string.theme_title)
            addLeftIcon("widget.titlebar.back").setOnClickListener { finish() }
        }
        root.addView(title, LinearLayout.LayoutParams(-1, -2))
        val scroll = ScrollView(this).apply { overScrollMode = View.OVER_SCROLL_ALWAYS; isVerticalScrollBarEnabled = false }
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(header(R.string.theme_local))
        grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(grid, LinearLayout.LayoutParams(-1, -2))
        onlineThemes(content)
        content.addView(View(this), LinearLayout.LayoutParams(-1, px(5f)))
        scroll.addView(content)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        root.setOnApplyWindowInsetsListener { v, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars())
            status.layoutParams = status.layoutParams.apply { height = bars.top }
            v.setPadding(bars.left, 0, bars.right, bars.bottom)
            insets
        }
        setContentView(root)
        window.insetsController?.setSystemBarsAppearance(WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
            WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
            WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS)
        tm.addListener(mainExecutor, listener)
        refresh()
    }

    override fun onDestroy() {
        if (::grid.isInitialized) tm.removeListener(listener)
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        org.smartiscan.launcher.StatusBarColor.clear(this)
        // a theme apk may have come or gone
        if (::grid.isInitialized) refresh()
    }

    /** A11 not_installed_list: themes of the Smartisan server. Kept for later, nothing shown now (user 2026-12-08). */
    @Suppress("UNUSED_PARAMETER")
    private fun onlineThemes(content: LinearLayout) {}

    private fun header(res: Int) = TextView(this).apply {
        setText(res)
        setTextSize(TypedValue.COMPLEX_UNIT_PX, Design.textPx(this@ThemeChooserActivity, 37.5f))
        setTextColor(0x80000000.toInt())
        setPadding(px(75f), px(27.5f), 0, px(2.5f))
    }

    private fun refresh() {
        val themes = ThemeCatalog.themes(this)
        grid.removeAllViews()
        val rows = (themes.size + 1) / 2
        for (r in 0 until rows) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (c in 0 until 2) {
                val t = themes.getOrNull(r * 2 + c)
                val pos = when {
                    rows == 1 -> "single"
                    r == 0 -> "top"
                    r == rows - 1 -> "bottom"
                    else -> "mid"
                }
                val bgKey = "launcher.picker.tile_${pos}_${if (c == 0) "left" else "right"}"
                row.addView(if (t != null) tile(t, bgKey) else View(this).apply { background = tm.getDrawable(bgKey) },
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
            }
            grid.addView(row, LinearLayout.LayoutParams(-1, -2))
        }
    }

    private fun tile(t: ThemeInfo, bgKey: String): View {
        val v = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            minimumHeight = px(606.25f)
            background = tm.getDrawable(bgKey)
            isClickable = true
            setOnClickListener {
                startActivity(Intent(this@ThemeChooserActivity, ThemeItemActivity::class.java).putExtra(ThemeItemActivity.EXTRA_THEME, t.id))
            }
        }
        val phone = FrameLayout(this)
        val preview = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_XY }
        phone.addView(preview, FrameLayout.LayoutParams(px(177.5f), px(350f), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = px(20f) })
        phone.addView(ImageView(this).apply { background = tm.getDrawable("launcher.picker.phone_small") },
            FrameLayout.LayoutParams(-2, -2))
        v.addView(phone, LinearLayout.LayoutParams(-2, -2).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = px(67.5f) })
        ThemeCatalog.preview(this, t.id, ThemeCatalog.previewNames(LauncherSettings.grid(contentResolver).cells, false)) { preview.setImageDrawable(it) }
        v.addView(TextView(this).apply {
            text = ThemeCatalog.name(t)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, Design.textPx(this@ThemeChooserActivity, 37.5f))
            setTextColor(0xCC000000.toInt())
            isSingleLine = true
            ellipsize = android.text.TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(-2, -2).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = px(20f) })
        if (t.isCurrent) {
            v.addView(TextView(this).apply {
                setText(R.string.theme_current)
                setTextSize(TypedValue.COMPLEX_UNIT_PX, Design.textPx(this@ThemeChooserActivity, 25f))
                setTextColor(0x66000000)
            }, LinearLayout.LayoutParams(-2, -2).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = -px(5f); bottomMargin = px(10f) })
        }
        return v
    }

    private fun px(v: Float) = Design.px(this, v)
}
