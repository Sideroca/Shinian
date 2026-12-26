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
    private val borderWidth: Float,
    /** 取景焦点：0=左/上，0.5=居中，1=右/下（笔记内可调） */
    cropX: Float = 0.5f,
    cropY: Float = 0.5f,
    /** true = 传入的 bmp 已经按卡片比例裁好，直接铺满 bounds（避免二次裁切/缩放） */
    private val fillBounds: Boolean = false
) : Drawable() {

    private val cropX = cropX.coerceIn(0f, 1f)
    private val cropY = cropY.coerceIn(0f, 1f)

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
        if (fillBounds) {
            canvas.drawBitmap(
                bmp, null,
                RectF(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat()),
                paint
            )
        } else {
            val scale = maxOf(b.width().toFloat() / bmp.width, b.height().toFloat() / bmp.height)
            val dw = bmp.width * scale
            val dh = bmp.height * scale
            val l = b.left - (dw - b.width()) * cropX
            val t = b.top - (dh - b.height()) * cropY
            canvas.drawBitmap(bmp, null, RectF(l, t, l + dw, t + dh), paint)
        }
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

    companion object {
        private val darkCache = HashMap<String, Boolean>()

        /**
         * 壁纸 + 蒙层**合成之后**的底色算不算深？
         *
         * 用来决定卡片上的字该用**墨色**还是**纸白** —— 这就是夕汀规范里的「**自动明度适配**」。
         * 没有它，就会出"深色壁纸上的灰字看不清"（用户说的"像被迷雾包裹"其实一半是这个问题）。
         *
         * 抽样 12×12 个点，够准而且几乎不花时间；结果按 key 缓存。
         */
        fun blendedIsDark(key: String, bmp: Bitmap, scrim: Int): Boolean {
            darkCache[key]?.let { return it }
            val dark = try {
                val sx = (bmp.width / 12).coerceAtLeast(1)
                val sy = (bmp.height / 12).coerceAtLeast(1)
                var sum = 0.0
                var n = 0
                var y = 0
                while (y < bmp.height) {
                    var x = 0
                    while (x < bmp.width) {
                        sum += lum(bmp.getPixel(x, y))
                        n++
                        x += sx
                    }
                    y += sy
                }
                val base = if (n == 0) 0.85 else sum / n
                val sa = Color.alpha(scrim) / 255.0
                (base * (1 - sa) + lum(scrim) * sa) < 0.52
            } catch (t: Throwable) {
                false        // 取不到像素（比如硬件位图）就当浅色处理，绝不让它崩
            }
            if (darkCache.size > 64) darkCache.clear()
            darkCache[key] = dark
            return dark
        }

        private fun lum(c: Int): Double =
            0.299 * Color.red(c) / 255.0 +
                0.587 * Color.green(c) / 255.0 +
                0.114 * Color.blue(c) / 255.0
    }
}
