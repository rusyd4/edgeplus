package com.edgeplus

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal enum class Icon {
    MARK, SETTINGS, BUTTON, EDGES, TUNE, NEXT, CLOSE, CHECK, OPEN,
    TAP, DOUBLE, TRIPLE, INWARD, DIAGONAL_UP, DIAGONAL_DOWN, UP, DOWN, PLUS, MINUS
}

internal class Glyph(context: Context, private val icon: Icon, color: Int) : View(context) {
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        strokeWidth = 1.8f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    var tint: Int
        get() = ink.color
        set(value) { ink.color = value; invalidate() }
    private val path = Path()

    private fun Canvas.line(x: Int, y: Int, x2: Int, y2: Int) =
        drawLine(x.toFloat(), y.toFloat(), x2.toFloat(), y2.toFloat(), ink)

    private fun Canvas.dot(x: Float, y: Float, radius: Float) {
        ink.style = Paint.Style.FILL
        drawCircle(x, y, radius, ink)
        ink.style = Paint.Style.STROKE
    }

    override fun onDraw(canvas: Canvas) = with(canvas) {
        scale(width / 24f, height / 24f)
        ink.style = Paint.Style.STROKE
        path.rewind()
        when (icon) {
            Icon.MARK -> {
                path.moveTo(2f, 3f); path.lineTo(7f, 3f); path.quadTo(8.5f, 3f, 9.4f, 4.3f)
                path.lineTo(14f, 11f); path.quadTo(14.7f, 12f, 14f, 13f)
                path.lineTo(9.4f, 19.7f); path.quadTo(8.5f, 21f, 7f, 21f)
                path.lineTo(2f, 21f); path.lineTo(7.5f, 12f); path.close()
                ink.style = Paint.Style.FILL
                ink.color = Mint
                drawPath(path, ink)
                ink.color = White
                ink.strokeWidth = 2.5f
                line(14, 6, 22, 6); line(18, 2, 18, 10)
            }
            Icon.SETTINGS -> {
                for (i in 0 until 48) {
                    val angle = i * PI / 24
                    val r = if (i % 6 in 2..4) 10.1 else 8.3
                    val x = (12 + r * cos(angle)).toFloat()
                    val y = (12 + r * sin(angle)).toFloat()
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                path.close()
                drawPath(path, ink); drawCircle(12f, 12f, 3.25f, ink)
            }
            Icon.BUTTON -> { drawCircle(12f, 12f, 9f, ink); dot(12f, 12f, 3.6f) }
            Icon.EDGES -> {
                line(2, 5, 2, 19); line(22, 5, 22, 19)
                line(6, 8, 10, 12); line(10, 12, 6, 16)
                line(18, 8, 14, 12); line(14, 12, 18, 16)
            }
            Icon.TUNE -> {
                line(3, 7, 12, 7); line(18, 7, 21, 7); drawCircle(15f, 7f, 3f, ink)
                line(3, 17, 6, 17); line(12, 17, 21, 17); drawCircle(9f, 17f, 3f, ink)
            }
            Icon.PLUS -> { line(4, 12, 20, 12); line(12, 4, 12, 20) }
            Icon.MINUS -> line(4, 12, 20, 12)
            Icon.NEXT -> { line(9, 6, 15, 12); line(15, 12, 9, 18) }
            Icon.CLOSE -> { line(6, 6, 18, 18); line(18, 6, 6, 18) }
            Icon.CHECK -> { line(4, 12, 10, 18); line(10, 18, 20, 6) }
            Icon.OPEN -> { line(5, 19, 19, 5); line(7, 5, 19, 5); line(19, 5, 19, 17) }
            Icon.TAP, Icon.DOUBLE, Icon.TRIPLE -> {
                val count = icon.ordinal - Icon.TAP.ordinal + 1
                drawCircle(12f, 12f, 9.5f, ink)
                repeat(count) { dot(12f + (it - (count - 1) / 2f) * 5f, 12f, if (count == 1) 2.6f else 1.65f) }
            }
            else -> {
                rotate(when (icon) {
                    Icon.UP -> 90f
                    Icon.DOWN -> -90f
                    Icon.DIAGONAL_UP -> 45f
                    Icon.DIAGONAL_DOWN -> -45f
                    else -> 0f
                }, 12f, 12f)
                line(4, 12, 20, 12); line(4, 12, 10, 6); line(4, 12, 10, 18)
            }
        }
    }
}
