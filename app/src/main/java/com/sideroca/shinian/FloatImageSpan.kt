package com.sideroca.shinian

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.text.Layout
import android.text.style.LeadingMarginSpan
import android.text.style.LineHeightSpan

/** 图旁排文：图片画在段落左边距里，文字在其右侧成列。
 *  规则：图片后有文字（直到空行）→ 该区域整体左缩进，回车继续在列内；空行结束分栏。 */
class FloatImageSpan(
    var anchor: Int,
    val bmp: Bitmap,
    val path: String,
    var widthPx: Int,
    val gapPx: Int
) : LeadingMarginSpan {

    fun targetHeight(): Int =
        (widthPx.toFloat() * bmp.height / bmp.width).toInt().coerceAtLeast(1)

    override fun getLeadingMargin(first: Boolean): Int = widthPx + gapPx

    private val dst = Rect()

    override fun drawLeadingMargin(
        c: Canvas, p: Paint, x: Int, dir: Int, top: Int, baseline: Int, bottom: Int,
        text: CharSequence?, start: Int, end: Int, first: Boolean, layout: Layout
    ) {
        val t = text ?: return
        if (t.isEmpty()) return
        val a = anchor.coerceIn(0, t.length - 1)
        val lineAnchor = layout.getLineForOffset(a)
        val lineCur = layout.getLineForVertical(top + 1)
        if (lineCur != lineAnchor) return
        dst.set(x, top, x + widthPx, top + targetHeight())
        c.drawBitmap(bmp, null, dst, p)
    }
}

/** 给旁排区域"最后一行"补足高度：保证图片下方不压到后续内容 */
class FloatPadSpan(var extra: Int) : LineHeightSpan {
    override fun chooseHeight(
        text: CharSequence?, start: Int, end: Int, spanstartv: Int, v: Int, fm: Paint.FontMetricsInt
    ) {
        if (extra > 0) {
            fm.descent += extra
            fm.bottom += extra
        }
    }
}
