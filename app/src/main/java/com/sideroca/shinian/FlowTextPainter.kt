package com.sideroca.shinian

import android.graphics.Canvas
import android.graphics.Paint
import android.text.Spanned
import android.text.TextPaint
import android.text.style.CharacterStyle
import android.text.style.ReplacementSpan

/**
 * 用 [FlowLayout.Result] 把一页画到 Canvas：
 *  - 普通文字按 span 分段绘制（颜色/粗/斜/阴影/RelativeSize 等实际生效）
 *  - ReplacementSpan（公式/折叠）调用其 draw
 *  - FlowElementSpan（图片/GIF/视频）调用其 drawFlow
 *  - 行表坐标与 FlowLayout 完全一致，光标/选区后续共用同一张表
 */
class FlowTextPainter(
    basePaint: TextPaint,
    private val baseFontPx: Float
) {
    private val paint = TextPaint(basePaint)
    private val base = TextPaint(basePaint).apply { textSize = baseFontPx }
    private val deco = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)

    /** 页面本地坐标绘制；调用方负责 translate/裁剪/页面背景。 */
    fun drawPage(
        canvas: Canvas, result: FlowLayout.Result, page: FlowLayout.Page,
        skipElement: ((FlowElementSpan) -> Boolean)? = null
    ) {
        val text = result.text
        // 先画浮动媒体（文字区间已经避开它们）
        for (pl in page.placements) {
            val e = pl.element
            if (e != null && skipElement?.invoke(e) != true) {
                e.drawFlow(canvas, pl.x, pl.y, pl.x + pl.width, pl.y + pl.height, paint)
            }
        }
        // 再画每行文字/行内元素
        for (row in page.rows) {
            if (row.quoteIndent > 0f) drawQuoteBar(canvas, row)
            for (piece in row.pieces) {
                drawPiece(canvas, text, row, piece, skipElement)
            }
        }
    }

    private fun drawPiece(
        canvas: Canvas, text: Spanned, row: FlowLayout.Row, piece: FlowLayout.Piece,
        skipElement: ((FlowElementSpan) -> Boolean)? = null
    ) {
        val glyphs = piece.glyphs
        var i = 0
        while (i < glyphs.size) {
            val g = glyphs[i]
            if (g.element != null) {
                if (skipElement?.invoke(g.element) != true) {
                    val top = row.baseline + g.ascent
                    val bottom = row.baseline + g.descent
                    g.element.drawFlow(canvas, g.x, top, g.x + g.width, bottom, paint)
                }
                i++
                continue
            }
            if (g.replacement != null) {
                resetPaint()
                applySpans(text, g.from, g.to)
                val top = row.baseline + g.ascent
                val bottom = row.baseline + g.descent
                try {
                    g.replacement.draw(
                        canvas, text, g.from, g.to, g.x,
                        top.toInt(), row.baseline.toInt(), bottom.toInt(), paint
                    )
                } catch (_: Throwable) {
                }
                i++
                continue
            }
            // 普通文字：把同一款式、连续的 glyph 合成一段 drawText
            val runStart = g.from
            var runEnd = g.to
            val runX = g.x
            var runEndX = g.x + g.width
            var runSize = baseFontPx
            var j = i + 1
            while (j < glyphs.size) {
                val n = glyphs[j]
                if (n.element != null || n.replacement != null) break
                if (n.from != runEnd) break
                if (hasBoundaryBetween(text, runEnd, n.to)) break
                runEnd = n.to
                runEndX = n.x + n.width
                j++
            }
            resetPaint()
            applySpans(text, runStart, runEnd)
            if (runEnd > runStart) {
                canvas.drawText(text, runStart, runEnd, runX, row.baseline, paint)
                runSize = paint.textSize
                drawCustomDecorations(canvas, text, runStart, runEnd, runX, runEndX, row.baseline, runSize, paint.color)
            }
            i = j
        }
    }

    /** 处理拾念自定义的下划线（离字距离/虚线）与删除线（粗细/位置/颜色）。 */

    private fun drawQuoteBar(canvas: Canvas, row: FlowLayout.Row) {
        val d = android.content.res.Resources.getSystem().displayMetrics.density
        val w = (runCatching { Settings.quoteBarWidthDp() }.getOrDefault(4f)).coerceAtLeast(1f) * d
        val pref = runCatching { Settings.quoteBarColor() }.getOrDefault(0)
        val color = if (pref == 0) RichText.QUOTE_BAR else (0xFF000000.toInt() or (pref and 0x00FFFFFF))
        deco.color = color
        deco.style = Paint.Style.FILL
        deco.pathEffect = null
        val r = w / 2f
        val left = 0f
        val top = row.y + d
        val bottom = (row.y + row.height - d).coerceAtLeast(top + 1f)
        canvas.drawRoundRect(left, top, left + w, bottom, r, r, deco)
    }

    private fun drawCustomDecorations(
        canvas: Canvas, text: Spanned, from: Int, to: Int,
        x0: Float, x1: Float, baseline: Float, size: Float, textColor: Int
    ) {
        if (x1 <= x0) return
        val d = android.content.res.Resources.getSystem().displayMetrics.density
        if (text.getSpans(from, to, UnderlineGapSpan::class.java).isNotEmpty()) {
            val w = (runCatching { Settings.underlineWidthDp() }.getOrDefault(1.05f)).coerceAtLeast(0.5f) * d
            val gap = (runCatching { Settings.underlineGapDp() }.getOrDefault(2f)).coerceAtLeast(0.5f) * d
            val pref = runCatching { Settings.underlineColor() }.getOrDefault(0)
            deco.color = if (pref == 0) textColor else pref
            deco.style = Paint.Style.STROKE
            deco.strokeWidth = w
            val y = baseline + size * 0.06f + gap
            val dashed = runCatching { Settings.underlineStyle() }.getOrDefault(0) == 1
            deco.pathEffect = if (dashed) android.graphics.DashPathEffect(floatArrayOf(4.2f * d, 3.2f * d), 0f) else null
            deco.strokeCap = if (dashed) Paint.Cap.BUTT else Paint.Cap.ROUND
            canvas.drawLine(x0, y, x1, y, deco)
            deco.pathEffect = null
        }
        if (text.getSpans(from, to, StrikeStyleSpan::class.java).isNotEmpty()) {
            val w = (runCatching { Settings.strikeWidthDp() }.getOrDefault(1.1f)).coerceAtLeast(0.5f) * d
            val pos = (runCatching { Settings.strikePosPct() }.getOrDefault(0)).coerceIn(-30, 30) / 100f
            val pref = runCatching { Settings.strikeColor() }.getOrDefault(0)
            deco.color = if (pref == 0) textColor else pref
            deco.style = Paint.Style.STROKE
            deco.strokeWidth = w
            deco.pathEffect = null
            deco.strokeCap = Paint.Cap.ROUND
            val y = baseline - size * (0.30f + pos)
            canvas.drawLine(x0, y, x1, y, deco)
        }
    }

    private fun resetPaint() {
        paint.set(base)
        paint.textSize = baseFontPx
        paint.style = android.graphics.Paint.Style.FILL
        paint.strokeWidth = 0f
        paint.textSkewX = 0f
        paint.clearShadowLayer()
        val ratio = try { Settings.bodyStroke() / 100f } catch (_: Throwable) { 0f }
        if (ratio > 0.0001f) {
            paint.style = android.graphics.Paint.Style.FILL_AND_STROKE
            paint.strokeJoin = android.graphics.Paint.Join.ROUND
            paint.strokeWidth = (baseFontPx * ratio).coerceIn(0.2f, 12f)
        }
    }

    private fun applySpans(text: Spanned, from: Int, to: Int) {
        if (from < 0 || to > text.length || from >= to) return
        val spans = text.getSpans(from, to, CharacterStyle::class.java)
        // Android 按优先级从高到低应用；透明 span 优先级最低，最后乘在字色上
        spans.sortedByDescending { priority(text.getSpanFlags(it)) }.forEach { s ->
            val st = text.getSpanStart(s)
            val en = text.getSpanEnd(s)
            if (st < to && en > from) {
                try { s.updateDrawState(paint) } catch (_: Throwable) {}
            }
        }
    }

    private fun priority(flags: Int): Int = (flags and 0xFF0000) ushr 16

    private fun hasBoundaryBetween(text: Spanned, a: Int, b: Int): Boolean {
        if (a >= b) return false
        // 只检查本段内可能出现样式的 span；数量远少于每个字
        val spans = text.getSpans(a, b, CharacterStyle::class.java)
        for (s in spans) {
            val st = text.getSpanStart(s)
            val en = text.getSpanEnd(s)
            if (st in (a + 1)..b || en in (a + 1)..b) return true
        }
        return false
    }
}
