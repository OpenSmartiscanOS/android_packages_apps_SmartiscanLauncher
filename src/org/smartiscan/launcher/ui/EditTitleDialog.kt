package org.smartiscan.launcher.ui

import android.content.Context
import android.graphics.drawable.Drawable
import android.text.InputFilter
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.BaseAdapter
import android.widget.GridView
import android.widget.LinearLayout
import android.widget.TextView
import org.smartiscan.launcher.R
import org.smartiscan.ui.Design
import org.smartiscan.ui.app.AlertDialog
import org.smartiscan.ui.widget.TextField

/**
 * Title dialog of folders and overview pages (A11 EditTitleDialog, layout pre_title_layout): a one line
 * text field (maxLength editText_max_length 30, the current title selected) over a 4 column grid of
 * suggestions (pre_title_list); a suggestion replaces the text. The keyboard opens with the dialog
 * (soft input mode 37 = STATE_ALWAYS_VISIBLE | ADJUST_PAN). [onDone] gets the trimmed text.
 */
object EditTitleDialog {
    fun show(ctx: Context, skin: LauncherSkin, titleRes: Int, current: String, onDone: (String) -> Unit): AlertDialog {
        val pad = Design.px(ctx, DIALOG_PADDING)
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        val text = current.take(MAX_LENGTH)
        val edit = TextField(ctx).apply {
            isSingleLine = true
            filters = arrayOf(InputFilter.LengthFilter(MAX_LENGTH))
            imeOptions = EditorInfo.IME_ACTION_DONE
            setText(text)
            setSelection(text.length)
            requestFocus()
            selectAll()
        }
        root.addView(edit, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            leftMargin = Design.px(ctx, EDIT_MARGIN)
            rightMargin = Design.px(ctx, EDIT_MARGIN)
            bottomMargin = Design.px(ctx, EDIT_MARGIN_BOTTOM)
        })
        val items = ctx.resources.getStringArray(R.array.pre_title_list)
        val grid = GridView(ctx).apply {
            gravity = Gravity.CENTER
            numColumns = 4
            selector = android.graphics.drawable.ColorDrawable(0)
            adapter = Chips(ctx, skin, items)
            setOnItemClickListener { _, _, i, _ ->
                edit.setText(items[i])
                edit.setSelection(items[i].length)
            }
        }
        root.addView(grid, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val dialog = AlertDialog.Builder(ctx)
            .setTitle(titleRes)
            .setView(root)
            .setPositiveButton(R.string.ok) { _, _ -> onDone(edit.text?.toString()?.trim() ?: "") }
            .setNegativeButton(R.string.cancel, null)
            .create()
        dialog.window?.setSoftInputMode(
            WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN)
        dialog.show()
        return dialog
    }

    /** A11 C1041e0: one line, max width 100 px, centred, selector_pre_title, #66000000, 12sp. */
    private class Chips(private val ctx: Context, private val skin: LauncherSkin, private val items: Array<String>) : BaseAdapter() {
        override fun getCount() = items.size
        override fun getItem(position: Int): Any = items[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
            ((convertView as? TextView) ?: TextView(ctx).apply {
                isSingleLine = true
                maxWidth = Design.px(ctx, CHIP_MAX_WIDTH)
                ellipsize = TextUtils.TruncateAt.END
                gravity = Gravity.CENTER
                background = chipBackground()
                setTextColor(CHIP_TEXT)
                setTextSize(TypedValue.COMPLEX_UNIT_PX, Design.textPx(ctx, CHIP_TEXT_SIZE))
            }).apply { text = items[position] }

        /** selector_pre_title (launcher.page_title_tip; a grid item is only ever pressed in touch mode). */
        private fun chipBackground(): Drawable? = skin.drawable("page_title_tip")
    }

    private const val MAX_LENGTH = 30
    /** A11 dialog_padding 16dp. */
    private const val DIALOG_PADDING = 40f
    /** A11 pre_title_layout EditText margins 2dp, bottom 7dp. */
    private const val EDIT_MARGIN = 5f
    private const val EDIT_MARGIN_BOTTOM = 17.5f
    private const val CHIP_MAX_WIDTH = 100f
    private const val CHIP_TEXT = 0x66000000
    /** 12sp. */
    private const val CHIP_TEXT_SIZE = 30f
}
