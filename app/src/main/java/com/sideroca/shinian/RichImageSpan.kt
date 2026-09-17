package com.sideroca.shinian

import android.content.Context
import android.graphics.Bitmap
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

    private fun targetHeight(): Int =
        (widthPx.toFloat() * bmp.height / bmp.width).toInt().coerceAtLeast(1)

    override fun getSize(paint: Paint, text: CharSequence?, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int {
        val d = super.getDrawable()
        d.setBounds(0, 0, widthPx, targetHeight())
        if (fm != null) {
            fm.ascent = -targetHeight()
            fm.descent = 0
            fm.top = fm.ascent
            fm.bottom = 0
        }
        return widthPx
    }

    override fun getDrawable(): Drawable {
        val d = super.getDrawable()
        d.setBounds(0, 0, widthPx, targetHeight())
        return d
    }
}
