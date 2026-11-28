package com.sideroca.shinian

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.text.Layout
import android.text.style.LeadingMarginSpan
import android.text.style.LineHeightSpan

/**
 * 图旁排文：图片画在段落左边距里，文字在其右侧成列。
 *
 * 正确的「浮动」行为（和 CSS float:left 一样）：
 *   · 第一行文字与图片**顶端对齐**（不再从图片中间开始）；
 *   · 只有**装得进图片高度**的行才缩进到右边；
 *   · 装不下的后续文字回到**整行宽度**，从图片下沿继续 —— 不会压在图片上，
 *     也不会在窄列里一直拖到图片下面。
 *
 * 「装得下几行」由 EditActivity.applyFloatPads() 根据当前 Layout 动态算出来，
 * 并把 span 的 end 收在最后一条合适行的行尾。这里只负责「画」和「缩进」。
 */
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

        // 图片的顶端 = **第一行正文**的顶端。
        // 图片自己所在的那一行可能是空的（插入时前面有一个换行），所以不能直接用 anchor 行。
        val lineDraw = firstTextLine(t, start, end, layout)
        val lineCur = layout.getLineForVertical(top + 1)
        if (lineCur != lineDraw) return

        val imgTop = layout.getLineTop(lineDraw)
        dst.set(x, imgTop, x + widthPx, imgTop + targetHeight())
        c.drawBitmap(bmp, null, dst, p)
    }

    private fun firstTextLine(t: CharSequence, spanStart: Int, spanEnd: Int, layout: Layout): Int {
        var i = anchor.coerceAtLeast(spanStart) + 1
        // 跳过图片后面的换行（以及别的图片占位符），找到第一行真正的文字
        while (i < spanEnd && i < t.length && (t[i] == '\n' || t[i] == '\r')) i++
        return if (i < spanEnd && i < t.length) {
            layout.getLineForOffset(i)
        } else {
            layout.getLineForOffset(anchor.coerceIn(0, (t.length - 1).coerceAtLeast(0)))
        }
    }
}

/**
 * 给旁排区域「最后一行」补足高度：保证图片下沿之后的正文从图片下方开始。
 *
 * 注意：计算目标高度时必须把已经加上的 [extra] 扣掉（自然行高），
 * 否则「加 padding → 行变高 → 不需要 padding → 去掉 → 行变矮」会来回抖。
 */
/**
 * 图旁排文的「装得下几行」纯数学：第一行必须保留；后续行只要自然下沿
 * 不超过图片下沿（+1px 容差）就继续留在右列。
 */
object FloatFit {
    fun lastFitLine(
        firstLine: Int,
        lineCount: Int,
        imgTop: Float,
        imgHeight: Float,
        bottomOf: (Int) -> Float
    ): Int {
        if (lineCount <= 0) return firstLine
        val imgBottom = imgTop + imgHeight
        var last = firstLine.coerceIn(0, lineCount - 1)
        var line = last
        while (line + 1 < lineCount) {
            val nb = bottomOf(line + 1)
            if (nb <= imgBottom + 1f) {
                last = line + 1
                line++
            } else {
                break
            }
        }
        return last
    }
}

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
