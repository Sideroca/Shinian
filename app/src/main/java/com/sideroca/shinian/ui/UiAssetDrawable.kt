package com.sideroca.shinian.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.graphics.drawable.Drawable
import com.sideroca.shinian.core.ui.UiImageFit

/**
 * 控件图片皮肤：原图不裁剪，按 FIT_CENTER（保留完整形状）/ STRETCH / TILE 绘制；可着色。
 * normal/pressed/selected/disabled 多状态共用同一个 Drawable，Android 状态变化会自动重绘。
 */
class UiAssetDrawable(
    private val normal: Bitmap,
    private val fit: UiImageFit = UiImageFit.FIT_CENTER,
    tint: Int? = null,
    private val pressed: Bitmap? = null,
    private val selected: Bitmap? = null,
    private val disabled: Bitmap? = null
) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    init {
        if (tint != null) paint.colorFilter = PorterDuffColorFilter(tint, PorterDuff.Mode.SRC_IN)
    }

    private fun currentBitmap(): Bitmap? {
        val st = state
        if (!st.contains(android.R.attr.state_enabled) && disabled != null && !disabled.isRecycled) return disabled
        if (st.contains(android.R.attr.state_pressed) && pressed != null && !pressed.isRecycled) return pressed
        if (st.contains(android.R.attr.state_selected) && selected != null && !selected.isRecycled) return selected
        return if (normal.isRecycled) null else normal
    }

    override fun isStateful(): Boolean = pressed != null || selected != null || disabled != null

    override fun onStateChange(state: IntArray): Boolean {
        if (isStateful()) {
            invalidateSelf()
            return true
        }
        return false
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        val bmp = currentBitmap() ?: return
        val w = b.width().toFloat()
        val h = b.height().toFloat()
        when (fit) {
            UiImageFit.TILE -> {
                val bw = bmp.width.coerceAtLeast(1)
                val bh = bmp.height.coerceAtLeast(1)
                var y = b.top
                while (y < b.bottom) {
                    var x = b.left
                    while (x < b.right) {
                        canvas.drawBitmap(bmp, x.toFloat(), y.toFloat(), paint)
                        x += bw
                    }
                    y += bh
                }
            }
            UiImageFit.STRETCH, UiImageFit.NINE_PATCH -> {
                canvas.drawBitmap(bmp, null, RectF(b), paint)
            }
            UiImageFit.FIT_CENTER -> {
                val k = minOf(w / bmp.width.coerceAtLeast(1), h / bmp.height.coerceAtLeast(1))
                val dw = bmp.width * k
                val dh = bmp.height * k
                val left = b.left + (w - dw) / 2f
                val top = b.top + (h - dh) / 2f
                canvas.drawBitmap(bmp, null, RectF(left, top, left + dw, top + dh), paint)
            }
        }
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha.coerceIn(0, 255)
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    override fun getIntrinsicWidth(): Int = normal.width

    override fun getIntrinsicHeight(): Int = normal.height
}
