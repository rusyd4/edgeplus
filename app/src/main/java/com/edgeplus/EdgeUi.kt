package com.edgeplus

import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.Window
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import kotlin.math.roundToInt

internal val Mint = 0xFF83F1D3.toInt()
internal val White = 0xFFF5F8F8.toInt()
internal val Muted = 0xFFACB6BA.toInt()
internal val Ink = 0xFF0B0E10.toInt()
internal val Panel = 0xFF181C1F.toInt()
internal val Amber = 0xFFFFCC88.toInt()
internal const val Hairline = 0x18FFFFFF

internal fun Context.dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()
internal fun Context.compact() = resources.configuration.run { screenWidthDp < 355 || fontScale > 1.15f }
internal fun Context.shape(radius: Int, color: Int, stroke: Int = 0) = GradientDrawable().apply {
    setColor(color)
    cornerRadius = dp(radius).toFloat()
    if (stroke != 0) setStroke(dp(1), stroke)
}

internal fun View.touch(radius: Int = 0, onTap: () -> Unit) {
    foreground = RippleDrawable(ColorStateList.valueOf(0x26FFFFFF), null, context.shape(radius, White))
    isFocusable = true
    setOnClickListener { onTap() }
}

internal fun Context.textView(value: String, size: Int, color: Int = White, weight: Int = 400) =
    TextView(this).apply {
        text = value
        textSize = size.toFloat()
        typeface = Typeface.create(Typeface.DEFAULT, weight, false)
        setTextColor(color)
        includeFontPadding = false
        setLineSpacing(dp(2).toFloat(), 1f)
    }

internal fun View.pad(x: Int, y: Int = x) = setPadding(context.dp(x), context.dp(y), context.dp(x), context.dp(y))

internal fun Context.column(color: Int = Color.TRANSPARENT, radius: Int = 22) = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    if (color != Color.TRANSPARENT) {
        background = shape(radius, color)
        clipToOutline = true
    }
}

internal fun Context.row() = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }

internal fun LinearLayout.place(view: View, width: Int = MATCH_PARENT, height: Int = WRAP_CONTENT,
                                top: Int = 0, start: Int = 0, end: Int = 0, weight: Float = 0f) {
    addView(view, LinearLayout.LayoutParams(width, height, weight).apply {
        topMargin = context.dp(top)
        marginStart = context.dp(start)
        marginEnd = context.dp(end)
    })
}

internal fun LinearLayout.section(title: String) {
    place(context.textView(title, 20, weight = 600).apply {
        isAccessibilityHeading = true
        letterSpacing = -0.025f
        setPadding(0, 0, 0, context.dp(12))
    }, top = 26, start = 3)
}

internal fun LinearLayout.divider(inset: Int = 18) {
    place(View(context).apply { setBackgroundColor(Hairline) }, height = 1, start = inset, end = 18)
}

internal fun Context.iconButton(icon: Icon, label: String, accent: Boolean = false, pressed: () -> Unit) = FrameLayout(this).apply {
    contentDescription = label
    background = if (accent) shape(26, Mint) else shape(26, 0x0FFFFFFF, Hairline)
    addView(Glyph(context, icon, if (accent) Ink else White), FrameLayout.LayoutParams(dp(23), dp(23), Gravity.CENTER))
    touch(26, pressed)
}

internal class SettingRow(context: Context, title: String, icon: Icon? = null, endIcon: Icon? = Icon.NEXT,
                          onTap: (() -> Unit)? = null) : LinearLayout(context) {
    private val detail = context.textView("", 14, Muted)
    private val value = context.textView("", 15, Muted)
    val symbol = icon?.let { Glyph(context, it, Mint) }
    val trailing = endIcon?.let { Glyph(context, it, Muted) }
    private val stacked = context.compact() || context.resources.configuration.screenWidthDp < 380

    init {
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = context.dp(60)
        pad(17, 14)
        symbol?.let { place(it, context.dp(22), context.dp(22), end = 13) }
        detail.visibility = GONE
        value.visibility = GONE
        val labels = context.column().apply {
            place(context.textView(title, 16, weight = 500))
            place(detail, top = 5)
            if (stacked) place(value, top = 3)
        }
        place(labels, 0, weight = 1f)
        if (!stacked) {
            value.gravity = Gravity.END
            value.maxWidth = context.dp(158)
            place(value, WRAP_CONTENT, start = 8)
        }
        trailing?.let { place(it, context.dp(17), context.dp(17), start = 7) }
        if (onTap != null) {
            isScreenReaderFocusable = true
            touch(onTap = onTap)
        }
    }

    fun describe(message: String?, color: Int = Muted) {
        detail.text = message
        detail.setTextColor(color)
        detail.visibility = if (message.isNullOrEmpty()) GONE else VISIBLE
    }

    fun showValue(message: String, color: Int = Muted) {
        value.text = message
        value.setTextColor(color)
        value.visibility = VISIBLE
    }
}

internal class ToggleRow(context: Context, title: String, icon: Icon? = null, private val toggle: (Boolean) -> Unit) :
    LinearLayout(context) {
    private val detail = context.textView("", 14, Muted)
    private val control = Switch(context).apply {
        showText = false
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        thumbTintList = ColorStateList(states, intArrayOf(Mint, 0xFFEDF1F2.toInt()))
        trackTintList = ColorStateList(states, intArrayOf(0xFF3A8876.toInt(), 0xFF677278.toInt()))
    }

    init {
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = context.dp(64)
        pad(17, 15)
        if (icon != null) place(Glyph(context, icon, Mint), context.dp(23), context.dp(23), end = 13)
        place(context.column().apply {
            place(context.textView(title, 17, weight = 600))
            place(detail, top = 4)
        }, 0, end = 10, weight = 1f)
        place(control, WRAP_CONTENT)
        touch { toggle(!control.isChecked) }
    }

    override fun onInterceptTouchEvent(event: android.view.MotionEvent) = true

    override fun onInitializeAccessibilityNodeInfo(info: android.view.accessibility.AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = Switch::class.java.name
        info.isCheckable = true
        info.isChecked = control.isChecked
    }

    fun bind(checked: Boolean, message: String? = null, available: Boolean = true) {
        control.isChecked = checked
        isEnabled = available
        control.alpha = if (available) 1f else 0.45f
        detail.visibility = if (message.isNullOrEmpty()) GONE else VISIBLE
        detail.text = message
        detail.setTextColor(if (checked && available) Mint else Muted)
    }
}

internal class Selector(context: Context, first: String, second: String, selectedFirst: Boolean,
                        icons: Pair<Icon, Icon>? = null, change: (Boolean) -> Unit) : FrameLayout(context) {
    private val lens = View(context)
    private val options = context.row()
    private var firstSelected = selectedFirst

    init {
        background = context.shape(38, 0xFF191E20.toInt(), Hairline)
        pad(4)
        lens.background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
            intArrayOf(0xFF375952.toInt(), 0xFF233935.toInt(), 0xFF29413C.toInt())).apply {
            cornerRadius = context.dp(32).toFloat()
            setStroke(context.dp(1), 0x5099FFE2)
        }
        layoutDirection = LAYOUT_DIRECTION_LTR
        addView(lens, LayoutParams(0, MATCH_PARENT))
        addView(options, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        listOf(first, second).forEachIndexed { index, label ->
            val button = context.row().apply {
                gravity = Gravity.CENTER
                minimumHeight = context.dp(48)
                pad(6, 8)
                if (icons != null && !context.compact()) {
                    val glyph = if (index == 0) icons.first else icons.second
                    place(Glyph(context, glyph, Mint), context.dp(20), context.dp(20), end = 8)
                }
                place(context.textView(label, 14, weight = 600).apply { gravity = Gravity.CENTER }, WRAP_CONTENT)
                touch(32) {
                    if (firstSelected != (index == 0)) {
                        firstSelected = index == 0
                        update()
                        change(firstSelected)
                    }
                }
            }
            options.place(button, 0, MATCH_PARENT, weight = 1f)
        }
        update()
    }

    private fun update() {
        repeat(2) { i ->
            val active = (i == 0) == firstSelected
            val item = options.getChildAt(i) as LinearLayout
            item.isSelected = active
            (item.getChildAt(0) as? Glyph)?.tint = if (active) Mint else Muted
            (item.getChildAt(item.childCount - 1) as TextView).setTextColor(if (active) White else Muted)
        }
        if (isLaidOut) lens.animate().translationX(if (firstSelected) 0f else lens.width.toFloat()).setDuration(190).start()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        val half = options.measuredWidth / 2
        lens.measure(MeasureSpec.makeMeasureSpec(half, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(options.measuredHeight, MeasureSpec.EXACTLY))
        if (lens.width != half) lens.translationX = if (firstSelected) 0f else half.toFloat()
    }
}

internal fun Context.sheet(title: String, subtitle: String?, content: LinearLayout.(Dialog) -> Unit): Dialog {
    val dialog = Dialog(this, android.R.style.Theme_Material_Dialog_NoActionBar)
    dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
    val panel = column(Panel, 28).apply {
        setPadding(dp(8), dp(12), dp(8), dp(20))
        accessibilityPaneTitle = title
        place(row().apply {
            pad(10, 6)
            place(column().apply {
                if (subtitle != null) place(textView(subtitle, 14, Mint), top = 4)
                place(textView(title, 24, weight = 600).apply { isAccessibilityHeading = true }, top = 4)
            }, 0, weight = 1f)
            place(iconButton(Icon.CLOSE, "Close") { dialog.dismiss() }, dp(48), dp(48), start = 8)
        })
        val list = column().apply { content(dialog) }
        place(object : ScrollView(context) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val limit = (resources.displayMetrics.heightPixels * 0.66f).toInt()
                val height = minOf(MeasureSpec.getSize(heightMeasureSpec), limit)
                super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(height, MeasureSpec.AT_MOST))
            }
        }.apply { addView(list) }, top = 8)
    }
    dialog.setContentView(panel)
    dialog.setCanceledOnTouchOutside(true)
    dialog.window?.apply {
        setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        setGravity(Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        setDimAmount(0.6f)
        val screen = resources.configuration
        setLayout(dp((screen.screenWidthDp - 20).coerceAtMost(540)), WRAP_CONTENT)
        attributes = attributes.apply { y = dp(10) }
    }
    return dialog
}
