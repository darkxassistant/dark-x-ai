package com.darkxassistant.dxr

import android.graphics.*
import android.graphics.drawable.Drawable

/** Faceted DXR crystal, rendered at any icon size. */
class CrystalMark : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private fun polygon(canvas: Canvas, color: Int, vararg p: Float) {
        val path = Path().apply {
            moveTo(p[0], p[1])
            for (i in 2 until p.size step 2) lineTo(p[i], p[i + 1])
            close()
        }
        paint.shader = null; paint.color = color
        canvas.drawPath(path, paint)
    }
    override fun draw(canvas: Canvas) {
        canvas.save()
        canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
        canvas.scale(bounds.width() / 48f, bounds.height() / 48f)
        paint.color = Color.WHITE
        paint.shader = LinearGradient(4f, 4f, 43f, 44f,
            intArrayOf(0xffe6f8ff.toInt(), 0xff76baff.toInt(), 0xff7866e9.toInt()),
            null, Shader.TileMode.CLAMP)
        val crystal = Path().apply {
            moveTo(5f,7f); lineTo(16f,7f); lineTo(43f,41f); lineTo(32f,41f); close()
            moveTo(32f,7f); lineTo(43f,7f); lineTo(29f,24f); lineTo(23f,17f); close()
            moveTo(5f,41f); lineTo(19f,24f); lineTo(25f,31f); lineTo(16f,41f); close()
        }
        canvas.drawPath(crystal, paint)
        polygon(canvas, 0xffe0f4ff.toInt(), 5f,7f,16f,7f,13f,13f)
        polygon(canvas, 0xff629cfa.toInt(), 13f,13f,16f,7f,32f,27f)
        polygon(canvas, 0xffa69cff.toInt(), 32f,27f,43f,41f,32f,41f)
        polygon(canvas, 0xffd1e5ff.toInt(), 32f,7f,43f,7f,33f,13f)
        polygon(canvas, 0xffb5b0ff.toInt(), 5f,41f,19f,24f,18f,34f)
        canvas.restore()
    }
    override fun setAlpha(alpha: Int) { paint.alpha = alpha; invalidateSelf() }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter; invalidateSelf() }
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
