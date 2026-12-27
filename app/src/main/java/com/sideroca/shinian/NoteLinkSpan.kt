package com.sideroca.shinian

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.text.style.ReplacementSpan

/**
 * 文章内的“跳转到另一篇笔记/卡片”按钮（类似知乎回答里嵌的跳转条）。
 * 外观沿用当前折叠胶囊：浅灰蓝圆角胶囊 + 细描边 + 文档图标 + 标题 + 右侧箭头（指向右表示跳转）。
 * 点击由 FlowEditorView 的 ReplacementSpan 命中交给 Activity 打开目标笔记。
 */
class NoteLinkSpan(
    var targetId: Long,
    var label: String,
    private val density: Float
) : ReplacementSpan() {

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val rect = RectF()

    // 与 FoldSpan 相同的 L20 参考色
    private val bgColor = 0xFFF2F5F9.toInt()
    private val strokeColor = 0xFF7B8797.toInt()
    private val inkColor = 0xFF2F3945.toInt()
    private val iconColor = 0xFF5F6B79.toInt()
    private val arrowColor = 0xFF6B7785.toInt()

    private fun alpha(c: Int, pct: Int): Int {
        val al = ((c ushr 24) and 0xFF) * pct.coerceIn(0, 100) / 100
        return (c and 0x00FFFFFF) or (al.coerceIn(0, 255) shl 24)
    }

    private fun displayTitle(): String = label.replace('\n', ' ').trim()
    private fun pillHeight(fs: Float): Float = fs * 1.78f

    private fun fittedTitle(paint: Paint, fs: Float, maxW: Float): String {
        var s = displayTitle()
        if (s.isEmpty()) s = "跳转笔记"
        tp.typeface = paint.typeface
        tp.textSize = fs * 0.82f
        if (tp.measureText(s) <= maxW) return s
        var cut = s.length
        while (cut > 1) {
            cut--
            val cand = s.substring(0, cut).trimEnd() + "…"
            if (tp.measureText(cand) <= maxW) return cand
        }
        return "…"
    }

    override fun getSize(
        paint: Paint, text: CharSequence?, start: Int, end: Int, fm: Paint.FontMetricsInt?
    ): Int {
        val fs = paint.textSize.coerceAtLeast(1f)
        val h = pillHeight(fs)
        if (fm != null) {
            val centerRel = -fs * 0.34f
            val topRel = (centerRel - h / 2f - density * 3f).toInt()
            val bottomRel = (centerRel + h / 2f + density * 3f).toInt()
            fm.ascent = minOf(fm.ascent, topRel)
            fm.top = minOf(fm.top, fm.ascent)
            fm.descent = maxOf(fm.descent, bottomRel)
            fm.bottom = maxOf(fm.bottom, fm.descent)
        }
        val padL = fs * 0.78f
        val iconW = fs * 0.68f
        val gap1 = fs * 0.44f
        val gap2 = fs * 0.55f
        val arrowW = fs * 0.62f
        val padR = fs * 0.78f
        val titleStr = fittedTitle(paint, fs, fs * 11.5f)
        val tw = tp.measureText(titleStr)
        return (padL + iconW + gap1 + tw + gap2 + arrowW + padR)
            .toInt().coerceAtLeast((fs * 5.8f).toInt())
    }

    override fun draw(
        canvas: Canvas, text: CharSequence?, start: Int, end: Int,
        x: Float, top: Int, y: Int, bottom: Int, paint: Paint
    ) {
        val fs = paint.textSize.coerceAtLeast(1f)
        val w = getSize(paint, text, start, end, null).toFloat()
        val h = pillHeight(fs)
        val cy = y - fs * 0.34f
        val left = x
        val right = x + w
        val pct = try { Settings.foldChipAlphaPct() } catch (_: Throwable) { 100 }

        rect.set(left, cy - h / 2f, right, cy + h / 2f)
        val rad = h / 2f
        p.style = Paint.Style.FILL
        p.color = alpha(bgColor, pct)
        p.pathEffect = null
        canvas.drawRoundRect(rect, rad, rad, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = density.coerceAtLeast(1f)
        p.color = alpha(strokeColor, (pct * 0.55f).toInt())
        canvas.drawRoundRect(rect, rad, rad, p)

        // 左侧文档图标（与 FoldSpan 一致，表示“另一篇笔记”）
        val ix = left + fs * 0.78f
        val iw = fs * 0.66f
        val ih = fs * 0.80f
        val iTop = cy - ih / 2f
        val cut = iw * 0.34f
        val corner = iw * 0.14f
        path.reset()
        path.moveTo(ix, iTop + corner)
        path.quadTo(ix, iTop, ix + corner, iTop)
        path.lineTo(ix + iw - cut, iTop)
        path.lineTo(ix + iw, iTop + cut)
        path.lineTo(ix + iw, iTop + ih - corner)
        path.quadTo(ix + iw, iTop + ih, ix + iw - corner, iTop + ih)
        path.lineTo(ix + corner, iTop + ih)
        path.quadTo(ix, iTop + ih, ix, iTop + ih - corner)
        path.close()
        p.style = Paint.Style.STROKE
        p.strokeWidth = density * 1.25f
        p.strokeJoin = Paint.Join.ROUND
        p.strokeCap = Paint.Cap.ROUND
        p.color = alpha(iconColor, (pct * 0.85f).toInt())
        canvas.drawPath(path, p)
        canvas.drawLine(ix + iw - cut, iTop, ix + iw - cut, iTop + cut, p)
        canvas.drawLine(ix + iw - cut, iTop + cut, ix + iw, iTop + cut, p)
        p.strokeWidth = density * 0.85f
        val lineL = ix + iw * 0.24f
        val lineR = ix + iw * 0.76f
        for (k in 0..2) {
            val ly = iTop + ih * (0.52f + k * 0.15f)
            canvas.drawLine(lineL, ly, lineR, ly, p)
        }

        // 标题
        val titleStr = fittedTitle(paint, fs, fs * 11.5f)
        val tx = ix + iw + fs * 0.44f
        tp.typeface = paint.typeface
        tp.textSize = fs * 0.82f
        tp.color = alpha(inkColor, pct)
        tp.isAntiAlias = true
        val baseline = cy - (tp.descent() + tp.ascent()) / 2f
        canvas.drawText(titleStr, tx, baseline, tp)

        // 右侧“向右”箭头（跳转，区别于折叠的向下箭头）
        val acx = right - fs * 0.78f - fs * 0.31f
        val aw = fs * 0.27f
        val ah = fs * 0.34f
        p.style = Paint.Style.STROKE
        p.strokeWidth = density * 1.35f
        p.strokeCap = Paint.Cap.ROUND
        p.strokeJoin = Paint.Join.ROUND
        p.color = alpha(arrowColor, (pct * 0.9f).toInt())
        canvas.drawLine(acx - aw, cy - ah, acx, cy, p)
        canvas.drawLine(acx - aw, cy + ah, acx, cy, p)
        canvas.drawLine(acx, cy, acx + aw, cy, p)
    }
}
