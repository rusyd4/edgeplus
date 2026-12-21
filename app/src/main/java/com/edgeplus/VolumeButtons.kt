package com.edgeplus

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.media.AudioManager
import android.os.Build
import android.provider.Settings
import android.util.Log
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowInsets
import android.view.WindowManager
import android.view.WindowManager.LayoutParams as WindowParams
import android.view.accessibility.AccessibilityManager
import android.widget.LinearLayout

internal class VolumeButtons private constructor(context: Context) : LinearLayout(context) {
    private val manager = context.getSystemService(WindowManager::class.java)
    private val size = context.dp(50)
    private val gapDp = 4
    private val insetDp = 5
    private val timeout = if (Build.VERSION.SDK_INT >= 29) {
        context.getSystemService(AccessibilityManager::class.java)
            .getRecommendedTimeoutMillis(3000, AccessibilityManager.FLAG_CONTENT_CONTROLS)
    } else 3000
    private val hide = Runnable { dismiss() }
    private var repeat: Runnable? = null

    init {
        orientation = VERTICAL
        isMotionEventSplittingEnabled = false
        background = context.shape(30, Panel, Hairline)
        pad(insetDp)
        place(button(Action.VOLUME_UP, Icon.PLUS, AudioManager.ADJUST_RAISE), size, size)
        place(button(Action.VOLUME_DOWN, Icon.MINUS, AudioManager.ADJUST_LOWER), size, size, top = gapDp)
    }

    private fun button(action: Action, icon: Icon, direction: Int) =
        context.iconButton(icon, action.title, accent = direction == AudioManager.ADJUST_RAISE) {
            adjust(direction)
        }.apply {
            setOnLongClickListener { button ->
                val task = object : Runnable {
                    override fun run() {
                        if (!button.isPressed || !button.isAttachedToWindow || repeat !== this) return
                        adjust(direction)
                        if (repeat === this) postDelayed(this, 120)
                    }
                }
                repeat = task
                task.run()
                true
            }
        }

    private fun adjust(direction: Int) {
        if (!adjustVolume(context, direction, AudioManager.FLAG_SHOW_UI)) dismiss()
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_OUTSIDE) {
            dismiss()
            return true
        }
        val handled = super.dispatchTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_DOWN && handled) removeCallbacks(hide)
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
            stopRepeating()
            scheduleHide()
        }
        return handled
    }

    private fun stopRepeating() {
        repeat?.let { removeCallbacks(it) }
        repeat = null
    }

    private fun scheduleHide() {
        removeCallbacks(hide)
        postDelayed(hide, timeout.toLong())
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        dismiss()
    }

    private fun dismiss() {
        if (current !== this) return
        current = null
        stopRepeating()
        removeCallbacks(hide)
        manager.removeView(this)
    }

    @SuppressLint("RtlHardcoded")
    private fun attach(release: Point, direction: Int) {
        val padding = context.dp(insetDp)
        val gap = context.dp(gapDp)
        val params = WindowParams(
            size + 2 * padding, 2 * (size + padding) + gap, WindowParams.TYPE_APPLICATION_OVERLAY,
            WindowParams.FLAG_NOT_FOCUSABLE or WindowParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT
        )
        params.gravity = Gravity.TOP or Gravity.LEFT
        params.title = "EdgePlus volume"
        val metrics = resources.displayMetrics
        var left = 0
        var top = 0
        var right = metrics.widthPixels
        var bottom = metrics.heightPixels
        if (Build.VERSION.SDK_INT >= 30) {
            val window = manager.currentWindowMetrics
            val bars = window.windowInsets.getInsetsIgnoringVisibility(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
            )
            params.fitInsetsTypes = 0
            params.layoutInDisplayCutoutMode = WindowParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            left = bars.left
            top = bars.top
            right = window.bounds.width() - bars.right
            bottom = window.bounds.height() - bars.bottom
        }
        val side = context.dp(24).coerceAtMost(((right - left - params.width) / 2).coerceAtLeast(0))
        val yOffset = padding + size / 2 + if (direction == AudioManager.ADJUST_LOWER) size + gap else 0
        params.x = (release.x - params.width / 2).coerceIn(left + side, right - params.width - side)
        params.y = (release.y - yOffset).coerceIn(top, bottom - params.height)
        manager.addView(this, params)
        current = this
        scheduleHide()
    }

    companion object {
        private var current: VolumeButtons? = null

        fun trigger(context: Context, release: Point?, direction: Int) {
            val shown = release != null && show(context.applicationContext, release, direction)
            val audio = context.getSystemService(AudioManager::class.java)
            if (shown) {
                if (adjustVolume(context, direction, 0)) {
                    audio.adjustVolume(AudioManager.ADJUST_SAME, AudioManager.FLAG_SHOW_UI)
                } else current?.dismiss()
            } else {
                adjustVolume(context, direction, AudioManager.FLAG_SHOW_UI)
            }
        }

        private fun adjustVolume(context: Context, direction: Int, flags: Int): Boolean = try {
            context.getSystemService(AudioManager::class.java).adjustVolume(direction, flags)
            true
        } catch (error: SecurityException) {
            Log.w("EdgePlus", "Volume adjustment blocked", error)
            false
        }

        private fun show(app: Context, release: Point, direction: Int): Boolean {
            if (!Settings.canDrawOverlays(app)) return false
            return try {
                current?.dismiss()
                val windowContext = if (Build.VERSION.SDK_INT >= 30) {
                    val display = app.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
                    app.createDisplayContext(display).createWindowContext(WindowParams.TYPE_APPLICATION_OVERLAY, null)
                } else app
                VolumeButtons(windowContext).attach(release, direction)
                true
            } catch (error: RuntimeException) {
                Log.w("EdgePlus", "Could not show volume controls", error)
                false
            }
        }
    }
}
