package com.sideroca.shinian.core.flow

import com.sideroca.shinian.core.layout.CaretAffinity
import com.sideroca.shinian.core.layout.GlyphBox
import com.sideroca.shinian.core.layout.LayoutMode
import com.sideroca.shinian.core.layout.StreamLayoutConfig
import com.sideroca.shinian.core.layout.StreamLineShaper
import com.sideroca.shinian.core.layout.TextFragment
import com.sideroca.shinian.core.layout.TextMeasurer
import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.TextBlock
import kotlin.math.max

/** 完整字形盒：直接复用 StreamLineShaper 输出，保留样式/字号/上下偏移/立体旋转/回挂/行内对象。 */
data class FlowGlyphBox(
    val blockId: BlockId,
    val from: Int, val to: Int,
    val x: Float, val width: Float,
    val ascent: Float, val descent: Float,
    val runIndex: Int, val regionId: String,
    val inlineObjectId: BlockId? = null,
    val baselineShiftY: Float = 0f,
    val pitchDeg: Float = 0f,
    val rotationDeg: Float = 0f,
    val hang: Boolean = false
)

data class FlowLineRun(
    val regionId: String,
    val order: Int,
    val runIndex: Int,
    val x0: Float,
    val x1: Float,
    val y: Float,
    val height: Float,
    val blockId: BlockId? = null,
    val startOffset: Int = 0,
    val endOffset: Int = 0,
    val glyphs: List<FlowGlyphBox> = emptyList()
)

data class FlowLine(
    val y: Float,
    val height: Float,
    val runs: List<FlowLineRun>,
    val glyphs: List<FlowGlyphBox>,
    /** 兼容字段：整行若跨块，以首/末 run 为准；多块请读 runs。 */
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
    val bottom: Float,
    val affinity: CaretAffinity = CaretAffinity.DOWNSTREAM
)

data class FlowLayoutResult(val lines: List<FlowLine>, val carets: List<FlowCaret>)

/**
 * 新手画区域排版内核（纯 JVM、无媒体障碍）：
 * - 只决定“本行用哪些区域/哪些 span/run 边界”；字形测量、字体样式、标点禁则/回挂、
 *   字距/偏移/立体旋转、行内对象全部复用现有 StreamLineShaper + TextMeasurer + TextStyleOps；
 * - runIndex/regionId 是排版派生值，不落盘、不作为字符归属真相；
 * - 媒体不参与任何文字重排。
 */
object FlowLayoutEngine {
    data class Options(
        val contentWidth: Float,
        val baseFontPx: Float = 10f,
        val lineSpacingMultiplier: Float = 1f,
        val lineSpacingExtra: Float = 0f,
        val defaultLineHeight: Float = 13f
    )

    private data class Piece(val blockId: BlockId, val start: Int, val end: Int, val newlineAfter: Boolean)

    fun layoutSequence(
        sequence: List<FlowRegion>,
        fragments: List<Pair<BlockId, IntRange>>,
        article: Article,
        contentWidth: Float,
        measurer: TextMeasurer,
        baseFontPx: Float = 10f,
        lineHeight: Float = 13f
    ): FlowLayoutResult = layoutSequence(
        sequence, fragments, article,
        Options(contentWidth = contentWidth, baseFontPx = baseFontPx, defaultLineHeight = lineHeight), measurer
    )

    fun layoutSequence(
        sequence: List<FlowRegion>,
        fragments: List<Pair<BlockId, IntRange>>,
        article: Article,
        options: Options,
        measurer: TextMeasurer
    ): FlowLayoutResult {
        val lines = ArrayList<FlowLine>()
        val carets = ArrayList<FlowCaret>()
        if (sequence.isEmpty() || fragments.isEmpty()) return FlowLayoutResult(lines, carets)
        val cfg = StreamLayoutConfig(
            contentWidth = options.contentWidth,
            baseFontPx = options.baseFontPx,
            lineSpacingMultiplier = options.lineSpacingMultiplier,
            lineSpacingExtra = options.lineSpacingExtra,
            textMediaGapPx = 0f,
            minTextWidth = 1f,
            layoutMode = LayoutMode.POLYGON_V2,
            simpleFlow = true
        )
        val shaper = StreamLineShaper(cfg, measurer)
        val pieces = ArrayList<Piece>()
        for ((bid, range) in fragments) {
            val block = article.blocks[bid] as? TextBlock ?: continue
            val s = range.first.coerceIn(0, block.text.length)
            val e = (range.last + 1).coerceIn(s, block.text.length)
            var p = s
            while (p <= e) {
                var nl = p
                while (nl < e && block.text[nl] != '\n') nl++
                pieces.add(Piece(bid, p, nl, nl < e))
                if (nl >= e) break
                p = nl + 1
            }
        }
        if (pieces.isEmpty()) return FlowLayoutResult(lines, carets)

        var pi = 0
        var off = pieces[0].start
        for (region in sequence) {
            if (pi >= pieces.size) break
            val b = region.bounds ?: continue
            val sx = options.contentWidth / region.referenceWidth.coerceAtLeast(1f)
            var y = b.top
            var guard = 0
            while (pi < pieces.size && y < b.bottom + 0.01f && guard++ < 100_000) {
                val piece = pieces[pi]
                val block = article.blocks[piece.blockId] as? TextBlock
                if (block == null) { pi++; off = pieces.getOrNull(pi)?.start ?: 0; continue }
                val sampleY = y + options.defaultLineHeight * 0.5f
                val spans = FlowRegionGeometry.spansAt(region, sampleY, sx)
                if (spans.isEmpty()) { y += options.defaultLineHeight; continue }
                if (off == piece.end) {
                    // 空段落或已写完当前段落（换行）
                    lines.add(FlowLine(y, options.defaultLineHeight, emptyList(), emptyList(), piece.blockId, piece.start, piece.end, region.id, region.order))
                    carets.add(FlowCaret(region.id, region.order, 0, piece.blockId, piece.end, spans.first().x0, y, y + options.defaultLineHeight))
                    y += options.defaultLineHeight
                    pi++
                    off = pieces.getOrNull(pi)?.start ?: 0
                    continue
                }
                val runs = ArrayList<FlowLineRun>()
                val glyphsAll = ArrayList<FlowGlyphBox>()
                var runIndex = 0
                var lineAscent = Float.MAX_VALUE
                var lineDescent = -Float.MAX_VALUE
                var lineStartOff = off
                var lineBlock: BlockId? = piece.blockId
                var newlineHit = false
                for (span in spans) {
                    if (pi >= pieces.size) break
                    val cur = pieces[pi]
                    if (cur.blockId != piece.blockId || off >= cur.end) break
                    val res = shaper.shapeLine(
                        block, TextFragment(cur.blockId, off, cur.end), off,
                        span.x0, span.x1,
                        contentRightEdge = span.x1 >= options.contentWidth - 0.5f
                    )
                    if (res.glyphs.isNotEmpty()) {
                        val rgs = res.glyphs.map { g ->
                            FlowGlyphBox(
                                blockId = g.blockId, from = g.from, to = g.to, x = g.x, width = g.width,
                                ascent = g.ascent, descent = g.descent, runIndex = runIndex, regionId = region.id,
                                inlineObjectId = g.inlineObjectId, baselineShiftY = g.baselineShiftY,
                                pitchDeg = g.pitchDeg, rotationDeg = g.rotationDeg, hang = g.hang
                            )
                        }
                        runs.add(FlowLineRun(region.id, region.order, runIndex, span.x0, span.x1, y, options.defaultLineHeight,
                            blockId = cur.blockId, startOffset = off, endOffset = res.off, glyphs = rgs))
                        glyphsAll.addAll(rgs)
                        lineAscent = minOf(lineAscent, res.ascent)
                        lineDescent = maxOf(lineDescent, res.descent)
                        off = res.off
                        runIndex++
                    }
                    if (off >= cur.end) {
                        if (cur.newlineAfter) {
                            newlineHit = true
                            pi++
                            off = pieces.getOrNull(pi)?.start ?: 0
                        } else {
                            pi++
                            off = pieces.getOrNull(pi)?.start ?: 0
                        }
                        break
                    }
                }
                val lh = if (runs.isEmpty()) options.defaultLineHeight else
                    max(options.defaultLineHeight, (lineDescent - lineAscent) * options.lineSpacingMultiplier + options.lineSpacingExtra)
                val line = FlowLine(y, lh, runs, glyphsAll, lineBlock, lineStartOff, runs.lastOrNull()?.endOffset ?: lineStartOff, region.id, region.order)
                lines.add(line)
                carets.addAll(buildCarets(line))
                y += lh
                if (newlineHit) continue
                // 如果这一行没消费任何字（所有 span 都放不下一个字符），强制推进一个码点防止死循环
                if (runs.isEmpty() && off == lineStartOff) {
                    off++
                    if (off >= piece.end) { pi++; off = pieces.getOrNull(pi)?.start ?: 0 }
                }
            }
        }
        return FlowLayoutResult(lines, carets)
    }

    private fun buildCarets(line: FlowLine): List<FlowCaret> {
        val out = ArrayList<FlowCaret>()
        if (line.runs.isEmpty()) {
            out.add(FlowCaret(line.regionId, line.order, 0, line.blockId, line.startOffset, 0f, line.y, line.y + line.height))
            return out
        }
        for (r in line.runs) {
            val gs = r.glyphs
            val x0 = gs.firstOrNull()?.x ?: r.x0
            val x1 = gs.lastOrNull()?.let { it.x + it.width } ?: r.x1
            out.add(FlowCaret(line.regionId, line.order, r.runIndex, r.blockId, r.startOffset, x0, line.y, line.y + line.height, CaretAffinity.UPSTREAM))
            out.add(FlowCaret(line.regionId, line.order, r.runIndex, r.blockId, r.endOffset, x1, line.y, line.y + line.height, CaretAffinity.DOWNSTREAM))
        }
        return out
    }
}

/**
 * run 归属硬规则（用于后续光标/IME 编辑）：
 * 1) 在 run N 开头输入新字符，永远留在 run N，绝不因左边 run 还有空位回流；
 * 2) 在 run N 开头退格，删除线性文本里的前一个码点（若属于 run N-1，则删 run N-1 末尾），不跨媒体乱跳；
 * 3) runIndex 只作排版派生提示，编辑后必须重排重算，不持久化。
 */
object FlowEditRules {
    fun insertedRunIndex(anchorRunIndex: Int, earlierRunHasRoom: Boolean): Int = anchorRunIndex
    fun backspaceDeletesPreviousLinearChar(runIndex: Int): Boolean = true
    fun recomputeRunIndexAfterEdit(staleRunIndex: Int, geometryChanged: Boolean): Boolean = geometryChanged || staleRunIndex < 0
}
