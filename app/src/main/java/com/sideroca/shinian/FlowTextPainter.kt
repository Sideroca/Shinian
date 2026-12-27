package com.sideroca.shinian

import android.graphics.Canvas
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

    /** 页面本地坐标绘制；调用方负责 translate/裁剪/页面背景。 */
    fun drawPage(
        canvas: Canvas, result: FlowLayout.Result, page: FlowLayout.Page
    ) {
        val text = result.text
        // 先画浮动媒体（文字区间已经避开它们）
        for (pl in page.placements) {
            val e = pl.element
            if (e != null) {
                e.drawFlow(canvas, pl.x, pl.y, pl.x + pl.width, pl.y + pl.height, paint)
            }
        }
        // 再画每行文字/行内元素
        for (row in page.rows) {
            for (piece in row.pieces) {
                drawPiece(canvas, text, row, piece)
            }
        }
    }

    private fun drawPiece(
        canvas: Canvas, text: Spanned, row: FlowLayout.Row, piece: FlowLayout.Piece
    ) {
        val glyphs = piece.glyphs
        var i = 0
        while (i < glyphs.size) {
            val g = glyphs[i]
            if (g.element != null) {
                val top = row.baseline + g.ascent
                val bottom = row.baseline + g.descent
                g.element.drawFlow(canvas, g.x, top, g.x + g.width, bottom, paint)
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
            var j = i + 1
            while (j < glyphs.size) {
                val n = glyphs[j]
                if (n.element != null || n.replacement != null) break
                if (n.from != runEnd) break
                if (hasBoundaryBetween(text, runEnd, n.to)) break
                runEnd = n.to
                j++
            }
            resetPaint()
            applySpans(text, runStart, runEnd)
            if (runEnd > runStart) {
                canvas.drawText(text, runStart, runEnd, runX, row.baseline, paint)
            }
            i = j
        }
    }

    private fun resetPaint() {
        paint.set(base)
        paint.textSize = baseFontPx
        paint.style = android.graphics.Paint.Style.FILL
        paint.strokeWidth = 0f
        paint.textSkewX = 0f
        paint.clearShadowLayer()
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
