package com.sideroca.shinian

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import kotlin.math.max

/** 等比裁切绘制（center-crop）：无论容器比例怎么变，都只裁切、不拉伸 */
class WallDrawable(val bmp: Bitmap) : Drawable() {
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty || bmp.isRecycled) return
        val scale = max(b.width().toFloat() / bmp.width, b.height().toFloat() / bmp.height)
        val dw = bmp.width * scale
        val dh = bmp.height * scale
        val l = b.left + (b.width() - dw) / 2f
        val t = b.top + (b.height() - dh) / 2f
        canvas.drawBitmap(bmp, null, RectF(l, t, l + dw, t + dh), paint)
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
    }

    override fun getOpacity(): Int = PixelFormat.OPAQUE
}
