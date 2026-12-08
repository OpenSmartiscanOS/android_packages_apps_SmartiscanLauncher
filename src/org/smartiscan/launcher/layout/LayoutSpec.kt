package org.smartiscan.launcher.layout

import java.math.RoundingMode
import java.text.NumberFormat

/**
 * Geometry of one mode (A11 LayoutProperty after Constants.initCellSize / formatCellHeight), in design
 * pixels of a 1080 wide screen. [windowHeight] is the app area without a 3-button navigation bar,
 * [statusBar] the status bar height, both converted to design pixels.
 */
class LayoutSpec private constructor(
    val values: Map<String, Int>,
    val windowWidth: Int,
    val windowHeight: Int,
    val statusBar: Int,
    val rows: Int,
    val cols: Int,
    val pageRows: Int,
    val pageCols: Int,
) {
    var cellWidth = 0f
        private set
    var cellHeight = 0f
        private set
    var dockHeight = 0f
        private set
    val marginLeft: Float get() = f("page_view_margin_left")
    val marginRight: Float get() = f("page_view_margin_right")
    val marginTop: Float get() = f("page_view_margin_top")
    val marginBottom: Float get() = f("page_view_margin_bottom")
    val spacingH: Float get() = f("cell_spacing_h")
    val spacingV: Float get() = f("cell_spacing_v")

    /** Width and height of one page of cells (A11 createCellPoints). */
    val pageWidth: Float get() = cols * cellWidth + (cols - 1) * spacingH
    val pageHeight: Float get() = rows * cellHeight + (rows - 1) * spacingV

    /** Top of the first row: under the status bar plus the page margin. */
    val pageTop: Float get() = statusBar + marginTop
    val dockTop: Float get() = windowHeight - dockHeight

    fun i(key: String): Int = values[key] ?: throw IllegalArgumentException("no layout value $key")

    fun f(key: String): Float = i(key).toFloat()

    fun has(key: String): Boolean = key in values

    /** Left/top of cell (row, col) of a single page. */
    fun cellLeft(col: Int): Float = marginLeft + col * (cellWidth + spacingH)

    fun cellTop(row: Int): Float = pageTop + row * (cellHeight + spacingV)

    private fun initSingle() {
        val w = windowWidth - marginLeft - marginRight - (cols - 1) * spacingH
        val h = windowHeight - statusBar - f("dock_height") - marginTop - marginBottom - (rows - 1) * spacingV
        cellWidth = w / cols
        dockHeight = f("dock_height")
        formatCellHeight(h, rows)
    }

    private fun initOverview() {
        val pageSpacingH = f("page_spacing_h")
        val pageSpacingV = f("page_spacing_v")
        cellWidth = (windowWidth - marginLeft - marginRight - (pageCols - 1) * pageSpacingH -
            (cols - 1) * pageCols * spacingH) / (cols * pageCols)
        val h = windowHeight - statusBar - f("dock_height") - marginTop - marginBottom -
            pageRows * (f("page_title_height") + f("title_page_spacing")) - (pageRows - 1) * pageSpacingV -
            (rows - 1) * pageRows * spacingV
        dockHeight = f("dock_height")
        formatCellHeight(h, rows * pageRows)
    }

    /** A11 formatCellHeight: round to an even integer, the rest goes to the dock. */
    private fun formatCellHeight(total: Float, count: Int) {
        val nf = NumberFormat.getInstance(java.util.Locale.US)
        nf.maximumFractionDigits = 0
        nf.isGroupingUsed = false
        nf.roundingMode = RoundingMode.HALF_EVEN
        var h = nf.format(total / count).toFloat().toInt()
        if (h and 1 == 1) h--
        cellHeight = h.toFloat()
        dockHeight += total - cellHeight * count
    }

    companion object {
        /**
         * Spec of [grid] (or of its overview [overview]) for a window of the given design size.
         * [transparent]: the A11 transparent theme (no cell textures), keys with suffix "_trans".
         */
        fun create(
            tables: LayoutTables,
            windowHeight: Int,
            statusBar: Int,
            grid: GridMode,
            overview: Overview? = null,
            transparent: Boolean = false,
        ): LayoutSpec {
            val table = tables.tableFor(windowHeight)
            val raw = tables.mode(table, overview?.cells ?: grid.cells)
            val values = withSuffix(raw, if (transparent) "_trans" else null)
            val spec = LayoutSpec(
                values, 1080, windowHeight, statusBar,
                values["page_cell_row_num"] ?: grid.rows, values["page_cell_col_num"] ?: grid.cols,
                overview?.pageRows ?: 1, overview?.pageCols ?: 1,
            )
            if (overview == null) spec.initSingle() else spec.initOverview()
            return spec
        }

        /** The page of an open folder: the 9 grid with the "_folder" keys (A11 PAGE_1_3X3_MODE_FOLDER). */
        fun folder(tables: LayoutTables, windowHeight: Int, statusBar: Int): LayoutSpec {
            val table = tables.tableFor(windowHeight)
            val raw = tables.mode(table, 9)
            val values = withSuffix(raw, "_folder").toMutableMap()
            // A11 makes each icon texture once with the 3x3 sizes (icon_size_origin in icon_size_with_shadow)
            // and stretches it to the quad of the mode; the folder quad is icon_size_with_shadow_folder
            val base = raw["icon_size_with_shadow"] ?: 0
            val origin = raw["icon_size_origin"] ?: 0
            val quad = values["icon_size_with_shadow"] ?: 0
            if (base > 0 && origin > 0) values["icon_size_origin"] = (origin * quad + base / 2) / base
            // A11 initAfterLoadRes: the folder page starts under the status bar on its own
            values["page_view_margin_top"] = (values["page_view_margin_top"] ?: 0) - statusBar
            val spec = LayoutSpec(values, 1080, windowHeight, statusBar, 3, 3, 1, 1)
            spec.initSingle()
            return spec
        }

        /** A11 LayoutPropertyParser: key+suffix replaces key when the table has it. */
        private fun withSuffix(raw: Map<String, Int>, suffix: String?): Map<String, Int> {
            if (suffix == null) return raw
            val out = HashMap(raw)
            for ((k, v) in raw) {
                if (k.endsWith(suffix)) out[k.removeSuffix(suffix)] = v
            }
            return out
        }
    }
}
