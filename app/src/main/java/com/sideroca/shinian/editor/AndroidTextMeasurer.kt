package com.sideroca.shinian.editor

import android.graphics.Typeface
import android.text.TextPaint
import com.sideroca.shinian.core.layout.TextMeasurer
import com.sideroca.shinian.core.layout.TextMetrics
import com.sideroca.shinian.core.model.TextStyle

/** 把终局排版核心的文字测量接口接到 Android TextPaint。 */
class AndroidTextMeasurer(
    basePaint: TextPaint,
    baseFontPx: Float
) : TextMeasurer {
    private val paint = TextPaint(basePaint)
    private val baseSize = baseFontPx

    init {
        paint.typeface = basePaint.typeface ?: Typeface.DEFAULT
    }

    override fun base(fontSizePx: Float): TextMetrics {
        paint.textSize = fontSizePx
        val fm = paint.fontMetrics
        return TextMetrics(0f, fm.ascent, fm.descent)
    }

    override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle): TextMetrics {
        paint.textSize = fontSizePx
        val s = String(Character.toChars(codePoint))
        val fm = paint.fontMetrics
        return TextMetrics(paint.measureText(s), fm.ascent, fm.descent)
    }
}
