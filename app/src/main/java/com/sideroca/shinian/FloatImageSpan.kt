package com.sideroca.shinian

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.text.Layout
import android.text.TextPaint
import android.text.style.LeadingMarginSpan
import android.text.style.LineHeightSpan
import android.text.style.MetricAffectingSpan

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
    val gapPx: Int,
    /** 左浮 Doc.FloatMode.LEFT / 右浮 Doc.FloatMode.RIGHT */
    var side: String = Doc.FloatMode.LEFT,
    /**
     * 右浮专用：Android 没有 TrailingMarginSpan，用 MetricAffectingSpan 在「测量阶段」
     * 把文字横向放大 rightScale 倍，让行宽从右侧缩进去；绘制阶段不动 textScaleX，
     * 所以字仍是正常宽度，只是右边留出图片的宽度。
     */
    var rightScale: Float = 1f
) : MetricAffectingSpan(), LeadingMarginSpan {

    fun targetHeight(): Int =
        (widthPx.toFloat() * bmp.height / bmp.width).toInt().coerceAtLeast(1)

    override fun getLeadingMargin(first: Boolean): Int =
        if (side == Doc.FloatMode.RIGHT) 0 else widthPx + gapPx

    // 只在测量时放大字符宽度，让 StaticLayout 提前换行；绘制时保持原字宽
    override fun updateMeasureState(p: TextPaint) {
        if (side == Doc.FloatMode.RIGHT && rightScale > 1.0001f) {
            p.textScaleX = p.textScaleX * rightScale
        }
    }

    override fun updateDrawState(p: TextPaint) {
        // 故意不缩放：绘制和光标/选区都按正常字宽走
    }

    private val dst = Rect()

    override fun drawLeadingMargin(
        c: Canvas, p: Paint, x: Int, dir: Int, top: Int, baseline: Int, bottom: Int,
        text: CharSequence?, start: Int, end: Int, first: Boolean, layout: Layout
    ) {
        val t = text ?: return
        if (t.isEmpty()) return

        // 图片顶端锚在图片占位符自己所在的那一行（段落首行）。
        // 用户可以在图片后面按空行，再开始打字，这样文字就从图片中部/任意高度开始，
        // 而图片仍从锚点行顶部开始画。drawLeadingMargin 的 start/end 是当前行起止，
        // 不能拿来判断是不是锚点行。
        val anchorOff = anchor.coerceIn(0, t.length - 1)
        val lineDraw = layout.getLineForOffset(anchorOff)
        val lineCur = layout.getLineForVertical(top + 1)
        if (lineCur != lineDraw) return

        val imgTop = layout.getLineTop(lineDraw)
        val left = if (side == Doc.FloatMode.RIGHT) {
            (layout.width - widthPx).coerceAtLeast(0)
        } else {
            x
        }
        dst.set(left, imgTop, left + widthPx, imgTop + targetHeight())
        c.drawBitmap(bmp, null, dst, p)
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

class FloatPadSpan(var extra: Int, var targetPos: Int = -1) : LineHeightSpan {
    override fun chooseHeight(
        text: CharSequence?, start: Int, end: Int, spanstartv: Int, v: Int, fm: Paint.FontMetricsInt
    ) {
        if (extra <= 0) return
        // ⚠️ LineHeightSpan 会把高度加到**整个自然段的每一行**（即使 span 范围只覆盖一个字符）。
        //    所以必须只让包含目标字符的那一行增加高度，否则图片右侧的每一行都会被撑开，
        //    出现第一行与第二行之间巨大的空隙。
        if (targetPos >= 0 && (targetPos < start || targetPos >= end)) return
        fm.descent += extra
        fm.bottom += extra
    }
}
