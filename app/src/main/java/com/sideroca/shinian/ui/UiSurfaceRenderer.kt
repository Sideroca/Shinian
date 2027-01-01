package com.sideroca.shinian.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.view.View
import com.sideroca.shinian.core.ui.UiImageFit
import com.sideroca.shinian.core.ui.UiSurfaceSpec
import java.io.File
import kotlin.math.max
import kotlin.math.min

/** 统一 Surface 的 Android 绘制适配（填充色 / 静态图 / 动态图；支持壁纸 COVER/crop/焦点）。 */
object UiSurfaceRenderer {
    fun resolveFile(filesDir: File, rawPath: String): File? {
        if (rawPath.isBlank()) return null
        val f = File(rawPath).let { if (it.isAbsolute) it else File(filesDir, rawPath) }
        return if (f.exists() && f.length() > 0) f else null
    }

    fun apply(view: View, spec: UiSurfaceSpec, filesDir: File) {
        if (!spec.visible) {
            view.visibility = View.GONE
            return
        }
        view.visibility = View.VISIBLE
        view.alpha = spec.alpha.coerceIn(0f, 1f)
        val f = resolveFile(filesDir, spec.imagePath)
        if (f != null) {
            val animated = UiMediaSkin.decodeAnimated(f, view)
            if (animated != null) {
                UiMediaSkin.stop(view.background)
                view.background = UiAnimatedAssetDrawable(animated = animated, fit = spec.fit)
                return
            }
            val bmp = try { BitmapFactory.decodeFile(f.absolutePath) } catch (_: Throwable) { null }
            if (bmp != null) {
                UiMediaSkin.stop(view.background)
                view.background = UiSurfaceBitmapDrawable(bmp, spec)
                return
            }
        }
        val fill = spec.fillColor
        if (fill != null) {
            UiMediaSkin.stop(view.background)
            view.background = ColorDrawable(fill)
        }
    }
}

/** Surface 位图 Drawable：crop/COVER 焦点裁切、FIT_CENTER、STRETCH、TILE。 */
class UiSurfaceBitmapDrawable(
    private val bmp: Bitmap,
    private val spec: UiSurfaceSpec
) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty || bmp.isRecycled) return
        val bw = bmp.width.coerceAtLeast(1)
        val bh = bmp.height.coerceAtLeast(1)
        val w = b.width().toFloat()
        val h = b.height().toFloat()
        val crop = spec.crop
        when {
            crop != null && crop.size == 4 -> {
                val src = Rect(
                    (crop[0] * bw).toInt().coerceIn(0, bw - 1),
                    (crop[1] * bh).toInt().coerceIn(0, bh - 1),
                    (crop[2] * bw).toInt().coerceIn(1, bw),
                    (crop[3] * bh).toInt().coerceIn(1, bh)
                )
                if (src.width() > 0 && src.height() > 0) canvas.drawBitmap(bmp, src, RectF(b), paint)
            }
            spec.cover -> {
                val ta = w / h
                val sa = bw.toFloat() / bh
                var cw = bw.toFloat()
                var ch = bh.toFloat()
                if (sa > ta) cw = bh * ta else ch = bw / ta
                val left = (bw - cw) * spec.focalX.coerceIn(0f, 1f)
                val top = (bh - ch) * spec.focalY.coerceIn(0f, 1f)
                val src = Rect(
                    left.toInt().coerceIn(0, bw - 1),
                    top.toInt().coerceIn(0, bh - 1),
                    (left + cw).toInt().coerceIn(1, bw),
                    (top + ch).toInt().coerceIn(1, bh)
                )
                if (src.width() > 0 && src.height() > 0) canvas.drawBitmap(bmp, src, RectF(b), paint)
            }
            spec.fit == UiImageFit.TILE -> {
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
            spec.fit == UiImageFit.STRETCH || spec.fit == UiImageFit.NINE_PATCH -> {
                canvas.drawBitmap(bmp, null, RectF(b), paint)
            }
            else -> {
                val k = min(w / bw, h / bh)
                val dw = bw * k
                val dh = bh * k
                val l = b.left + (w - dw) / 2f
                val t = b.top + (h - dh) / 2f
                canvas.drawBitmap(bmp, null, RectF(l, t, l + dw, t + dh), paint)
            }
        }
    }

    override fun setAlpha(alpha: Int) { paint.alpha = alpha.coerceIn(0, 255) }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    override fun getIntrinsicWidth(): Int = bmp.width
    override fun getIntrinsicHeight(): Int = bmp.height
}
