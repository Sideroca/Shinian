package com.sideroca.shinian

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable

/** 堆叠页卡片的"壁纸底"：圆角裁切 + 中心裁切 + 蒙层 + 细描边 */
class CardWallDrawable(
    private val bmp: Bitmap,
    private val radius: Float,
    private val scrim: Int,
    private val borderColor: Int,
    private val borderWidth: Float
) : Drawable() {

    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val border = Paint().apply {
        style = Paint.Style.STROKE
        color = borderColor
        strokeWidth = borderWidth
        isAntiAlias = true
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty || bmp.isRecycled) return
        val path = Path()
        path.addRoundRect(
            RectF(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat()),
            radius, radius, Path.Direction.CW
        )
        canvas.save()
        canvas.clipPath(path)
        val scale = maxOf(b.width().toFloat() / bmp.width, b.height().toFloat() / bmp.height)
        val dw = bmp.width * scale
        val dh = bmp.height * scale
        val l = b.left + (b.width() - dw) / 2f
        val t = b.top + (b.height() - dh) / 2f
        canvas.drawBitmap(bmp, null, RectF(l, t, l + dw, t + dh), paint)
        if (Color.alpha(scrim) > 0) canvas.drawColor(scrim)
        canvas.restore()
        border.strokeWidth = borderWidth
        canvas.drawPath(path, border)
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
    }

    override fun getOpacity(): Int = PixelFormat.OPAQUE
}
