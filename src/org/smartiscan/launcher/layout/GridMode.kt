package org.smartiscan.launcher.layout

/**
 * Grid modes (A11 Constants MODE_*): 9/12/16/20 cells on one page, and the page overview of each
 * (A11 "板块视图": 2x2 pages, or 3x3 for the 9 grid).
 */
enum class GridMode(val cells: Int, val rows: Int, val cols: Int) {
    G9(9, 3, 3), G12(12, 4, 3), G16(16, 4, 4), G20(20, 5, 4);

    /** Overview modes of this grid (A11 Constants.checkMatch2). */
    val overviews: List<Overview> get() = when (this) {
        G9 -> listOf(Overview.O36, Overview.O81)
        G12 -> listOf(Overview.O48)
        G16 -> listOf(Overview.O64)
        G20 -> listOf(Overview.O80)
    }

    companion object {
        fun of(cells: Int): GridMode? = entries.firstOrNull { it.cells == cells }
    }
}

/** Overview: [pageRows] x [pageCols] pages of [grid] (A11 getMultiPageRowColumn). */
enum class Overview(val cells: Int, val grid: GridMode, val pageRows: Int, val pageCols: Int) {
    O36(36, GridMode.G9, 2, 2), O81(81, GridMode.G9, 3, 3), O48(48, GridMode.G12, 2, 2),
    O64(64, GridMode.G16, 2, 2), O80(80, GridMode.G20, 2, 2);

    companion object {
        fun of(cells: Int): Overview? = entries.firstOrNull { it.cells == cells }

        /** Default overview of a grid (A11 setDefaultMultiPageMode): the first one. */
        fun defaultFor(grid: GridMode): Overview = grid.overviews.first()
    }
}
