package com.sideroca.shinian

import android.graphics.Paint
import android.text.Spanned
import android.text.TextPaint
import android.text.style.MetricAffectingSpan
import android.text.style.ReplacementSpan

/**
 * FlowLayout 的 Android 真实现：用 TextPaint + 实际 span 测量混排字号/字体/替换元素。
 * 基字号由 [baseFontPx] 提供；每个测量会复制 TextPaint 并应用覆盖该段的 MetricAffectingSpan。
 */
class AndroidFlowMeasurer(
    private val basePaint: TextPaint,
    private val baseFontPx: Float
) : FlowLayout.FlowMeasurer {

    override fun measure(text: Spanned, from: Int, to: Int): FlowLayout.Measured {
        val tp = TextPaint(basePaint)
        tp.textSize = baseFontPx
        if (from >= 0 && to <= text.length && from < to) {
            val spans = text.getSpans(from, to, MetricAffectingSpan::class.java)
            // Spanned 返回顺序不保证按优先级；按 priority 从低到高应用（Android 实际绘制也是类似）
            spans.sortedByDescending { text.getSpanPriority(it) }.forEach { s ->
                val st = text.getSpanStart(s)
                val en = text.getSpanEnd(s)
                if (st < to && en > from) {
                    try { s.updateMeasureState(tp) } catch (_: Throwable) {}
                }
            }
        }
        val fm = tp.fontMetrics
        val w = if (from >= 0 && to <= text.length && from < to) tp.measureText(text, from, to) else 0f
        return FlowLayout.Measured(w, fm.ascent, fm.descent)
    }

    override fun measureReplacement(
        text: Spanned, span: ReplacementSpan, start: Int, end: Int
    ): FlowLayout.Measured {
        val tp = TextPaint(basePaint)
        tp.textSize = baseFontPx
        val spans = text.getSpans(start, end, MetricAffectingSpan::class.java)
        spans.sortedByDescending { text.getSpanPriority(it) }.forEach { s ->
            try { s.updateMeasureState(tp) } catch (_: Throwable) {}
        }
        val fm = Paint.FontMetricsInt()
        val w = try {
            span.getSize(tp, text, start, end, fm)
        } catch (_: Throwable) {
            0
        }
        return FlowLayout.Measured(w.toFloat(), fm.ascent.toFloat(), fm.descent.toFloat(), span)
    }

    override fun base(): FlowLayout.Measured {
        val tp = TextPaint(basePaint)
        tp.textSize = baseFontPx
        val fm = tp.fontMetrics
        return FlowLayout.Measured(0f, fm.ascent, fm.descent)
    }

    private fun Spanned.getSpanPriority(span: Any): Int {
        // Android 的 span priority 编码在 flags 高位；公开 API 没有直接读取方法，
        // 这里用反射不划算，退化为 0（目前测量层主要是 RelativeSizeSpan，顺序几乎不影响）。
        return 0
    }
}
