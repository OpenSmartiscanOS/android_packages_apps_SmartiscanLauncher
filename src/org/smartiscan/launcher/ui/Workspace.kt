package org.smartiscan.launcher.ui

import android.content.Context
import android.view.MotionEvent
import android.view.VelocityTracker

import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.OverScroller
import kotlin.math.abs
import kotlin.math.pow
import org.smartiscan.launcher.LauncherSettings
import org.smartiscan.ui.Design

/**
 * Horizontally paged desktop. Pages are full-width [PageView]s side by side; a drag moves them, a
 * fling or a drag past half a page goes to the next one.
 *
 * With smartiscan_launcher_transition_anim on (default), the A11 C1073g model: the finger position
 * accumulates raw (1:1 in range), past the first/last page the effective displacement goes through a
 * diminishing table (1000 entries, step width/20, increment step/400^(reached/width), at most about
 * one page wide); on release a velocity past 1000 design px/s turns a page, else the nearest page;
 * the snap is a fixed 300 ms Cubic.OUT. Off: the OverScroller path.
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

    // ---- A11 model (smartiscan_launcher_transition_anim) ----
    private var a11 = true
    private var rawPos = 0f
    private var snapAnimator: android.animation.ValueAnimator? = null
    private var resistTable: FloatArray? = null
    private var resistWidth = 0

    /** A11 Cubic.OUT, interpolator 14. */
    private fun cubicOut(t: Float): Float { val f = t - 1f; return f * f * f + 1f }

    /** Diminishing overscroll table for the current width (A11: 1000 entries, step width/20). */
    private fun resistTable(): FloatArray {
        val w = width.coerceAtLeast(1)
        resistTable?.takeIf { resistWidth == w }?.let { return it }
        val step = w / 20f
        val t = FloatArray(1000)
        var reached = 0f
        for (i in 1 until 1000) {
            reached += step / 400.0.pow((reached / w).toDouble()).toFloat()
            t[i] = reached
        }
        resistTable = t; resistWidth = w
        return t
    }

    /** Effective overscroll displacement for a raw one (pure function, slope 1 at the edge). */
    private fun resist(raw: Float): Float {
        val w = width.coerceAtLeast(1)
        val step = w / 20f
        val n = raw / step
        if (n >= 998f) return resistTable()[998]
        val i = n.toInt().coerceAtLeast(0)
        val f = n - i
        val t = resistTable()
        return t[i] + (t[(i + 1).coerceAtMost(998)] - t[i]) * f
    }

    /** Scroll position for a raw accumulated one: inside the range 1:1, past the edges diminished. */
    private fun mapPos(raw: Float): Float {
        val max = ((childCount - 1) * width).coerceAtLeast(0).toFloat()
        return when {
            raw < 0f -> -resist(-raw)
            raw > max -> max + resist(raw - max)
            else -> raw
        }
    }

    /** A11 fixed 300 ms Cubic.OUT snap of the page float position. */
    private fun animateScrollTo(targetX: Int) {
        snapAnimator?.cancel()
        val from = scrollX
        if (from == targetX) { report(); return }
        snapAnimator = android.animation.ValueAnimator.ofInt(from, targetX).apply {
            duration = SNAP_MS
            interpolator = android.animation.TimeInterpolator { cubicOut(it) }
            addUpdateListener { scrollTo(it.animatedValue as Int, 0) }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) { snapAnimator = null }
                override fun onAnimationCancel(animation: android.animation.Animator) { snapAnimator = null }
            })
            start()
        }
    }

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
        snapAnimator?.cancel()
        scrollTo(currentPage * width, 0)
        rawPos = scrollX.toFloat()
        report()
    }

    fun snapTo(page: Int) {
        currentPage = page.coerceIn(0, (childCount - 1).coerceAtLeast(0))
        if (a11) {
            animateScrollTo(currentPage * width)
            return
        }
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
                dragging = !scroller.isFinished || snapAnimator != null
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
                a11 = LauncherSettings.transitionAnim(context.contentResolver)
                rawPos = scrollX.toFloat()
                val snapping = if (a11) snapAnimator != null else !scroller.isFinished
                if (snapping) {
                    scroller.forceFinished(true)
                    snapAnimator?.cancel()
                    dragging = true
                } else postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_MOVE -> {
                if (longPressed) return true
                if (abs(ev.x - downX) > slop || abs(ev.y - downY) > slop) removeCallbacks(longPress)
                if (!dragging && abs(ev.x - downX) > slop) { dragging = true; lastX = ev.x }
                if (dragging) {
                    val dx = lastX - ev.x
                    if (a11) {
                        rawPos += dx
                        scrollTo(mapPos(rawPos).toInt(), 0)
                    } else {
                        val max = ((childCount - 1) * width).coerceAtLeast(0)
                        var d = dx
                        // half resistance past the first and last page
                        if (scrollX + d < 0 || scrollX + d > max) d /= 2
                        scrollBy(d.toInt(), 0)
                    }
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
                    val target = if (a11) {
                        // A11: a velocity past 1000 design px/s turns a page, else the nearest one
                        val fling = FLING_VELOCITY * Design.scale(context)
                        when {
                            v > fling -> currentPage - 1
                            v < -fling -> currentPage + 1
                            else -> ((scrollX + width / 2) / width.coerceAtLeast(1))
                        }
                    } else when {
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

    companion object {
        /** A11 page snap, fixed ms. */
        const val SNAP_MS = 300L
        /** A11 fling velocity for a page turn, design px/s. */
        const val FLING_VELOCITY = 1000f
    }

}
