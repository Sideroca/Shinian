package com.sideroca.shinian

import android.text.Spanned
import android.text.style.ReplacementSpan

/**
 * 区域排版根基：每个文字区域（左/中/右）各自有一条向下的写作指针，按实际行高累加，
 * 不再让全页共用同一张 y 行表。
 *
 * 规则：
 *  - 横向区域来自媒体几何（[FlowRegions]）；区域高度是软边界：行顶仍在区域内就允许整行向下越界；
 *  - 越界行下方的完整新行从它的底部继续（特殊带）；
 *  - 不同区域各自推进 y，不要求列与列行相位一致；
 *  - 媒体占位符：后面的文字跳到该媒体右侧区域顶部；无右侧区域则落到媒体下方整行区域；
 *  - 普通换行留在当前区域下一行；区域写满后按区域顺序（先左右同带，再下方整带）换区；
 *  - 折叠/公式按 ReplacementSpan 实际宽高参与行高与换区。
 *
 * 这是纯计算层：不画图、不碰 View；输出 LineBox，之后由 FlowLayout → 画布/光标/点击复用。
 */
class FlowRegionLayout(
    private val text: Spanned,
    private val cfg: FlowLayout.Config,
    private val regions: List<FlowRegions.Region>,
    private val placements: List<FlowLayout.Placement>,
    private val measurer: FlowLayout.FlowMeasurer,
    private val startOffset: Int = 0,
    private val endOffset: Int = text.length
) {

    data class LineBox(
        val regionIndex: Int,
        val x0: Float,
        val x1: Float,
        val y: Float,
        val height: Float,
        val baseline: Float,
        val startOffset: Int,
        val endOffset: Int,
        val glyphs: List<FlowLayout.Glyph>,
        val softOverflow: Boolean,
        val quoteIndent: Float = 0f
    ) {
        val bottom: Float get() = y + height
    }

    data class Result(
        val lines: List<LineBox>,
        val nextOffset: Int,
        val endedByPageBreak: Boolean,
        val regionCursors: List<Float>
    )

    private val base = measurer.base()
    private val sortedRegions: List<FlowRegions.Region> = regions.sortedWith(compareBy({ it.y0 }, { it.x0 }))
    private val cursor = FloatArray(sortedRegions.size)
    private val placementByOffset: Map<Int, FlowLayout.Placement> =
        placements.associateBy { it.offset }

    private fun lineHeight(ascent: Float, descent: Float): Float =
        ((descent - ascent) * cfg.lineSpacingMultiplier + cfg.lineSpacingExtra).coerceAtLeast(1f)

    private fun nextCodePointEnd(i: Int): Int {
        if (i + 1 < text.length && Character.isHighSurrogate(text[i]) && Character.isLowSurrogate(text[i + 1])) return i + 2
        return (i + 1).coerceAtMost(text.length)
    }

    private fun replacementAt(off: Int): Pair<ReplacementSpan, Int>? {
        val at = (off + 1).coerceAtMost(text.length)
        val spans = text.getSpans(off, at, ReplacementSpan::class.java)
        for (sp in spans) {
            val s = text.getSpanStart(sp); val e = text.getSpanEnd(sp)
            if (s >= 0 && s <= off && e > off) return sp to e
        }
        return null
    }

    fun layout(): Result {
        val lines = ArrayList<LineBox>()
        if (sortedRegions.isEmpty()) {
            return Result(lines, startOffset.coerceAtMost(endOffset), false, emptyList())
        }
        for (i in sortedRegions.indices) cursor[i] = sortedRegions[i].y0
        var cur = 0
        var y = sortedRegions[0].y0
        var off = startOffset.coerceIn(0, text.length)
        val end = endOffset.coerceIn(off, text.length)

        fun flushLine(
            glyphs: MutableList<FlowLayout.Glyph>,
            lineStart: Int,
            lineEnd: Int,
            ascent: Float,
            descent: Float,
            forceEmpty: Boolean,
            qIndent: Float
        ): Boolean {
            if (glyphs.isEmpty() && !forceEmpty) return false
            val r = sortedRegions[cur]
            val h = lineHeight(ascent, descent)
            val baseline = y - ascent
            val bottom = y + h
            val soft = r.y1 < Float.MAX_VALUE / 2f && bottom > r.y1 + 0.01f
            val lx0 = maxOf(r.x0, qIndent)
            lines.add(LineBox(cur, lx0, r.x1, y, h, baseline, lineStart, lineEnd, ArrayList(glyphs), soft, qIndent))
            cursor[cur] = bottom
            y = bottom
            return soft
        }

        var guard = 0
        while (off < end && guard++ < 200_000) {
            // 当前区域已写满：换下一个区域（下方整带从软越界行底部继续）
            var r = sortedRegions[cur]
            if (r.y1 < Float.MAX_VALUE / 2f && y >= r.y1 - 0.5f) {
                val nxt = advanceToNext(cur, y) ?: break
                cur = nxt
                y = cursor[cur]
                continue
            }
            r = sortedRegions[cur]
            var quoteIndent = 0f
            if (off in 0 until text.length) {
                val qSpans = text.getSpans(off, (off + 1).coerceAtMost(text.length), QuoteBarSpan::class.java)
                for (q in qSpans) {
                    val qs = text.getSpanStart(q); val qe = text.getSpanEnd(q)
                    if (qs <= off && off < qe) {
                        quoteIndent = maxOf(quoteIndent, try { q.getLeadingMargin(true).toFloat() } catch (_: Throwable) { 0f })
                    }
                }
            }
            val lineX0 = maxOf(r.x0, quoteIndent)
            var x = lineX0
            val glyphs = ArrayList<FlowLayout.Glyph>()
            var lineStart = off
            var ascent = Float.MAX_VALUE
            var descent = -Float.MAX_VALUE
            var forceEmpty = false
            var lineEnded = false

            while (off < end && !lineEnded) {
                val ch = text[off]
                if (ch == '\n') {
                    off++
                    forceEmpty = glyphs.isEmpty()
                    lineEnded = true
                    break
                }
                if (ch == cfg.pageBreakChar) {
                    off++
                    if (glyphs.isNotEmpty()) flushLine(glyphs, lineStart, off - 1, ascent, descent, false, quoteIndent)
                    return Result(lines, off, true, cursor.toList())
                }
                // 显式媒体占位符：切到该媒体右侧区域（没有右侧则媒体下方整行）
                val pl = placementByOffset[off]
                if (pl != null) {
                    if (glyphs.isNotEmpty()) {
                        flushLine(glyphs, lineStart, off, ascent, descent, false, quoteIndent)
                        glyphs.clear()   // 已经落成一行，避免外层再次 flush 重复一行
                    }
                    off = (off + 1).coerceAtMost(end)
                    val target = routeAfterMedia(pl)
                    if (target >= 0) {
                        cur = target
                        cursor[cur] = maxOf(cursor[cur], sortedRegions[cur].y0)
                        y = cursor[cur]
                    } else {
                        // 没有右侧区域且没有下方区域：仍在当前区域继续
                    }
                    lineEnded = true
                    break
                }
                val rep = replacementAt(off)
                if (rep != null) {
                    val (span, spanEnd) = rep
                    val s = text.getSpanStart(span).coerceAtLeast(off)
                    val e = spanEnd.coerceAtLeast(s + 1).coerceAtMost(end)
                    val m = measurer.measureReplacement(text, span, s, e)
                    val w = m.width
                    val lh = lineHeight(m.ascent, m.descent)
                    if (glyphs.isNotEmpty() && x + w > r.x1 + 0.01f) {
                        lineEnded = true
                        break
                    }
                    // 放不下当前区域高度：中间窄区折叠限高在编辑层拦截；这里允许整块越过软边界
                    val g = FlowLayout.Glyph(off, e, x, w, m.ascent, m.descent, span, null)
                    glyphs.add(g)
                    x += w
                    off = e
                    ascent = minOf(ascent, m.ascent)
                    descent = maxOf(descent, m.descent)
                    // 超高块：本行直接结束，避免同列后续文字跟着它的高基线走
                    if (lh > lineHeight(base.ascent, base.descent) * 2.5f) lineEnded = true
                    continue
                }
                val cpEnd = nextCodePointEnd(off)
                val m = measurer.measure(text, off, cpEnd)
                if (glyphs.isNotEmpty() && x + m.width > r.x1 + 0.01f) {
                    lineEnded = true
                    break
                }
                val g = FlowLayout.Glyph(off, cpEnd, x, m.width, m.ascent, m.descent, null, null)
                glyphs.add(g)
                x += m.width
                off = cpEnd
                ascent = minOf(ascent, m.ascent)
                descent = maxOf(descent, m.descent)
            }

            val a = if (glyphs.isEmpty()) base.ascent else ascent
            val d = if (glyphs.isEmpty()) base.descent else descent
            flushLine(glyphs, lineStart, off, a, d, forceEmpty, quoteIndent)

            // 行数安全：区域都无限时也能推进；若一行没消耗任何字符，强制前进防死循环
            if (off <= lineStart) off = (lineStart + 1).coerceAtMost(end)
        }

        // 末尾空行 ghost（与正文编辑器习惯一致；分页页尾也按本页最后一字判断）
        if (off >= end && end > startOffset) {
            val chLast = text[(end - 1).coerceIn(0, text.length - 1)]
            if (chLast == '\n') {
                val r = sortedRegions[cur]
                if (r.y1 > y + 0.5f || r.y1 >= Float.MAX_VALUE / 2f) {
                    val h = lineHeight(base.ascent, base.descent)
                    lines.add(LineBox(cur, r.x0, r.x1, y, h, y - base.ascent, off, off, emptyList(), false))
                    cursor[cur] = y + h
                }
            }
        }
        return Result(lines, off, false, cursor.toList())
    }

    private fun advanceToNext(cur: Int, yBottom: Float): Int? {
        if (cur + 1 >= sortedRegions.size) return null
        val prev = sortedRegions[cur]
        val next = sortedRegions[cur + 1]
        val startY = if (next.y0 > prev.y0 + 0.5f) maxOf(next.y0, yBottom) else next.y0
        cursor[cur + 1] = maxOf(cursor[cur + 1], startY)
        return cur + 1
    }

    /** 媒体后路由：该媒体右侧区域；没有则媒体下方整带（从媒体底边开始，不压进上一列）。 */
    private fun routeAfterMedia(pl: FlowLayout.Placement): Int {
        val bandY = pl.y + 0.5f
        val mediaRight = pl.x + pl.width
        val mediaBottom = pl.y + pl.height
        // 同带右侧区域
        val right = sortedRegions.indices
            .filter { i ->
                val r = sortedRegions[i]
                r.y0 <= bandY + 0.5f && r.y1 > bandY + 0.5f && r.x0 >= mediaRight - 0.5f
            }
            .minByOrNull { sortedRegions[it].x0 }
        if (right != null) {
            cursor[right] = sortedRegions[right].y0
            return right
        }
        // 媒体下方整带：第一个 y0 >= mediaBottom - 0.5 且横向覆盖媒体左边/正文宽的区域
        val below = sortedRegions.indices
            .filter { i ->
                val r = sortedRegions[i]
                r.y0 >= mediaBottom - 0.5f && r.y1 >= mediaBottom
            }
            .minByOrNull { sortedRegions[it].y0 }
        if (below != null) {
            cursor[below] = maxOf(sortedRegions[below].y0, mediaBottom)
            return below
        }
        return -1
    }
}
