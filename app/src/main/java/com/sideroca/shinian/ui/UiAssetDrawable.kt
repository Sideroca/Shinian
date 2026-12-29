package com.sideroca.shinian.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import com.sideroca.shinian.core.ui.UiImageFit

/** 控件图片皮肤：原图不裁剪，按 FIT_CENTER（保留完整形状）/ STRETCH / TILE 绘制；可着色。 */
class UiAssetDrawable(
    private val bitmap: Bitmap,
    private val fit: UiImageFit = UiImageFit.FIT_CENTER,
    tint: Int? = null
) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private var alphaValue = 255

    init {
        if (tint != null) paint.colorFilter = PorterDuffColorFilter(tint, PorterDuff.Mode.SRC_IN)
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty || bitmap.isRecycled) return
        val w = b.width().toFloat()
        val h = b.height().toFloat()
        when (fit) {
            UiImageFit.TILE -> {
                val bw = bitmap.width.coerceAtLeast(1)
                val bh = bitmap.height.coerceAtLeast(1)
                var y = b.top
                while (y < b.bottom) {
                    var x = b.left
                    while (x < b.right) {
                        canvas.drawBitmap(bitmap, x.toFloat(), y.toFloat(), paint)
                        x += bw
                    }
                    y += bh
                }
            }
            UiImageFit.STRETCH, UiImageFit.NINE_PATCH -> {
                canvas.drawBitmap(bitmap, null, RectF(b), paint)
            }
            UiImageFit.FIT_CENTER -> {
                val k = minOf(w / bitmap.width.coerceAtLeast(1), h / bitmap.height.coerceAtLeast(1))
                val dw = bitmap.width * k
                val dh = bitmap.height * k
                val left = b.left + (w - dw) / 2f
                val top = b.top + (h - dh) / 2f
                canvas.drawBitmap(bitmap, null, RectF(left, top, left + dw, top + dh), paint)
            }
        }
    }

    override fun setAlpha(alpha: Int) {
        alphaValue = alpha.coerceIn(0, 255)
        paint.alpha = alphaValue
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    override fun getIntrinsicWidth(): Int = bitmap.width

    override fun getIntrinsicHeight(): Int = bitmap.height
}
