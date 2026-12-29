package com.sideroca.shinian.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import com.sideroca.shinian.core.ui.UiImageFit

/**
 * 动态图片皮肤（GIF / 动态 WebP / APNG）：
 * - 动画帧按 UiAssetDrawable 同样的 fit 规则绘制（FIT_CENTER/STRETCH/TILE），不再被 View 拉满变形；
 * - 支持 tintColor 与 pressed/selected/disabled 静态状态图（状态图优先于动画帧）；
 * - 与 UiAssetDrawable 一样由 View 状态变化触发重绘。
 */
class UiAnimatedAssetDrawable(
    private val animated: AnimatedImageDrawable,
    private val fit: UiImageFit = UiImageFit.FIT_CENTER,
    tint: Int? = null,
    private val pressed: Bitmap? = null,
    private val selected: Bitmap? = null,
    private val disabled: Bitmap? = null
) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    init {
        if (tint != null) applyColorFilter(PorterDuffColorFilter(tint, PorterDuff.Mode.SRC_IN))
    }

    private fun applyColorFilter(cf: ColorFilter?) {
        paint.colorFilter = cf
        try {
            animated.colorFilter = cf
        } catch (_: Throwable) {
        }
    }

    private fun stateBitmap(): Bitmap? {
        val st = state
        if (!st.contains(android.R.attr.state_enabled) && disabled != null && !disabled.isRecycled) return disabled
        if (st.contains(android.R.attr.state_pressed) && pressed != null && !pressed.isRecycled) return pressed
        if (st.contains(android.R.attr.state_selected) && selected != null && !selected.isRecycled) return selected
        return null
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
        val bmp = stateBitmap()
        if (bmp != null) {
            drawBitmapFit(canvas, bmp, b.left, b.top, b.width(), b.height())
            return
        }
        val iw = animated.intrinsicWidth.coerceAtLeast(1)
        val ih = animated.intrinsicHeight.coerceAtLeast(1)
        when (fit) {
            UiImageFit.TILE -> {
                var y = b.top
                while (y < b.bottom) {
                    var x = b.left
                    while (x < b.right) {
                        animated.setBounds(x, y, x + iw, y + ih)
                        animated.draw(canvas)
                        x += iw
                    }
                    y += ih
                }
            }
            UiImageFit.STRETCH, UiImageFit.NINE_PATCH -> {
                animated.setBounds(b)
                animated.draw(canvas)
            }
            UiImageFit.FIT_CENTER -> {
                val k = minOf(b.width().toFloat() / iw, b.height().toFloat() / ih)
                val dw = (iw * k).toInt().coerceAtLeast(1)
                val dh = (ih * k).toInt().coerceAtLeast(1)
                val left = b.left + (b.width() - dw) / 2
                val top = b.top + (b.height() - dh) / 2
                animated.setBounds(left, top, left + dw, top + dh)
                animated.draw(canvas)
            }
        }
    }

    private fun drawBitmapFit(canvas: Canvas, bmp: Bitmap, left: Int, top: Int, w: Int, h: Int) {
        if (w <= 0 || h <= 0) return
        when (fit) {
            UiImageFit.TILE -> {
                val bw = bmp.width.coerceAtLeast(1)
                val bh = bmp.height.coerceAtLeast(1)
                var y = top
                while (y < top + h) {
                    var x = left
                    while (x < left + w) {
                        canvas.drawBitmap(bmp, x.toFloat(), y.toFloat(), paint)
                        x += bw
                    }
                    y += bh
                }
            }
            UiImageFit.STRETCH, UiImageFit.NINE_PATCH -> {
                canvas.drawBitmap(bmp, null, RectF(left.toFloat(), top.toFloat(), (left + w).toFloat(), (top + h).toFloat()), paint)
            }
            UiImageFit.FIT_CENTER -> {
                val k = minOf(w.toFloat() / bmp.width.coerceAtLeast(1), h.toFloat() / bmp.height.coerceAtLeast(1))
                val dw = bmp.width * k
                val dh = bmp.height * k
                val x = left + (w - dw) / 2f
                val y = top + (h - dh) / 2f
                canvas.drawBitmap(bmp, null, RectF(x, y, x + dw, y + dh), paint)
            }
        }
    }

    override fun setAlpha(alpha: Int) {
        val a = alpha.coerceIn(0, 255)
        paint.alpha = a
        try {
            animated.alpha = a
        } catch (_: Throwable) {
        }
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        applyColorFilter(colorFilter)
        invalidateSelf()
    }

    /** 供恢复默认/重新 apply 时停掉动画；colorFilter 保留无影响。 */
    fun stop() {
        try {
            animated.stop()
        } catch (_: Throwable) {
        }
    }

    override fun setVisible(visible: Boolean, restart: Boolean): Boolean {
        val changed = super.setVisible(visible, restart)
        if (changed || restart) {
            try {
                if (visible) animated.start() else animated.stop()
            } catch (_: Throwable) {
            }
        }
        return changed
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    override fun getIntrinsicWidth(): Int = animated.intrinsicWidth

    override fun getIntrinsicHeight(): Int = animated.intrinsicHeight
}
