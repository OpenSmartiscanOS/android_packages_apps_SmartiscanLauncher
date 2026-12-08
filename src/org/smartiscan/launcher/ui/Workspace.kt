package org.smartiscan.launcher.ui

import android.content.Context
import android.view.MotionEvent
import android.view.VelocityTracker

import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.OverScroller
import kotlin.math.abs

/**
 * Horizontally paged desktop. Pages are full-width [PageView]s side by side; a drag moves them, a
 * fling or a drag past half a page goes to the next one. TODO(verify): A11 page switch curve and
 * the edge resistance (stage 5).
 */
class Workspace(context: Context) : ViewGroup(context) {
    interface Callbacks {
        fun onCellTap(page: Int, cell: Int)
        fun onPageChanged(page: Int, offset: Float)
        /** Long press on a cell; true if a drag starts (the Launcher then takes the touch stream). */
        fun onCellLongPress(page: Int, cell: Int, x: Float, y: Float): Boolean
    }

    private var longPressed = false
    private val longPress = Runnable {
        val page = pages.getOrNull(currentPage) ?: return@Runnable
        val cell = page.cellAt(downX, downY)
        if (cell >= 0 && callbacks?.onCellLongPress(currentPage, cell, downX, downY) == true) longPressed = true
    }

    var callbacks: Callbacks? = null
    private val scroller = OverScroller(context)
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val minFling = ViewConfiguration.get(context).scaledMinimumFlingVelocity * 4
    private var velocity: VelocityTracker? = null
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var dragging = false
    var currentPage = 0
        private set

    val pages: List<PageView> get() = (0 until childCount).map { getChildAt(it) as PageView }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        for (i in 0 until childCount) {
            getChildAt(i).measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
        }
        setMeasuredDimension(w, h)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l
        for (i in 0 until childCount) getChildAt(i).layout(i * w, 0, (i + 1) * w, b - t)
        if (changed) scrollTo(currentPage * w, 0)
    }

    fun setPage(page: Int) {
        currentPage = page.coerceIn(0, (childCount - 1).coerceAtLeast(0))
        scroller.forceFinished(true)
        scrollTo(currentPage * width, 0)
        report()
    }

    fun snapTo(page: Int) {
        currentPage = page.coerceIn(0, (childCount - 1).coerceAtLeast(0))
        val dx = currentPage * width - scrollX
        scroller.startScroll(scrollX, 0, dx, 0, (250 + abs(dx) * 150 / width.coerceAtLeast(1)).coerceAtMost(400))
        postInvalidateOnAnimation()
    }

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            scrollTo(scroller.currX, 0)
            postInvalidateOnAnimation()
        }
    }

    override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
        super.onScrollChanged(l, t, oldl, oldt)
        report()
    }

    private fun report() {
        if (width > 0) callbacks?.onPageChanged(currentPage, scrollX.toFloat() / width)
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x; downY = ev.y; lastX = ev.x
                dragging = !scroller.isFinished
            }
            MotionEvent.ACTION_MOVE -> if (!dragging && abs(ev.x - downX) > slop && abs(ev.x - downX) > abs(ev.y - downY)) dragging = true
        }
        return dragging
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        val vt = velocity ?: VelocityTracker.obtain().also { velocity = it }
        vt.addMovement(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x; downY = ev.y; lastX = ev.x
                longPressed = false
                if (!scroller.isFinished) { scroller.forceFinished(true); dragging = true }
                else postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_MOVE -> {
                if (longPressed) return true
                if (abs(ev.x - downX) > slop || abs(ev.y - downY) > slop) removeCallbacks(longPress)
                if (!dragging && abs(ev.x - downX) > slop) { dragging = true; lastX = ev.x }
                if (dragging) {
                    val max = ((childCount - 1) * width).coerceAtLeast(0)
                    var dx = lastX - ev.x
                    // half resistance past the first and last page
                    if (scrollX + dx < 0 || scrollX + dx > max) dx /= 2
                    scrollBy(dx.toInt(), 0)
                    lastX = ev.x
                }
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(longPress)
                if (longPressed) {
                    longPressed = false
                } else if (dragging) {
                    vt.computeCurrentVelocity(1000)
                    val v = vt.xVelocity
                    val target = when {
                        v > minFling -> currentPage - 1
                        v < -minFling -> currentPage + 1
                        else -> ((scrollX + width / 2) / width.coerceAtLeast(1))
                    }
                    snapTo(target)
                } else {
                    val page = pages.getOrNull(currentPage)
                    if (page != null) {
                        val cell = page.cellAt(ev.x, ev.y)
                        if (cell >= 0) callbacks?.onCellTap(currentPage, cell)
                    }
                }
                dragging = false
                vt.recycle(); velocity = null
            }
            MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPress)
                longPressed = false
                if (dragging) snapTo(currentPage)
                dragging = false
                vt.recycle(); velocity = null
            }
        }
        return true
    }

}
