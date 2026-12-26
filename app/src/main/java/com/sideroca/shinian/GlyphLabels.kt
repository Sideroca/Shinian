package com.sideroca.shinian

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import androidx.appcompat.widget.AppCompatTextView

/**
 * 单字符格式按钮（B / I / U）的「光学居中」标签。
 *
 * TextView 的 gravity=CENTER 居中的是**字体行宽**，不是墨迹；斜体 I 的字面
 * 还会向右斜，于是看起来像一根偏左/偏右的斜杠。这里直接按 [Paint.getTextBounds]
 * 的墨迹框居中，斜体、描边（B）都能稳稳落在方形按钮的正中间。
 */
class CenteredGlyphLabel @JvmOverloads constructor(
    context: android.content.Context,
    attrs: android.util.AttributeSet? = null
) : androidx.appcompat.widget.AppCompatTextView(context, attrs) {

    private val glyphBounds = android.graphics.Rect()

    override fun onDraw(canvas: Canvas) {
        val s = text?.toString() ?: return
        if (s.isEmpty()) return
        val p = paint
        p.getTextBounds(s, 0, s.length, glyphBounds)
        val pad = if (p.style == Paint.Style.FILL_AND_STROKE || p.style == Paint.Style.STROKE) {
            p.strokeWidth / 2f
        } else {
            0f
        }
        // 描边的墨迹会向外多出 strokeWidth/2，把它一起算进居中框
        val inkW = glyphBounds.width() + pad * 2f
        val inkH = glyphBounds.height() + pad * 2f
        val x = (width - inkW) / 2f - glyphBounds.left + pad
        val y = (height - inkH) / 2f - glyphBounds.top + pad
        canvas.drawText(s, x, y, p)
    }
}

/**
 * 格式按钮上的「S」：**自己画那条删除线**。
 *
 * 为什么不用 `Paint.STRIKE_THRU_TEXT_FLAG` —— 系统画的那条线**又细又短**
 * （粗细由字体度量决定，长度只跟字形一样宽），在这一排方按钮里几乎看不出来。
 * 自己画就能同时做到：**更粗**（0.09 字高，下限 1.6dp）+ **两边各伸出去 0.24 字宽**。
 */
class StrikeLabel @JvmOverloads constructor(
    context: android.content.Context,
    attrs: android.util.AttributeSet? = null
) : androidx.appcompat.widget.AppCompatTextView(context, attrs) {

    private val deco = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val s = text?.toString() ?: return
        if (s.isEmpty()) return
        val fs = textSize
        deco.color = currentTextColor
        deco.strokeWidth = (fs * 0.09f)
            .coerceAtLeast(resources.displayMetrics.density * 1.6f)

        // 按钮是方的、文字用 gravity=CENTER 居中 → 直接按视图中心算，不依赖 Layout 的对齐
        val tw = paint.measureText(s)
        val cx = width / 2f
        val extra = fs * 0.24f                     // 两边各伸出去一点
        val fm = paint.fontMetrics
        val y = baseline + (fm.ascent + fm.descent) / 2f   // 字的视觉中线
        canvas.drawLine(cx - tw / 2f - extra, y, cx + tw / 2f + extra, y, deco)
    }
}
