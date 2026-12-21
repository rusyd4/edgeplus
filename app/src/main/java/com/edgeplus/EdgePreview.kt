package com.edgeplus

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import kotlin.math.hypot

internal class EdgePreview(context: Context, private val floating: Boolean, private val left: Boolean) : FrameLayout(context) {
    private val heading = context.textView("", 23, White, 600).apply { letterSpacing = -0.03f }
    private val subheading = context.textView("", 14, 0xFFD0E3E0.toInt())
    private val target = View(context)
    private val inset = context.dp(24)
    private val density = resources.displayMetrics.density
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeWidth = density * 2f
        color = Mint
    }
    private var startX = 0f
    private var startY = 0f
    private var endX = 0f
    private var endY = 0f
    private var taps = 0
    private var tracking = false
    private val reset = Runnable {
        heading.text = if (floating) "Try a gesture" else "Try a swipe"
        subheading.text = if (floating) "Tap or swipe the button for a preview." else "Swipe in from the handle for a preview."
    }
    private val tap = Runnable {
        val gesture = when (taps) {
            1 -> Gesture.SINGLE_TAP
            2 -> Gesture.DOUBLE_TAP
            else -> Gesture.TRIPLE_TAP
        }
        taps = 0
        result(gesture.title, Prefs.getAction(context, gesture))
    }

    init {
        minimumHeight = context.dp(164)
        val art = View(context).apply {
            background = CurrentArtwork()
            if (this@EdgePreview.left) scaleX = -1f
        }
        addView(art, LayoutParams(MATCH_PARENT, MATCH_PARENT))
        val labels = context.column().apply {
            accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
            place(heading)
            place(subheading, top = 6)
            pad(0, 18)
        }
        val space = context.dp(if (floating) 114 else 84)
        addView(labels, LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.CENTER_VERTICAL).apply {
            leftMargin = if (left) space else inset
            rightMargin = if (left) inset else space
        })
        val size = context.dp(if (floating) 66 else 6)
        target.background = if (floating) GlassButton() else context.shape(5, White)
        addView(target, LayoutParams(size, context.dp(if (floating) 66 else 58),
            Gravity.CENTER_VERTICAL or if (left) Gravity.LEFT else Gravity.RIGHT).apply {
            leftMargin = inset
            rightMargin = inset
        })
        if (floating) {
            isFocusable = true
            isClickable = true
        }
        reset.run()
    }

    override fun performClick(): Boolean {
        super.performClick()
        if (!floating) return false
        taps++
        removeCallbacks(tap)
        if (taps == 3) tap.run() else postDelayed(tap, 280)
        return true
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val hit = inset * 1.5f
                if (event.x !in target.left - hit..target.right + hit ||
                    event.y !in target.top - hit..target.bottom + hit) return false
                tracking = true
                startX = event.x
                startY = event.y
                endX = startX
                endY = startY
                parent.requestDisallowInterceptTouchEvent(true)
                target.animate().scaleX(0.91f).scaleY(0.91f).setDuration(100).start()
            }
            MotionEvent.ACTION_MOVE -> {
                endX = event.x
                endY = event.y
                invalidate()
            }
            MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_UP -> {
                parent.requestDisallowInterceptTouchEvent(false)
                target.animate().scaleX(1f).scaleY(1f).setDuration(130).start()
                tracking = false
                invalidate()
                if (event.actionMasked == MotionEvent.ACTION_CANCEL) return true
                val inward = (event.x - startX) / density * if (left) 1 else -1
                val dy = (event.y - startY) / density
                if (floating) {
                    if (hypot(inward, dy) < 28f) performClick()
                    else Gesture.swipe(inward, dy)?.let { result(it.title, Prefs.getAction(context, it)) }
                        ?: result("Swipe inward, up or down", null)
                } else {
                    val config = SystemEdgeSettings.state(context).saved.config
                    val swipe = SystemEdgeConfig.classifySwipe(inward, dy, config.diagonalAngleDegrees)
                    if (swipe != null) {
                        result("${swipe.level.title} · ${swipe.direction.title}", config.action(left, swipe.direction, swipe.level))
                    } else result("Swipe toward the center", null)
                }
            }
        }
        return true
    }

    private fun result(label: String, action: Action?) {
        removeCallbacks(reset)
        heading.text = action?.title ?: "Try again"
        subheading.text = label
        postDelayed(reset, 2300)
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        if (tracking) {
            canvas.drawLine(startX, startY, endX, endY, line)
            canvas.drawCircle(endX, endY, density * 5, line)
        }
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(tap)
        removeCallbacks(reset)
        super.onDetachedFromWindow()
    }
}
