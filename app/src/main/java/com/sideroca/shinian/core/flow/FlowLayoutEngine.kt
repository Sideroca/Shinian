package com.sideroca.shinian.core.flow

import com.sideroca.shinian.core.layout.TextMeasurer
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.TextBlock
import com.sideroca.shinian.core.model.TextStyle
import com.sideroca.shinian.core.model.Article
import kotlin.math.abs

data class FlowGlyphBox(
    val x: Float, val width: Float, val from: Int, val to: Int, val runIndex: Int, val regionId: String
)
data class FlowLine(
    val y: Float,
    val height: Float,
    val runs: List<FlowLineRun>,
    val glyphs: List<FlowGlyphBox>,
    val blockId: BlockId?,
    val startOffset: Int,
    val endOffset: Int,
    val regionId: String,
    val order: Int
)
data class FlowCaret(
    val regionId: String,
    val order: Int,
    val runIndex: Int,
    val blockId: BlockId?,
    val offset: Int,
    val x: Float,
    val top: Float,
    val bottom: Float
)
data class FlowLayoutResult(val lines: List<FlowLine>, val carets: List<FlowCaret>)

/**
 * 新手画区域排版内核（纯 JVM、无媒体障碍）：
 * - 顺序/链接由 FlowGraph 决定；
 * - 一个区域一行可按 spansAt(y) 拆成多个 run（LineRun/runIndex），区域内从左到右；
 * - 一块区域写不下按序列进入下一块区域；媒体不参与任何文字重排。
 */
object FlowLayoutEngine {
    fun layoutSequence(
        sequence: List<FlowRegion>,
        fragments: List<Pair<BlockId, IntRange>>,
        article: Article,
        contentWidth: Float,
        measurer: TextMeasurer,
        baseFontPx: Float = 10f,
        lineHeight: Float = 13f
    ): FlowLayoutResult {
        val lines = ArrayList<FlowLine>()
        val carets = ArrayList<FlowCaret>()
        if (sequence.isEmpty() || fragments.isEmpty()) return FlowLayoutResult(lines, carets)
        val segs = fragments.map { FlowTextFragment(it.first, it.second.first, it.second.last) }.toMutableList()
        var fi = 0
        var off = segs.firstOrNull()?.start ?: 0
        val scaleOf: (FlowRegion) -> Float = { r -> contentWidth / r.referenceWidth.coerceAtLeast(1f) }

        for (region in sequence) {
            if (fi >= segs.size) break
            val b = region.bounds ?: continue
            val sx = scaleOf(region)
            var y = b.top
            var guard = 0
            while (fi < segs.size && y < b.bottom + 0.01f && guard++ < 100_000) {
                val sampleY = y + lineHeight * 0.5f
                var spans = FlowRegionGeometry.spansAt(region, sampleY, sx)
                if (spans.isEmpty()) { y += lineHeight; continue }
                val runs = ArrayList<FlowLineRun>()
                val glyphs = ArrayList<FlowGlyphBox>()
                var lineStartOff = off
                var runIndex = 0
                var lineBlock: BlockId? = null
                for (span in spans) {
                    if (fi >= segs.size) break
                    var x = span.x0
                    while (fi < segs.size) {
                        val seg = segs[fi]
                        val block = article.blocks[seg.blockId] as? TextBlock
                        if (block == null) { fi++; off = segs.getOrNull(fi)?.start ?: 0; continue }
                        if (off < seg.start) off = seg.start
                        if (off >= seg.end) { fi++; off = segs.getOrNull(fi)?.start ?: 0; continue }
                        if (lineBlock == null) lineBlock = block.id
                        val ch = block.text[off]
                        if (ch == '\n') {
                            off++
                            if (off >= seg.end) { fi++; off = segs.getOrNull(fi)?.start ?: 0 }
                            // 换行结束本行
                            break
                        }
                        val style = TextStyle()
                        val m = measurer.measure(ch.code, baseFontPx, style)
                        if (x + m.width > span.x1 + 0.01f) {
                            if (x > span.x0 + 0.01f) break
                        }
                        if (runs.none { it.regionId == region.id && it.runIndex == runIndex && it.y == y }) {
                            // 占位：run 在字符加入后补，避免空 run
                        }
                        // 追加 glyph；每段区间一个 run
                        val curRun = runs.lastOrNull()?.takeIf { it.runIndex == runIndex }
                        if (curRun == null) {
                            runs.add(FlowLineRun(region.id, region.order, runIndex, span.x0, span.x1, y, lineHeight))
                        }
                        glyphs.add(FlowGlyphBox(x, m.width, off, off + 1, runIndex, region.id))
                        x += m.width
                        off++
                        if (off >= seg.end) { fi++; off = segs.getOrNull(fi)?.start ?: 0; }
                        // 若本 span 还有空间继续；满了则进下一个 span
                        if (x + (if (fi < segs.size) 1f else 0f) > span.x1 + 0.01f) break
                    }
                    runIndex++
                    if (fi < segs.size && off == segs[fi].start && blockEndedLine(segs, fi, article, off)) break
                }
                val lineEndOff = if (fi < segs.size) off else (fragments.lastOrNull()?.second?.last ?: off)
                val line = FlowLine(y, lineHeight, runs.filter { it.regionId == region.id }, glyphs, lineBlock, lineStartOff, lineEndOff, region.id, region.order)
                lines.add(line)
                carets.addAll(buildCarets(line, lineBlock))
                y += lineHeight
                if (fi < segs.size && off == segs[fi].start && lineBlock != null) {
                    // 若当前行在换行符处结束，已消费 \n，继续下一行
                }
            }
        }
        return FlowLayoutResult(lines, carets)
    }

    private fun blockEndedLine(segs: List<FlowTextFragment>, fi: Int, article: Article, off: Int): Boolean {
        val seg = segs.getOrNull(fi) ?: return true
        val b = article.blocks[seg.blockId] as? TextBlock ?: return true
        return off >= seg.end || (off in b.text.indices && b.text[off] == '\n')
    }

    private fun buildCarets(line: FlowLine, block: BlockId?): List<FlowCaret> {
        val out = ArrayList<FlowCaret>()
        if (line.runs.isEmpty()) {
            out.add(FlowCaret(line.regionId, line.order, 0, block, line.startOffset, 0f, line.y, line.y + line.height))
            return out
        }
        for (r in line.runs) {
            val gs = line.glyphs.filter { it.runIndex == r.runIndex }
            val x0 = gs.firstOrNull()?.x ?: r.x0
            val x1 = gs.lastOrNull()?.let { it.x + it.width } ?: r.x1
            val startOff = gs.firstOrNull()?.from ?: line.startOffset
            val endOff = gs.lastOrNull()?.to ?: line.endOffset
            out.add(FlowCaret(line.regionId, line.order, r.runIndex, block, startOff, x0, line.y, line.y + line.height))
            out.add(FlowCaret(line.regionId, line.order, r.runIndex, block, endOff, x1, line.y, line.y + line.height))
        }
        return out
    }

    data class FlowTextFragment(val blockId: BlockId, val start: Int, val end: Int)
}
