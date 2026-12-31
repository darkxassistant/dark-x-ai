package com.darkxassistant.dxr

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Drawable

/** Small, scalable interface icons drawn in a 24-unit coordinate space. */
class DxrGlyph(private val name: String, color: Int) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.STROKE
        strokeWidth = 1.7f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private fun path(vararg points: Float) = Path().apply {
        moveTo(points[0], points[1])
        for (i in 2 until points.size step 2) lineTo(points[i], points[i + 1])
    }
    override fun draw(canvas: Canvas) {
        val b = bounds
        canvas.save()
        canvas.translate(b.left.toFloat(), b.top.toFloat())
        canvas.scale(b.width() / 24f, b.height() / 24f)
        fun lines(vararg p: Float) = canvas.drawPath(path(*p), paint)
        when (name) {
            "mark" -> {
                paint.style = Paint.Style.FILL
                lines(2f,4f,8f,4f,22f,20f,16f,20f,2f,4f)
                lines(16f,4f,22f,4f,15f,12f,12f,8f,16f,4f)
                lines(2f,20f,9f,12f,12f,16f,8f,20f,2f,20f)
                paint.style = Paint.Style.STROKE
            }
            "plus" -> { lines(12f,5f,12f,19f); lines(5f,12f,19f,12f) }
            "send" -> { lines(12f,20f,12f,4f); lines(5f,11f,12f,4f,19f,11f) }
            "history" -> {
                canvas.drawCircle(12f,12f,9f,paint)
                lines(12f,6f,12f,12f,16f,15f)
            }
            "user" -> {
                canvas.drawCircle(12f,8f,3.5f,paint)
                canvas.drawArc(4f,13f,20f,28f,185f,170f,false,paint)
            }
            "settings" -> {
                lines(4f,7f,20f,7f); lines(4f,17f,20f,17f)
                canvas.drawCircle(9f,7f,2.5f,paint); canvas.drawCircle(15f,17f,2.5f,paint)
            }
            "clip" -> {
                val p = Path().apply {
                    moveTo(8f,12f); lineTo(15f,5f); cubicTo(20f,0f,25f,7f,20f,12f)
                    lineTo(10f,22f); cubicTo(4f,26f,-1f,19f,4f,14f); lineTo(14f,4f)
                }
                canvas.drawPath(p,paint)
            }
            "mic" -> {
                canvas.drawRoundRect(9f,2f,15f,15f,3f,3f,paint)
                canvas.drawArc(5f,5f,19f,19f,0f,180f,false,paint)
                lines(12f,19f,12f,22f); lines(8f,22f,16f,22f)
            }
            "globe" -> {
                canvas.drawCircle(12f,12f,9f,paint)
                canvas.drawOval(8f,3f,16f,21f,paint); lines(3f,12f,21f,12f)
            }
            "spark" -> lines(12f,2f,14.5f,9.5f,22f,12f,14.5f,14.5f,12f,22f,9.5f,14.5f,2f,12f,9.5f,9.5f,12f,2f)
            "stop" -> canvas.drawRoundRect(6f,6f,18f,18f,2f,2f,paint)
        }
        canvas.restore()
    }
    override fun setAlpha(alpha: Int) { paint.alpha = alpha; invalidateSelf() }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter; invalidateSelf() }
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
