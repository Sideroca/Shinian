package com.sideroca.shinian.core.edit

import com.sideroca.shinian.core.layout.PageLayoutResult
import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.TextBlock
import kotlin.math.max
import kotlin.math.min

/** 选区高亮矩形（页面坐标；纯 JVM 计算，渲染器只负责画）。 */
data class SelectionHighlightRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top

    fun verticallyTouches(other: SelectionHighlightRect, tolerance: Float = 0.01f): Boolean =
        other.top <= bottom + tolerance && other.bottom >= top - tolerance
}

/**
 * 选区高亮几何（纯 JVM，可测）：
 * - 同一行内把选中 glyph 合并成连续横条，字距造成的空隙也填满；
 * - 纵向用整行盒 y..bottom（含行距），相邻选中行无缝相接；
 * - 整行都选中时横条延伸到行排版右缘（line.x1），避免行尾锯齿/看起来没选满。
 */
object SelectionHighlight {

    fun rects(
        article: Article,
        page: PageLayoutResult,
        ranges: List<TextSelectionRange>,
        extendFullLineToRightEdge: Boolean = true
    ): List<SelectionHighlightRect> {
        if (ranges.isEmpty()) return emptyList()
        val byBlock = ranges.groupBy { it.blockId }
        val raw = ArrayList<SelectionHighlightRect>()
        for (stream in page.streams) {
            for (line in stream.lines) {
                val block = article.blocks[line.blockId] as? TextBlock ?: continue
                val lineRanges = byBlock[line.blockId] ?: continue
                val glyphs = line.glyphs
                if (glyphs.isEmpty()) {
                    // 选中范围内的空行/空段也画一整条高亮，填满上下选中行之间的空白，不露出“没选中”的缺口。
                    val covered = lineRanges.any { it.start <= line.startOffset && it.end > line.startOffset }
                    if (covered && line.x1 > line.x0) {
                        raw.add(SelectionHighlightRect(line.x0, line.y, line.x1, line.bottom))
                    }
                    continue
                }
                val intervals = ArrayList<FloatArray>() // [left, right]
                var prevSelected = false
                for (g in glyphs) {
                    var selStart = Int.MAX_VALUE
                    var selEnd = -1
                    for (r in lineRanges) {
                        val s = max(g.from, r.start)
                        val e = min(g.to, r.end)
                        if (e > s) {
                            selStart = min(selStart, s)
                            selEnd = max(selEnd, e)
                        }
                    }
                    if (selEnd <= selStart) {
                        prevSelected = false
                        continue
                    }
                    val denom = (g.to - g.from).coerceAtLeast(1).toFloat()
                    val l = g.x + g.width * (selStart - g.from) / denom
                    val r = g.x + g.width * (selEnd - g.from) / denom
                    val last = intervals.lastOrNull()
                    // 相邻 glyph 都被选中时即使中间有字距空隙也合并成一整条（行内连续）。
                    if (prevSelected && last != null) {
                        last[1] = max(last[1], r)
                    } else {
                        intervals.add(floatArrayOf(l, r))
                    }
                    prevSelected = true
                }
                if (intervals.isEmpty()) continue
                if (extendFullLineToRightEdge && line.endOffset > line.startOffset) {
                    val fullCovered = lineRanges.any { it.start <= line.startOffset && it.end >= line.endOffset }
                    if (fullCovered) {
                        val last = intervals.last()
                        last[1] = max(last[1], line.x1)
                    }
                }
                for (iv in intervals) {
                    val l = min(iv[0], iv[1])
                    val r = max(iv[0], iv[1])
                    if (r > l) raw.add(SelectionHighlightRect(l, line.y, r, line.bottom))
                }
            }
        }
        if (raw.isEmpty()) return raw
        // 同列（left/right 相同）的连续选中行合并成一个高矩形，避免相邻矩形边缘抗锯齿出现细缝。
        val merged = ArrayList<SelectionHighlightRect>()
        for (r in raw) {
            val last = merged.lastOrNull()
            if (last != null &&
                kotlin.math.abs(last.left - r.left) <= 0.01f &&
                kotlin.math.abs(last.right - r.right) <= 0.01f &&
                r.top <= last.bottom + 0.01f &&
                r.bottom >= last.top - 0.01f
            ) {
                merged[merged.size - 1] = SelectionHighlightRect(
                    last.left, min(last.top, r.top), last.right, max(last.bottom, r.bottom)
                )
            } else {
                merged.add(r)
            }
        }
        return merged
    }
}
