package com.sideroca.shinian.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.os.SystemClock
import com.sideroca.shinian.core.ui.UiImageFit
import com.sideroca.shinian.core.ui.UiSpriteSheetSpec

/** Sprite Sheet 逐帧 Drawable：按 cols/rows 切帧，fps 定时器驱动，支持 loop/once；离开可见区暂停。 */
class UiSpriteSheetDrawable(
    private val bmp: Bitmap,
    private val spec: UiSpriteSheetSpec,
    private val fit: UiImageFit = UiImageFit.FIT_CENTER
) : Drawable(), Runnable {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val columns = spec.columns.coerceAtLeast(1)
    private val rows = spec.rows.coerceAtLeast(1)
    private val frameCount = spec.effectiveFrameCount().coerceAtLeast(1)
    private val startFrame = spec.startFrame.coerceIn(0, frameCount - 1)
    private val endFrame = (if (spec.endFrame < 0) frameCount - 1 else spec.endFrame).coerceIn(startFrame, frameCount - 1)
    private var frame = startFrame
    private var scheduled = false

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty || bmp.isRecycled) return
        val sw = (bmp.width / columns).coerceAtLeast(1)
        val sh = (bmp.height / rows).coerceAtLeast(1)
        val idx = frame.coerceIn(0, frameCount - 1)
        val col = idx % columns
        val row = idx / columns
        val src = Rect(col * sw, row * sh, col * sw + sw, row * sh + sh)
        val dst = RectF(b)
        when (fit) {
            UiImageFit.STRETCH, UiImageFit.NINE_PATCH -> canvas.drawBitmap(bmp, src, dst, paint)
            UiImageFit.TILE -> canvas.drawBitmap(bmp, src, dst, paint)
            else -> {
                val k = minOf(dst.width() / sw, dst.height() / sh)
                val dw = sw * k
                val dh = sh * k
                val l = dst.left + (dst.width() - dw) / 2f
                val t = dst.top + (dst.height() - dh) / 2f
                canvas.drawBitmap(bmp, src, RectF(l, t, l + dw, t + dh), paint)
            }
        }
        if (frameCount > 1 && spec.fps > 0) scheduleNext()
    }

    override fun run() {
        scheduled = false
        var next = frame + 1
        if (next > endFrame) {
            if (spec.loop) next = startFrame else { frame = endFrame; invalidateSelf(); return }
        }
        frame = next
        invalidateSelf()
    }

    private fun scheduleNext() {
        if (scheduled || callback == null) return
        scheduled = true
        val delay = (1000L / spec.fps.coerceAtLeast(1)).coerceAtLeast(16L)
        scheduleSelf(this, SystemClock.uptimeMillis() + delay)
    }

    override fun setVisible(visible: Boolean, restart: Boolean): Boolean {
        if (visible) {
            scheduleNext()
        } else {
            if (scheduled) {
                unscheduleSelf(this)
                scheduled = false
            }
        }
        return super.setVisible(visible, restart)
    }

    override fun setAlpha(alpha: Int) { paint.alpha = alpha.coerceIn(0, 255) }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    override fun getIntrinsicWidth(): Int = bmp.width / columns
    override fun getIntrinsicHeight(): Int = bmp.height / rows
}
