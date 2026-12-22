package com.hanisul.librarium.reader

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Rect
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.core.view.children
import kotlin.math.abs
import kotlin.math.roundToInt

fun View.webViews(): Sequence<WebView> = when (this) {
    is WebView -> sequenceOf(this)
    is ViewGroup -> children.flatMap { it.webViews() }
    else -> emptySequence()
}

/**
 * Turns the pages of a reflowable book. The chapter is one wide strip of pages; left to itself the browser's momentum
 * fights Readium's page animation and can leave the text between two pages. Here the sideways drag never reaches the
 * browser: the strip follows the finger, then always comes to rest on a page.
 *
 * [turnChapter] is called with +1 (towards the right) or -1 (left) when the drag goes past either end of the chapter.
 */
class PageFrame(context: Context, private val turnChapter: (Int) -> Unit) : FrameLayout(context) {
    var enabledForBook = true
    private val slop = ViewConfiguration.get(context).scaledTouchSlop * .6f
    private val density = resources.displayMetrics.density
    private var velocity: VelocityTracker? = null
    private var downX = 0f
    private var downY = 0f
    private var watching = false
    private var dragging = false
    private var web: WebView? = null
    private var from = 0
    private var rest = 0
    private var animator: ValueAnimator? = null
    private var target = 0

    // The pages may not opt out of this.
    override fun requestDisallowInterceptTouchEvent(disallow: Boolean) = Unit

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        if (!enabledForBook) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x
                downY = e.y
                watching = true
                dragging = false
                velocity?.recycle()
                velocity = VelocityTracker.obtain().apply { addMovement(e) }
            }
            MotionEvent.ACTION_POINTER_DOWN -> watching = false
            MotionEvent.ACTION_MOVE -> if (watching) {
                velocity?.addMovement(e)
                val dx = abs(e.x - downX)
                val dy = abs(e.y - downY)
                // A finger that rested first is selecting text.
                if (e.eventTime - e.downTime > ViewConfiguration.getLongPressTimeout() && dx < slop) watching = false
                else if (dx > slop && dx > dy) return begin(e)
                else if (dy > slop * 3) watching = false
            }
            MotionEvent.ACTION_UP -> {
                // On a busy phone a flick can arrive as a touch and a release with nothing between; it is still not a tap.
                val flick = watching && abs(e.x - downX) > slop * 2 && abs(e.x - downX) > abs(e.y - downY)
                watching = false
                if (flick && begin(e)) { velocity?.addMovement(e); release(e); return true }
            }
            MotionEvent.ACTION_CANCEL -> watching = false
        }
        return false
    }

    private fun begin(e: MotionEvent): Boolean {
        val box = Rect()
        val at = IntArray(2).also(::getLocationInWindow)
        val page = webViews().firstOrNull {
            it.isShown && it.width > 0 && it.getGlobalVisibleRect(box) && box.contains(at[0] + downX.toInt(), at[1] + downY.toInt())
        } ?: return false
        val moving = animator?.isRunning == true && web === page
        animator?.cancel()
        web = page
        from = page.scrollX
        rest = if (moving) target else (from / page.width.toFloat()).roundToInt() * page.width
        // Counted from where the finger landed: a quick flick may report itself in one or two steps.
        downX += if (e.x > downX) slop else -slop
        dragging = true
        return true
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val page = web
        if (!dragging || page == null) return super.onTouchEvent(e)
        velocity?.addMovement(e)
        val pulled = e.x - downX
        // Which way the strip moves: a finger going right uncovers the page on the left.
        val way = if (pulled > 0) -1 else 1
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                val x = (from - pulled).roundToInt().coerceIn(rest - page.width, rest + page.width)
                if (canGo(page, way) || (x - rest) * way <= 0) page.scrollTo(x, page.scrollY)
            }
            MotionEvent.ACTION_UP -> release(e)
            MotionEvent.ACTION_CANCEL -> { dragging = false; settle(page, rest) }
        }
        return true
    }

    private fun release(e: MotionEvent) {
        val page = web ?: return
        dragging = false
        val pulled = e.x - downX
        val way = if (pulled > 0) -1 else 1
        velocity?.computeCurrentVelocity(1000)
        val speed = (velocity?.xVelocity ?: 0f) / density
        val turn = if (abs(speed) > 250) speed * pulled > 0 else abs(pulled) > page.width * .4f
        when {
            !turn -> settle(page, rest)
            canGo(page, way) -> settle(page, rest + way * page.width)
            else -> { settle(page, rest); turnChapter(way) }
        }
    }

    /** Whether the chapter has another page beyond the resting one. */
    private fun canGo(page: WebView, way: Int): Boolean =
        if (way < 0) rest > page.width / 2 else page.canScrollHorizontally(1) || page.scrollX > rest + 2

    private fun settle(page: WebView, to: Int) {
        target = to
        val start = page.scrollX
        if (start == to) return
        animator = ValueAnimator.ofInt(start, to).apply {
            duration = (120 + 200L * abs(to - start) / page.width.coerceAtLeast(1))
            interpolator = DecelerateInterpolator(1.6f)
            addUpdateListener { page.scrollTo(it.animatedValue as Int, page.scrollY) }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        velocity?.recycle()
        velocity = null
        web = null
        super.onDetachedFromWindow()
    }
}
