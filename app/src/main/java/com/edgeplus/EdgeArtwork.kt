package com.edgeplus

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.Drawable

internal class GlassButton : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private lateinit var glass: Shader
    private lateinit var rim: Shader
    private var opacity = 255

    override fun onBoundsChange(bounds: Rect) {
        glass = RadialGradient(0.24f, 0.15f, 1f, intArrayOf(
            0xFFC7FFF3.toInt(), 0xD660BAA5.toInt(), 0xDC1B5652.toInt(), 0xEE102B2B.toInt(), 0xFF77E3C8.toInt()
        ), floatArrayOf(0f, 0.17f, 0.51f, 0.76f, 1f), Shader.TileMode.CLAMP)
        rim = LinearGradient(0.1f, 0f, 0.8f, 1f, intArrayOf(
            White, Mint, 0xFF296C66.toInt(), 0xFFA2FFE7.toInt(), White
        ), null, Shader.TileMode.CLAMP)
    }

    override fun draw(canvas: Canvas) {
        canvas.save()
        canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
        canvas.scale(bounds.width().toFloat(), bounds.height().toFloat())
        paint.alpha = opacity
        paint.style = Paint.Style.FILL
        paint.shader = glass
        canvas.drawCircle(0.5f, 0.5f, 0.485f, paint)
        paint.shader = rim
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 0.033f
        canvas.drawCircle(0.5f, 0.5f, 0.48f, paint)
        paint.style = Paint.Style.FILL
        paint.shader = null
        paint.color = White
        paint.alpha = opacity
        canvas.drawCircle(0.5f, 0.5f, 0.116f, paint)
        canvas.restore()
    }

    override fun setAlpha(alpha: Int) { opacity = alpha; invalidateSelf() }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter; invalidateSelf() }
    @Deprecated("Deprecated in Android")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

internal class CurrentArtwork : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ribbon = Path()
    private val background = LinearGradient(0f, 0f, 360f, 162f, intArrayOf(
        0xFF101F22.toInt(), 0xFF112D2F.toInt(), 0xFF258C7B.toInt()
    ), null, Shader.TileMode.CLAMP)
    private val light = LinearGradient(80f, 0f, 350f, 0f, intArrayOf(
        0x002D9986, 0xFFA0F4CF.toInt(), 0xFF42C3AC.toInt()
    ), null, Shader.TileMode.CLAMP)
    private val shadow = LinearGradient(0f, 20f, 60f, 185f, intArrayOf(
        0xFF358F7A.toInt(), 0xFF0D5148.toInt(), 0xFF092024.toInt()
    ), null, Shader.TileMode.CLAMP)
    private val fade = LinearGradient(0f, 0f, 320f, 0f, intArrayOf(
        0xE90C1A1D.toInt(), 0xD60C1A1D.toInt(), 0x000C1A1D
    ), floatArrayOf(0f, 0.51f, 1f), Shader.TileMode.CLAMP)

    override fun draw(canvas: Canvas) {
        canvas.save()
        canvas.scale(bounds.width() / 360f, bounds.height() / 162f)
        paint.shader = background
        paint.style = Paint.Style.FILL
        canvas.drawRect(0f, 0f, 360f, 162f, paint)
        paint.strokeWidth = 0.65f
        paint.style = Paint.Style.STROKE
        paint.shader = light
        for (i in 0..42) {
            val t = i / 42f
            paint.alpha = (20 + 200 * t * t).toInt()
            ribbon.rewind()
            ribbon.moveTo(25f, 202f - t * 25)
            ribbon.cubicTo(180f, 120f + 140 * t, 120f + 120 * t, -110f + 178 * t, 375f, 12f + 54 * t)
            canvas.drawPath(ribbon, paint)
        }
        paint.alpha = 255
        paint.style = Paint.Style.FILL
        paint.shader = shadow
        ribbon.lineTo(375f, 190f); ribbon.lineTo(25f, 202f); ribbon.close()
        canvas.drawPath(ribbon, paint)
        paint.style = Paint.Style.STROKE
        paint.shader = light
        for (i in 0..36) {
            val t = i / 36f
            paint.alpha = (240 * (1 - t) * (1 - t)).toInt()
            ribbon.rewind()
            ribbon.moveTo(25f, 177f)
            ribbon.cubicTo(180f, 260f - 30 * t, 240f + t * 80, 68f + 180 * t, 375f, 66f - 30 * t)
            canvas.drawPath(ribbon, paint)
        }
        paint.style = Paint.Style.FILL
        paint.shader = fade
        paint.alpha = 255
        canvas.drawRect(0f, 0f, 360f, 162f, paint)
        canvas.restore()
    }

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
    @Deprecated("Deprecated in Android")
    override fun getOpacity() = PixelFormat.OPAQUE
}
