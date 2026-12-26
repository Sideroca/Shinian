package com.sideroca.shinian

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.style.ReplacementSpan
import kotlin.math.max
import kotlin.math.min

/**
 * 数学/物理公式：内部保存 LaTeX 源，渲染结果由 MathRenderer（离线 KaTeX）异步提供。
 * 渲染前/失败时显示 [公式] + 源码占位；渲染后按 2x 位图画，保证清晰。
 */
class MathSpan(
    var latex: String,
    var display: Boolean,
    private val density: Float
) : ReplacementSpan() {

    var bitmap: Bitmap? = null
    var error: String? = null
    /** MathRenderer 内部标记：是否已排队/正在渲染，防止重复提交 */
    internal var queued: Boolean = false
    internal var renderedColor: Int = 0

    private val drawPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private fun maxContentWidth(): Int {
        val dm = android.content.res.Resources.getSystem().displayMetrics
        return (dm.widthPixels - 40f * density).toInt().coerceAtLeast((120f * density).toInt())
    }

    private fun maxContentHeight(): Int {
        val dm = android.content.res.Resources.getSystem().displayMetrics
        return (dm.heightPixels * 0.42f).toInt().coerceAtLeast((160f * density).toInt())
    }

    private fun logicalSize(paint: Paint): Pair<Float, Float>? {
        val b = bitmap ?: return null
        if (b.isRecycled || b.width <= 0 || b.height <= 0) return null
        return Pair(b.width / RENDER_SCALE, b.height / RENDER_SCALE)
    }

    override fun getSize(
        paint: Paint, text: CharSequence?, start: Int, end: Int, fm: Paint.FontMetricsInt?
    ): Int {
        val fs = paint.textSize.coerceAtLeast(1f)
        val maxW = maxContentWidth().toFloat()
        val maxH = maxContentHeight().toFloat()
        val size = logicalSize(paint)
        if (size == null) {
            // 占位：显示 [公式] + 截断源码
            val ph = "[公式] " + latex.replace('\n', ' ').take(22)
            textPaint.typeface = paint.typeface
            textPaint.textSize = fs * 0.90f
            val w = textPaint.measureText(ph).toInt().coerceAtLeast((fs * 2.5f).toInt())
            if (fm != null) {
                val need = (fs * 0.75f).toInt()
                fm.ascent = min(fm.ascent, -need)
                fm.top = min(fm.top, fm.ascent)
                fm.descent = max(fm.descent, need)
                fm.bottom = max(fm.bottom, fm.descent)
            }
            return if (display) maxW.toInt() else w
        }
        var scale = 1f
        val w0 = size.first
        val h0 = size.second
        if (w0 > maxW) scale = min(scale, maxW / w0)
        if (h0 * scale > maxH) scale = min(scale, maxH / h0)
        val w = w0 * scale
        val h = h0 * scale
        if (fm != null) {
            val need = (h / 2f + density * 2f).toInt().coerceAtLeast(1)
            fm.ascent = min(fm.ascent, -need)
            fm.top = min(fm.top, fm.ascent)
            fm.descent = max(fm.descent, need)
            fm.bottom = max(fm.bottom, fm.descent)
        }
        return if (display) maxW.toInt() else w.toInt().coerceAtLeast((fs * 0.6f).toInt())
    }

    override fun draw(
        canvas: Canvas, text: CharSequence?, start: Int, end: Int,
        x: Float, top: Int, y: Int, bottom: Int, paint: Paint
    ) {
        val fs = paint.textSize.coerceAtLeast(1f)
        val maxW = maxContentWidth().toFloat()
        val maxH = maxContentHeight().toFloat()
        val size = logicalSize(paint)
        if (size == null) {
            textPaint.typeface = paint.typeface
            textPaint.textSize = fs * 0.90f
            textPaint.color = paint.color
            val ph = "[公式] " + latex.replace('\n', ' ').take(22)
            val baseline = y.toFloat()
            if (display) {
                val w = textPaint.measureText(ph)
                canvas.drawText(ph, x + (maxW - w) / 2f, baseline, textPaint)
            } else {
                canvas.drawText(ph, x, baseline, textPaint)
            }
            return
        }
        val b = bitmap ?: return
        var scale = 1f
        if (size.first > maxW) scale = min(scale, maxW / size.first)
        if (size.second * scale > maxH) scale = min(scale, maxH / size.second)
        val w = size.first * scale
        val h = size.second * scale
        val left = if (display) x + (maxW - w) / 2f else x
        val cy = (top + bottom) / 2f
        val dst = RectF(left, cy - h / 2f, left + w, cy + h / 2f)
        canvas.drawBitmap(b, null, dst, drawPaint)
    }

    companion object {
        const val RENDER_SCALE = 2f
    }
}
