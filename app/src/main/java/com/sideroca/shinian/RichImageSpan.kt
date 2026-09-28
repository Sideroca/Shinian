package com.sideroca.shinian

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.text.style.ImageSpan

/** 可调宽度的笔记图片：宽度一改，立刻按新宽度排版绘制 */
class RichImageSpan(
    context: Context,
    val bmp: Bitmap,
    val path: String,
    var widthPx: Int
) : ImageSpan(BitmapDrawable(context.resources, bmp), ALIGN_BOTTOM) {

    /** 旁排中：收起为 0 尺寸（图片改由 FloatImageSpan 画在左边距） */
    var collapsed = false

    private fun targetHeight(): Int =
        (widthPx.toFloat() * bmp.height / bmp.width).toInt().coerceAtLeast(1)

    override fun getSize(paint: Paint, text: CharSequence?, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int {
        if (collapsed) {
            if (fm != null) {
                fm.ascent = 0
                fm.descent = 0
                fm.top = 0
                fm.bottom = 0
            }
            return 0
        }
        val d = super.getDrawable()
        d.setBounds(0, 0, widthPx, targetHeight())
        if (fm != null) {
            // 顶部对齐：基线保持在正常文字位置（行顶），行高由图片高度撑开 ——
            // 图片右侧的文字从图片最上沿开始写，而不是从右下角开始
            val fa = paint.fontMetricsInt.ascent
            fm.ascent = fa
            fm.descent = maxOf(
                paint.fontMetricsInt.descent,
                fa + targetHeight() + (targetHeight() * 0.02f).toInt()
            )
            fm.top = fm.ascent
            fm.bottom = fm.descent
        }
        return widthPx
    }

    override fun draw(canvas: Canvas, text: CharSequence?, start: Int, end: Int, x: Float, top: Int, y: Int, bottom: Int, paint: Paint) {
        if (collapsed) return
        // 图片画在行顶（自绘，不用 align 常量）：右侧文字与图片上沿平行起笔
        val d = super.getDrawable()
        d.setBounds(0, 0, widthPx, targetHeight())
        canvas.save()
        canvas.translate(x, top.toFloat())
        d.draw(canvas)
        canvas.restore()
    }

    override fun getDrawable(): Drawable {
        val d = super.getDrawable()
        d.setBounds(0, 0, widthPx, targetHeight())
        return d
    }
}
