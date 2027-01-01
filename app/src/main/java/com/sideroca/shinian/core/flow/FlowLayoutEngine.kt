package com.sideroca.shinian.core.flow

import com.sideroca.shinian.core.layout.CaretAffinity
import com.sideroca.shinian.core.layout.LayoutMode
import com.sideroca.shinian.core.layout.StreamLayoutConfig
import com.sideroca.shinian.core.layout.StreamLineShaper
import com.sideroca.shinian.core.layout.TextFragment
import com.sideroca.shinian.core.layout.TextMeasurer
import com.sideroca.shinian.core.layout.XSpan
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
    val hang: Boolean = false,
    /** 页面坐标包围盒（任意流向/ribbon 供渲染/命中；默认横排时与 x/width + 行 y 一致）。 */
    val pageX: Float = x,
    val pageY: Float = 0f,
    val pageWidth: Float = width,
    val pageHeight: Float = (descent - ascent).coerceAtLeast(0.01f)
) {
    val pageCenterX: Float get() = pageX + pageWidth / 2f
    val pageCenterY: Float get() = pageY + pageHeight / 2f
}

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
    val glyphs: List<FlowGlyphBox> = emptyList(),
    val lineIndex: Int = 0,
    val pageStartX: Float = x0,
    val pageStartY: Float = y,
    val pageEndX: Float = x1,
    val pageEndY: Float = y,
    val directionDeg: Float = 0f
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
    val order: Int,
    val lineIndex: Int = 0,
    /** 空行/空区域光标兜底 x（使用该行第一个可用 span 的 x0，而不是页面 0）。 */
    val fallbackX: Float = 0f,
    val fallbackRight: Float = fallbackX,
    /** 页面坐标主线起止点/方向（默认横排时 start=(fallbackX,y)、end=(fallbackRight,y)）。 */
    val pageStartX: Float = fallbackX,
    val pageStartY: Float = y,
    val pageEndX: Float = fallbackRight,
    val pageEndY: Float = y,
    val directionDeg: Float = 0f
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
    val affinity: CaretAffinity = CaretAffinity.DOWNSTREAM,
    val lineIndex: Int = 0,
    /** 页面坐标插入点（任意流向供虚拟光标/渲染/命中用）。 */
    val pageX: Float = x,
    val pageY: Float = top,
    val pageBottom: Float = bottom,
    val pageAngleDeg: Float = 0f
)

data class FlowTextFragment(
    val blockId: BlockId, val start: Int, val end: Int,
    /** 该片段后是否原本有换行（pending 交给下一区域时必须保留段落结构）。 */
    val newlineAfter: Boolean = false
)

/** AUTO_GROW 延长段：原区域底边之下继续复制尾行 span 到 extendedBottom，供命中/光标/UI 使用。 */
data class FlowRegionExtension(
    val regionId: String,
    val originalBottom: Float,
    val extendedBottom: Float,
    val tailSpans: List<XSpan>
)

/** pending：区域写不下/全部 span 太窄时未排出的文字（不跳过任何非换行字符）；overflow=true 表示需要扩展区域或接下一区域。 */
data class FlowLayoutResult(
    val lines: List<FlowLine>,
    val carets: List<FlowCaret>,
    val pending: List<FlowTextFragment> = emptyList(),
    val overflow: Boolean = false,
    /** AUTO_GROW 策略下最后区域实际向下延长到的底部；null=未延长。 */
    val autoExtendedBottom: Float? = null,
    val extensions: Map<String, FlowRegionExtension> = emptyMap(),
    val anchorErrors: List<String> = emptyList(),
    /** 每个 region 当前有效锚点行网格（与 FlowAnchorPlan.plan/validate 同一 lineHeight 规则）。 */
    val regionGrids: Map<String, FlowRegionLineGrid> = emptyMap(),
    /** 每个 region 的流向空间适配（默认横排 identity；非 identity 用于页面↔flow 坐标换算）。 */
    val regionFrames: Map<String, FlowFrameSpace> = emptyMap()
) {
    /** 含 AUTO_GROW 延长段的有效横向 spans（页内命中/光标/IME 用）。 */
    fun spansAt(region: FlowRegion, y: Float, contentWidth: Float): List<XSpan> {
        val sx = contentWidth / region.referenceWidth.coerceAtLeast(1f)
        val ext = extensions[region.id]
        if (ext != null && y > ext.originalBottom + 0.01f && y <= ext.extendedBottom + 0.01f) return ext.tailSpans
        return FlowRegionGeometry.spansAt(region, y, sx)
    }

    /** 含 AUTO_GROW 延长段的点命中→精确字符间光标槽；区域/行外返回 null。支持任意流向坐标反算。 */
    fun hitCaretAt(regionId: String, x: Float, y: Float, contentWidth: Float): FlowCaret? {
        val space = regionFrames[regionId]
        val q = if (space != null && !space.isIdentity) space.pageToFlow(x, y) ?: return null else FlowPoint(x, y)
        val qx = q.x
        val qy = q.y
        fun out(fc: FlowCaret): FlowCaret = space?.mapCaret(fc) ?: fc
        val yCandidates = lines.filter { it.regionId == regionId && qy >= it.y - 0.5f && qy <= it.y + it.height + 0.5f }
        if (yCandidates.isEmpty()) return null
        // 同一 region 同一行 y 可能有多个锚点 chunk（不同 x 区间）：优先选 x 真正落在 run/空行 span 内的那条线。
        fun containsX(ln: FlowLine): Boolean =
            if (ln.runs.isNotEmpty()) ln.runs.any { qx >= minOf(it.x0, it.glyphs.firstOrNull()?.x ?: it.x0) - 0.5f && qx <= maxOf(it.x1, it.glyphs.lastOrNull()?.let { g -> g.x + g.width } ?: it.x1) + 0.5f }
            else qx >= ln.fallbackX - 0.5f && qx <= maxOf(ln.fallbackRight, ln.fallbackX) + 0.5f
        val line = yCandidates.firstOrNull { containsX(it) }
            ?: yCandidates.minByOrNull { kotlin.math.abs(qy - (it.y + it.height / 2f)) } ?: return null
        if (line.runs.isEmpty()) {
            // 空行/空区域只允许在自身 span 横向范围内命中；区域外不能靠 contentWidth 被吸进来
            val lx = line.fallbackX
            val rx = if (line.fallbackRight > lx + 0.01f) line.fallbackRight else lx
            return if (qx >= lx - 0.5f && qx <= rx + 0.5f)
                out(FlowCaret(line.regionId, line.order, 0, line.blockId, line.startOffset, lx, line.y, line.y + line.height, CaretAffinity.DOWNSTREAM, line.lineIndex))
            else null
        }
        // 先确认点击落在本行某个 run 的横向范围（延长段/区域外不得被 nearest 吸过来）
        val hitRun = line.runs.firstOrNull { qx >= it.x0 - 0.5f && qx <= it.x1 + 0.5f } ?: return null
        val gs = hitRun.glyphs
        if (gs.isEmpty()) {
            return out(FlowCaret(line.regionId, line.order, hitRun.runIndex, hitRun.blockId, hitRun.startOffset,
                hitRun.x0, line.y, line.y + line.height, CaretAffinity.DOWNSTREAM, line.lineIndex))
        }
        if (qx <= gs.first().x) {
            return out(FlowCaret(line.regionId, line.order, hitRun.runIndex, hitRun.blockId, gs.first().from,
                gs.first().x, line.y, line.y + line.height, CaretAffinity.UPSTREAM, line.lineIndex))
        }
        for (g in gs) {
            val right = g.x + g.width
            if (qx < g.x) {
                return out(FlowCaret(line.regionId, line.order, hitRun.runIndex, g.blockId, g.from,
                    g.x, line.y, line.y + line.height, CaretAffinity.UPSTREAM, line.lineIndex))
            }
            if (qx <= right + 0.01f) {
                return out(if (qx < g.x + g.width / 2f) {
                    FlowCaret(line.regionId, line.order, hitRun.runIndex, g.blockId, g.from,
                        g.x, line.y, line.y + line.height, CaretAffinity.UPSTREAM, line.lineIndex)
                } else {
                    FlowCaret(line.regionId, line.order, hitRun.runIndex, g.blockId, g.to,
                        right, line.y, line.y + line.height, CaretAffinity.DOWNSTREAM, line.lineIndex)
                })
            }
        }
        val last = gs.last()
        return out(FlowCaret(line.regionId, line.order, hitRun.runIndex, last.blockId, last.to,
            last.x + last.width, line.y, line.y + line.height, CaretAffinity.DOWNSTREAM, line.lineIndex))
    }
}

/**
 * 新手画区域排版内核（纯 JVM、无媒体障碍）：
 * - 只决定“本行用哪些区域/哪些 span/run 边界”；
 * - 字形测量/字体样式/标点禁则与回挂/字距/偏移/立体旋转/行内对象全部复用 StreamLineShaper；
 * - 支持同一行跨块（无换行连续片段）拆成多个 run；
 * - 行高先按当前字符实际字号/字体测出估算高度，用实际高度切区域带，最终 run/line 行高同源；
 * - runIndex/regionId 是排版派生值，不落盘；媒体不参与文字重排。
 */
object FlowLayoutEngine {
    data class Options(
        val contentWidth: Float,
        val baseFontPx: Float = 10f,
        val lineSpacingMultiplier: Float = 1f,
        val lineSpacingExtra: Float = 0f,
        val defaultLineHeight: Float = 13f,
        /**
         * 默认固定区域容量：只按区域真实边界排版，超出的文字视觉截断在区域内并保留在 pending/overflow。
         * 区域容量由 StreamLineShaper/TextMeasurer 的真实字宽/行高/换行/对象与区域宽高动态决定，
         * 不写死字数/格子，字号/字体/行距/区域尺寸变化后自动重算。
         * 设为 true 才启用 AUTO_GROW（最后区域复制尾行 span 向下延长），仅保留给未来显式场景。
         */
        val autoGrowLastRegion: Boolean = false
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

    fun layoutFromPending(
        sequence: List<FlowRegion>,
        fragments: List<FlowTextFragment>,
        article: Article,
        options: Options,
        measurer: TextMeasurer
    ): FlowLayoutResult {
        val res = layoutInternal(sequence, fragments.map { Triple(it.blockId, it.start, it.end) to it.newlineAfter }, article, options, measurer, fromPending = true)
        return res
    }

    fun layoutSequence(
        sequence: List<FlowRegion>,
        fragments: List<Pair<BlockId, IntRange>>,
        article: Article,
        options: Options,
        measurer: TextMeasurer
    ): FlowLayoutResult {
        // 走旧 Pair 入口：按原文换行拆 pieces（保持既有行为）
        return layoutFromRanges(sequence, fragments, article, options, measurer)
    }

    private fun layoutFromRanges(
        sequence: List<FlowRegion>,
        fragments: List<Pair<BlockId, IntRange>>,
        article: Article,
        options: Options,
        measurer: TextMeasurer
    ): FlowLayoutResult = layoutInternal(
        sequence,
        fragments.map { (bid, r) -> Triple(bid, r.first, r.last + 1) to null },
        article, options, measurer, fromPending = false
    )

    private fun layoutInternal(
        sequence: List<FlowRegion>,
        fragments: List<Pair<Triple<BlockId, Int, Int>, Boolean?>>,
        article: Article,
        options: Options,
        measurer: TextMeasurer,
        fromPending: Boolean
    ): FlowLayoutResult {
        val lines = ArrayList<FlowLine>()
        val carets = ArrayList<FlowCaret>()
        val anchorErrors = ArrayList<String>()
        val regionGrids = LinkedHashMap<String, FlowRegionLineGrid>()
        val frameSpaces = LinkedHashMap<String, FlowFrameSpace>()
        for (region in sequence) frameSpaces[region.id] = FlowFrameSpace.of(region, options.contentWidth)
        fun mapIfFramed() {
            if (frameSpaces.values.none { !it.isIdentity }) return
            val ml = ArrayList<FlowLine>(lines.size)
            for (ln in lines) ml.add(frameSpaces[ln.regionId]?.mapLine(ln) ?: ln)
            val mc = ArrayList<FlowCaret>(carets.size)
            for (fc in carets) mc.add(frameSpaces[fc.regionId]?.mapCaret(fc) ?: fc)
            lines.clear(); lines.addAll(ml)
            carets.clear(); carets.addAll(mc)
        }
        fun recordGrid(region: FlowRegion, lh: Float) {
            val b = region.bounds ?: return
            regionGrids[region.id] = FlowRegionLineGrid(region.id, b.top, lh, b.bottom)
        }
        if (sequence.isEmpty()) return FlowLayoutResult(lines, carets)
        if (fragments.isEmpty()) {
            var li = 0
            for (region in sequence) {
                val workRegion = frameSpaces[region.id]?.layoutRegion ?: region
                recordGrid(workRegion, options.defaultLineHeight)
                if (workRegion.anchors.isNotEmpty()) {
                    val plan = FlowAnchorPlan.plan(workRegion, options.contentWidth, options.defaultLineHeight)
                    if (!plan.ok) {
                        anchorErrors.addAll(plan.errors.map { "${region.id}: $it" })
                        val (gl, gc) = ghostLineFor(workRegion, options, li) ?: continue
                        lines.add(gl); carets.add(gc); li++
                        continue
                    }
                    val ch = plan.chunks.firstOrNull { it.claimedByAnchor } ?: plan.chunks.firstOrNull() ?: continue
                    val sp = ch.spans.firstOrNull() ?: continue
                    val line = FlowLine(ch.y, options.defaultLineHeight, emptyList(), emptyList(), null, 0, 0,
                        region.id, region.order, li, sp.x0, sp.x1)
                    lines.add(line)
                    carets.add(FlowCaret(region.id, region.order, 0, null, 0, sp.x0, ch.y, ch.y + options.defaultLineHeight,
                        CaretAffinity.DOWNSTREAM, li))
                    li++; continue
                }
                val (line, caret) = ghostLineFor(workRegion, options, li) ?: continue
                lines.add(line); carets.add(caret); li++
            }
            mapIfFramed()
            return FlowLayoutResult(lines, carets, anchorErrors = anchorErrors, regionGrids = regionGrids, regionFrames = frameSpaces)
        }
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
        val blockIndexCache = com.sideroca.shinian.core.layout.TextBlockIndexCache()
        val shaper = StreamLineShaper(cfg, measurer, blockIndexCache)
        val pieces = buildPieces(article, fragments)
        if (pieces.isEmpty()) return FlowLayoutResult(lines, carets, regionFrames = frameSpaces)
        var pi = 0
        var off = pieces[0].start
        var globalLineIndex = 0
        val extensions = LinkedHashMap<String, FlowRegionExtension>()
        val breaks = article.flowBreaks.map { it.blockId to it.offset }.toHashSet()
        val consumedBreaks = HashSet<Pair<BlockId, Int>>()
        for (region in sequence) {
            val space = frameSpaces[region.id] ?: FlowFrameSpace.of(region, options.contentWidth)
            val workRegion = space.layoutRegion
            val regionMeasurer = space.measurerFor(measurer)
            val regionShaper = if (space.isIdentity) shaper else StreamLineShaper(cfg, regionMeasurer, blockIndexCache)
            if (workRegion.anchors.isNotEmpty()) {
                val planLh = estimateRegionMaxLineHeight(article, pieces, pi, off, options, regionMeasurer, blockIndexCache)
                recordGrid(workRegion, planLh)
                val plan = FlowAnchorPlan.plan(workRegion, options.contentWidth, planLh)
                if (!plan.ok) {
                    anchorErrors.addAll(plan.errors.map { "${region.id}: $it" })
                    // 非法锚点区域不能从页面消失：保留 ghost 轮廓/光标供 UI 标红，文字留 pending/下一区，绝不静默丢区
                    ghostLineFor(workRegion, options, globalLineIndex)?.let { (line, caret) ->
                        lines.add(line); carets.add(caret); globalLineIndex++
                    }
                    continue
                }
                val isLast = region === sequence.lastOrNull()
                val c = layoutAnchoredRegion(
                    workRegion, plan.chunks, pieces, pi, off, article, options, regionMeasurer, blockIndexCache, regionShaper,
                    lines, carets, globalLineIndex, breaks, consumedBreaks, extensions, isLast
                )
                pi = c.pi; off = c.off; globalLineIndex = c.lineIndex
                if (pi >= pieces.size) break
                continue
            }
            if (pi >= pieces.size) break
            val b = workRegion.bounds ?: continue
            recordGrid(workRegion, estimateRegionMaxLineHeight(article, pieces, pi, off, options, regionMeasurer, blockIndexCache))
            val sx = options.contentWidth / workRegion.referenceWidth.coerceAtLeast(1f)
            var y = b.top
            var guard = 0
            var lastSpans: List<XSpan> = emptyList()
            var extendedBottom: Float = b.bottom
            val isLastRegion = region === sequence.lastOrNull()
            while (pi < pieces.size && guard++ < 100_000) {
                val firstPiece = pieces[pi]
                val firstBlock = article.blocks[firstPiece.blockId] as? TextBlock
                if (firstBlock == null) { pi++; off = pieces.getOrNull(pi)?.start ?: 0; continue }
                if (off < firstPiece.start) off = firstPiece.start
                val estH = estimateLineHeight(article, pieces, pi, off, options, regionMeasurer, blockIndexCache)
                val wouldExceed = y + estH > b.bottom + 0.5f
                val sampleY = y + estH * 0.5f
                val normalSpans = FlowRegionGeometry.spansAt(workRegion, minOf(sampleY, b.bottom - 0.01f).coerceAtLeast(b.top), sx)
                    .filter { it.x1 - it.x0 > 0.01f }
                // 区域高度连第一行都放不下时也能用区域自身 span 作为延长种子，AUTO_GROW 不破功
                val growSeed = lastSpans.ifEmpty { normalSpans }
                val allowGrow = wouldExceed && isLastRegion && options.autoGrowLastRegion && growSeed.isNotEmpty()
                if (wouldExceed && !allowGrow) break
                val spans = if (allowGrow) growSeed else normalSpans
                if (spans.isEmpty()) {
                    if (allowGrow) break
                    y += estH; continue
                }
                lastSpans = spans
                var grewThisLine = false
                if (allowGrow) {
                    grewThisLine = true
                    extendedBottom = maxOf(extendedBottom, y + estH)
                    extensions[region.id] = FlowRegionExtension(region.id, b.bottom, extendedBottom, lastSpans)
                }
                // 空段落：生成一个无 run 的空行占位
                if (off >= firstPiece.end) {
                    lines.add(FlowLine(y, estH, emptyList(), emptyList(), firstPiece.blockId, firstPiece.start, firstPiece.end, region.id, region.order, globalLineIndex, spans.first().x0, spans.first().x1))
                    carets.add(FlowCaret(region.id, region.order, 0, firstPiece.blockId, firstPiece.end, spans.first().x0, y, y + estH, CaretAffinity.DOWNSTREAM, globalLineIndex))
                    y += estH
                    pi++
                    off = pieces.getOrNull(pi)?.start ?: 0
                    continue
                }
                                val shaped = shapeSpans(
                    workRegion, spans, y, estH, globalLineIndex,
                    pieces, pi, off, article, options, regionShaper, breaks, consumedBreaks
                )
                pi = shaped.pi; off = shaped.off
                val line = makeLine(workRegion, y, estH, spans, shaped, firstPiece, off, globalLineIndex, options)
                lines.add(line)
                carets.addAll(buildCarets(line))
                globalLineIndex++
                y += line.height
                if (grewThisLine) {
                    extendedBottom = maxOf(extendedBottom, y)
                    extensions[region.id] = FlowRegionExtension(region.id, b.bottom, extendedBottom, lastSpans)
                }
                if (shaped.newlineHit) continue
                if (!shaped.consumed && off == firstPiece.start) {
                    // 所有 span 都放不下一个字符：绝不跳过该字符；结束当前区域，交给下一区域或 pending。
                    break
                }
            }
        }
        // 部分区域没分到文字（或文字已在前面区域耗尽）：仍要补 ghost line/caret，用户才能点进去开始写
        val existingRegionIds = lines.map { it.regionId }.toHashSet()
        var ghostLineIndex = globalLineIndex
        for (region in sequence) {
            if (region.id in existingRegionIds) continue
            val workRegion = frameSpaces[region.id]?.layoutRegion ?: region
            if (region.id !in regionGrids) recordGrid(workRegion, options.defaultLineHeight)
            if (workRegion.anchors.isNotEmpty()) {
                val plan = FlowAnchorPlan.plan(workRegion, options.contentWidth, options.defaultLineHeight)
                if (!plan.ok) {
                    anchorErrors.addAll(plan.errors.map { "${region.id}: $it" })
                    val (gl, gc) = ghostLineFor(workRegion, options, ghostLineIndex) ?: continue
                    lines.add(gl); carets.add(gc); ghostLineIndex++
                    continue
                }
                val ch = plan.chunks.firstOrNull { it.claimedByAnchor } ?: plan.chunks.firstOrNull() ?: continue
                val sp = ch.spans.firstOrNull() ?: continue
                val line = FlowLine(ch.y, options.defaultLineHeight, emptyList(), emptyList(), null, 0, 0,
                    region.id, region.order, ghostLineIndex, sp.x0, sp.x1)
                lines.add(line)
                carets.add(FlowCaret(region.id, region.order, 0, null, 0, sp.x0, ch.y, ch.y + options.defaultLineHeight,
                    CaretAffinity.DOWNSTREAM, ghostLineIndex))
                ghostLineIndex++; continue
            }
            val (line, caret) = ghostLineFor(workRegion, options, ghostLineIndex) ?: continue
            lines.add(line); carets.add(caret); ghostLineIndex++
        }
        // 未排出的文字进入 pending（非换行字符守恒：出现在 glyphs 或 pending 恰好一次）
        val pendingOut = ArrayList<FlowTextFragment>()
        if (pi < pieces.size) {
            val p = pieces[pi]
            val s = off.coerceIn(p.start, p.end)
            if (s < p.end || p.newlineAfter) pendingOut.add(FlowTextFragment(p.blockId, s, p.end, p.newlineAfter))
            for (j in pi + 1 until pieces.size) {
                val q = pieces[j]
                if (q.end > q.start || q.newlineAfter) pendingOut.add(FlowTextFragment(q.blockId, q.start, q.end, q.newlineAfter))
            }
        }
        val lastExt = extensions.values.maxByOrNull { it.extendedBottom }
        mapIfFramed()
        return FlowLayoutResult(
            lines, carets, pendingOut, pendingOut.isNotEmpty(),
            lastExt?.extendedBottom,
            extensions,
            anchorErrors,
            regionGrids = regionGrids,
            regionFrames = frameSpaces
        )
    }

    /** 把 (blockId,start,end[,newlineHint]) 片段按原文换行拆成排版 Piece；layout 与 estimate 共用同一份。 */
    private fun buildPieces(
        article: Article,
        fragments: List<Pair<Triple<BlockId, Int, Int>, Boolean?>>
    ): List<Piece> {
        val pieces = ArrayList<Piece>()
        for ((triple, newlineHint) in fragments) {
            val (bid, sRaw, eRaw) = triple
            val block = article.blocks[bid] as? TextBlock ?: continue
            val s = sRaw.coerceIn(0, block.text.length)
            val e = eRaw.coerceIn(s, block.text.length)
            if (newlineHint != null) {
                // pending 片段已按换行拆好：保留它的 paragraph 边界，不再从文本猜换行
                pieces.add(Piece(bid, s, e, newlineHint && e < block.text.length || (newlineHint && e == block.text.length)))
                continue
            }
            var p = s
            if (s == e) {
                pieces.add(Piece(bid, s, e, false))
                continue
            }
            while (p < e) {
                var nl = p
                while (nl < e && block.text[nl] != '\n') nl++
                pieces.add(Piece(bid, p, nl, nl < e))
                if (nl >= e) break
                p = nl + 1
                if (p >= e) pieces.add(Piece(bid, e, e, false))
            }
        }
        return pieces
    }

    /**
     * 单一锚点行网格估算入口：用与 layoutInternal 完全相同的 piece 拆分/最大行高规则，
     * 估算该 region 的有效行网格（供无现成布局结果的命令/单测使用）。
     */
    fun estimateRegionGrid(
        region: FlowRegion,
        article: Article,
        fragments: List<Pair<BlockId, IntRange>>,
        options: Options,
        measurer: TextMeasurer
    ): FlowRegionLineGrid {
        val wrapped = fragments.map { (bid, r) -> Triple(bid, r.first, r.last + 1) to null }
        val pieces = buildPieces(article, wrapped)
        val indexCache = com.sideroca.shinian.core.layout.TextBlockIndexCache()
        val space = FlowFrameSpace.of(region, options.contentWidth)
        val workRegion = space.layoutRegion
        val workMeasurer = space.measurerFor(measurer)
        val lh = if (pieces.isEmpty()) options.defaultLineHeight else {
            estimateRegionMaxLineHeight(article, pieces, 0, pieces[0].start, options, workMeasurer, indexCache)
        }
        val b = workRegion.bounds
        return FlowRegionLineGrid(region.id, b?.top ?: 0f, lh, b?.bottom ?: 0f)
    }

    /** 空区域 ghost：在区域真实 span 内取可点 x 范围（夹到区域高度内、扫描找最宽 span，不用外接矩形糊弄凹形）。 */
    private fun ghostLineFor(region: FlowRegion, options: Options, lineIndex: Int): Pair<FlowLine, FlowCaret>? {
        val b = region.bounds ?: return null
        if (b.height <= 0.01f || b.width <= 0.01f) return null
        val sx = options.contentWidth / region.referenceWidth.coerceAtLeast(1f)
        var bestSpan: XSpan? = null
        // 先测默认行中心（夹在区域顶底内），再从上到下扫 8 条线找最宽 span
        val sampleYs = ArrayList<Float>()
        sampleYs.add((b.top + options.defaultLineHeight * 0.5f).coerceIn(b.top + 0.001f, (b.bottom - 0.001f).coerceAtLeast(b.top + 0.001f)))
        for (i in 1..8) sampleYs.add(b.top + b.height * i / 9f)
        for (sy in sampleYs) {
            val sp = FlowRegionGeometry.spansAt(region, sy, sx).maxByOrNull { it.x1 - it.x0 } ?: continue
            if (bestSpan == null || (sp.x1 - sp.x0) > (bestSpan.x1 - bestSpan.x0)) bestSpan = sp
        }
        val sp = bestSpan ?: return null
        val lx = sp.x0; val rx = sp.x1
        // 固定区域：ghost 行高也夹在区域高度内，绝不画出区域边界。
        val lh = minOf(options.defaultLineHeight, b.height).coerceAtLeast(1f)
        val line = FlowLine(b.top, lh, emptyList(), emptyList(), null, 0, 0,
            region.id, region.order, lineIndex, lx, rx)
        val caret = FlowCaret(region.id, region.order, 0, null, 0, lx, b.top, b.top + lh,
            CaretAffinity.DOWNSTREAM, lineIndex)
        return line to caret
    }

    private data class SpanShapeResult(
        val runs: List<FlowLineRun>,
        val glyphs: List<FlowGlyphBox>,
        val pi: Int,
        val off: Int,
        val consumed: Boolean,
        val newlineHit: Boolean,
        val lineAscent: Float,
        val lineDescent: Float
    )

    /** 普通/锚点共用的逐 span 排字：FlowBreak、跨块、多 span、标点/样式全走这一份，禁止两套排版逻辑。 */
    private fun shapeSpans(
        region: FlowRegion,
        spans: List<XSpan>,
        y: Float,
        lineHeight: Float,
        lineIndex: Int,
        pieces: List<Piece>,
        startPi: Int,
        startOff: Int,
        article: Article,
        options: Options,
        shaper: StreamLineShaper,
        breaks: Set<Pair<BlockId, Int>>,
        consumedBreaks: MutableSet<Pair<BlockId, Int>>
    ): SpanShapeResult {
        var pi = startPi
        var off = startOff
        val runsRaw = ArrayList<FlowLineRun>()
        val glyphsAll = ArrayList<FlowGlyphBox>()
        var runIndex = 0
        var lineAscent = Float.MAX_VALUE
        var lineDescent = -Float.MAX_VALUE
        var newlineHit = false
        var consumed = false
        for ((spanIdx, span) in spans.withIndex()) {
            if (pi >= pieces.size || newlineHit) break
            val hasNextSpan = spanIdx < spans.lastIndex
            var curLeft = span.x0
            var spanStarted = false
            while (pi < pieces.size && !newlineHit) {
                val piece = pieces[pi]
                val block = article.blocks[piece.blockId] as? TextBlock
                if (block == null) { pi++; off = pieces.getOrNull(pi)?.start ?: 0; continue }
                if (off < piece.start) off = piece.start
                // 显式跳段断点：本 span 已出过字 → 跳到下一个 span；新 span 开头则消费断点后允许落字。
                val bp = piece.blockId to off
                if (breaks.contains(bp) && !consumedBreaks.contains(bp) && off < piece.end) {
                    consumedBreaks.add(bp)
                    // 只有本行后面还有另一个 span 时才跳段；区域改单 span 后旧断点不应强制换行。
                    if (hasNextSpan && spanStarted && runsRaw.isNotEmpty()) break
                }
                // 无下一个 span 时不把断点传给 shaper，旧断点被忽略（不产生幽灵空行/多 run）
                val stopBefore = if (!hasNextSpan) null else breaks.asSequence()
                    .filter { it.first == piece.blockId && it.second >= off && it.second < piece.end }
                    .map { it.second }.minOrNull()
                if (off >= piece.end) {
                    if (piece.newlineAfter) {
                        newlineHit = true; pi++; off = pieces.getOrNull(pi)?.start ?: 0; break
                    } else {
                        pi++; off = pieces.getOrNull(pi)?.start ?: 0; continue
                    }
                }
                val res = shaper.shapeLine(
                    block, TextFragment(piece.blockId, off, piece.end), off,
                    curLeft, span.x1,
                    contentRightEdge = span.x1 >= options.contentWidth - 0.5f,
                    stopBeforeOffset = stopBefore
                )
                val firstG = res.glyphs.firstOrNull()
                if (firstG != null && !spanStarted && firstG.width > (span.x1 - span.x0) + 0.5f) {
                    // shaper 病态兜底会硬塞一个超宽字：区域 span 放不下时不能吞掉它，留给 pending/下一区域
                    break
                }
                if (res.glyphs.isNotEmpty()) {
                    val rgs = res.glyphs.map { g ->
                        FlowGlyphBox(
                            blockId = g.blockId, from = g.from, to = g.to, x = g.x, width = g.width,
                            ascent = g.ascent, descent = g.descent, runIndex = runIndex, regionId = region.id,
                            inlineObjectId = g.inlineObjectId, baselineShiftY = g.baselineShiftY,
                            pitchDeg = g.pitchDeg, rotationDeg = g.rotationDeg, hang = g.hang
                        )
                    }
                    val gEnd = rgs.maxOfOrNull { it.x + it.width } ?: curLeft
                    runsRaw.add(FlowLineRun(
                        region.id, region.order, runIndex, curLeft, span.x1, y, lineHeight,
                        blockId = piece.blockId, startOffset = off, endOffset = res.off, glyphs = rgs,
                        lineIndex = lineIndex
                    ))
                    glyphsAll.addAll(rgs)
                    lineAscent = minOf(lineAscent, res.ascent)
                    lineDescent = maxOf(lineDescent, res.descent)
                    consumed = true
                    off = res.off
                    curLeft = maxOf(curLeft, gEnd)
                    spanStarted = true
                    runIndex++
                }
                if (off >= piece.end) {
                    if (piece.newlineAfter) {
                        newlineHit = true; pi++; off = pieces.getOrNull(pi)?.start ?: 0; break
                    } else {
                        pi++; off = pieces.getOrNull(pi)?.start ?: 0
                        // 同一行跨块：继续用当前 span 的剩余宽度给下一块
                        if (curLeft >= span.x1 - 0.01f) break
                        continue
                    }
                }
                // 本 span 放不下下一个字符：交给本行下一个 span（runIndex 增加）
                break
            }
        }
        return SpanShapeResult(runsRaw, glyphsAll, pi, off, consumed, newlineHit, lineAscent, lineDescent)
    }

    private fun makeLine(
        region: FlowRegion, y: Float, minHeight: Float, spans: List<XSpan>,
        shaped: SpanShapeResult, firstPiece: Piece?, offAfter: Int, lineIndex: Int,
        options: Options
    ): FlowLine {
        val lh = if (shaped.runs.isEmpty()) minHeight else max(
            minHeight,
            (shaped.lineDescent - shaped.lineAscent) * options.lineSpacingMultiplier + options.lineSpacingExtra
        )
        val runs = shaped.runs.map { it.copy(height = lh) }
        return FlowLine(
            y, lh, runs, shaped.glyphs,
            runs.firstOrNull()?.blockId ?: firstPiece?.blockId,
            runs.firstOrNull()?.startOffset ?: offAfter,
            runs.lastOrNull()?.endOffset ?: offAfter,
            region.id, region.order, lineIndex,
            spans.first().x0, spans.first().x1
        )
    }

    private data class AnchorCursor(val pi: Int, val off: Int, val lineIndex: Int)

    /** 有锚点区域：严格按 FlowAnchorPlan chunks（锚点优先 + 未认领自然流尾部）+ 共享 shapeSpans；接 FlowBreak/AUTO_GROW/实际行高。 */
    private fun layoutAnchoredRegion(
        region: FlowRegion, chunks: List<FlowChunk>,
        pieces: List<Piece>, startPi: Int, startOff: Int, article: Article,
        options: Options, measurer: TextMeasurer,
        indexCache: com.sideroca.shinian.core.layout.TextBlockIndexCache, shaper: StreamLineShaper,
        lines: MutableList<FlowLine>, carets: MutableList<FlowCaret>, startLineIndex: Int,
        breaks: Set<Pair<BlockId, Int>>, consumedBreaks: MutableSet<Pair<BlockId, Int>>,
        extensions: MutableMap<String, FlowRegionExtension>, isLastRegion: Boolean
    ): AnchorCursor {
        var pi = startPi
        var off = startOff
        var li = startLineIndex
        var lastUsedSpans: List<XSpan> = emptyList()
        var lastLineBottom = region.bounds?.bottom ?: 0f
        for (chunk in chunks) {
            if (pi >= pieces.size) break
            val spans = chunk.spans.filter { it.x1 - it.x0 > 0.01f }
            if (spans.isEmpty()) continue
            lastUsedSpans = spans
            val firstPiece = pieces[pi]
            val firstBlock = article.blocks[firstPiece.blockId] as? TextBlock
            if (firstBlock == null) {
                pi++; off = pieces.getOrNull(pi)?.start ?: 0
                continue
            }
            if (off < firstPiece.start) off = firstPiece.start
            if (off >= firstPiece.end) {
                // 空段落：生成无 run 空行占位，保持段落结构
                lines.add(FlowLine(chunk.y, chunk.lineHeight, emptyList(), emptyList(),
                    firstPiece.blockId, firstPiece.start, firstPiece.end, region.id, region.order, li,
                    spans.first().x0, spans.first().x1))
                carets.add(FlowCaret(region.id, region.order, 0, firstPiece.blockId, firstPiece.end,
                    spans.first().x0, chunk.y, chunk.y + chunk.lineHeight, CaretAffinity.DOWNSTREAM, li))
                li++
                lastLineBottom = maxOf(lastLineBottom, chunk.y + chunk.lineHeight)
                pi++; off = pieces.getOrNull(pi)?.start ?: 0
                continue
            }
            val shaped = shapeSpans(
                region, spans, chunk.y, chunk.lineHeight, li,
                pieces, pi, off, article, options, shaper, breaks, consumedBreaks
            )
            pi = shaped.pi; off = shaped.off
            val line = makeLine(region, chunk.y, options.defaultLineHeight, spans, shaped, firstPiece, off, li, options)
            lines.add(line)
            carets.addAll(buildCarets(line))
            lastLineBottom = maxOf(lastLineBottom, line.y + line.height)
            li++
        }
        // 锚点区域也遵守 AUTO_GROW：chunks 排完后仍有文字，最后区域向下延长，不把文字变成不可见 pending
        val b = region.bounds
        if (pi < pieces.size && isLastRegion && options.autoGrowLastRegion && lastUsedSpans.isNotEmpty() && b != null) {
            // 延长行复制区域底部整行可用 span（不是最后一个锚点的小区间）；底部取不到才回退最后 chunk spans
            val sx = options.contentWidth / region.referenceWidth.coerceAtLeast(1f)
            val probeY = (b.bottom - minOf(1f, b.height * 0.5f)).coerceAtLeast(b.top)
            val bottomSpans = FlowRegionGeometry.spansAt(region, probeY, sx).filter { it.x1 - it.x0 > 0.01f }
            val extSpans = bottomSpans.ifEmpty { lastUsedSpans }
            var y = maxOf(b.bottom, lastLineBottom)
            var extendedBottom = y
            var guard = 0
            while (pi < pieces.size && guard++ < 100_000) {
                val firstPiece = pieces[pi]
                val block = article.blocks[firstPiece.blockId] as? TextBlock
                if (block == null) {
                    pi++; off = pieces.getOrNull(pi)?.start ?: 0
                    if (pi >= pieces.size) break
                    continue
                }
                if (off < firstPiece.start) off = firstPiece.start
                val estH = estimateLineHeight(article, pieces, pi, off, options, measurer, indexCache)
                if (off >= firstPiece.end) {
                    lines.add(FlowLine(y, estH, emptyList(), emptyList(), firstPiece.blockId,
                        firstPiece.start, firstPiece.end, region.id, region.order, li,
                        extSpans.first().x0, extSpans.first().x1))
                    carets.add(FlowCaret(region.id, region.order, 0, firstPiece.blockId, firstPiece.end,
                        extSpans.first().x0, y, y + estH, CaretAffinity.DOWNSTREAM, li))
                    li++; y += estH; extendedBottom = maxOf(extendedBottom, y)
                    extensions[region.id] = FlowRegionExtension(region.id, b.bottom, extendedBottom, extSpans)
                    pi++; off = pieces.getOrNull(pi)?.start ?: 0
                    continue
                }
                val shaped = shapeSpans(region, extSpans, y, estH, li, pieces, pi, off, article, options, shaper, breaks, consumedBreaks)
                val beforePi = pi; val beforeOff = off
                pi = shaped.pi; off = shaped.off
                val line = makeLine(region, y, estH, extSpans, shaped, firstPiece, off, li, options)
                lines.add(line)
                carets.addAll(buildCarets(line))
                li++
                y += line.height
                extendedBottom = maxOf(extendedBottom, y)
                extensions[region.id] = FlowRegionExtension(region.id, b.bottom, extendedBottom, extSpans)
                if (!shaped.consumed && pi == beforePi && off == beforeOff) break
            }
        }
        return AnchorCursor(pi, off, li)
    }

    /**
     * 行高采样不能只看行首字符：同一行后续大字/混排会让实际行高变大，
     * 区域带如果按小字高度采样会把字排进/排错斜边。这里扫当前行可能会遇到的连续片段
     * （直到换行/连续块结束，最多 256 码点），取最大字号上下界。
     */
    private fun estimateLineHeight(
        article: Article, pieces: List<Piece>, startPi: Int, startOff: Int,
        options: Options, measurer: TextMeasurer,
        indexCache: com.sideroca.shinian.core.layout.TextBlockIndexCache
    ): Float {
        var maxH = options.defaultLineHeight
        var count = 0
        var i = startPi
        var off = startOff
        while (i < pieces.size && count < 256) {
            val piece = pieces[i]
            val block = article.blocks[piece.blockId] as? TextBlock ?: break
            val blockIndex = indexCache.indexOf(block)
            var p = off.coerceAtLeast(piece.start)
            while (p < piece.end && count < 256) {
                val cp = Character.codePointAt(block.text, p)
                val st = blockIndex.styleAt(p)
                val fs = options.baseFontPx * st.fontScale.coerceAtLeast(0.01f)
                val m = measurer.measure(cp, fs, st)
                val h = (m.descent - m.ascent) * options.lineSpacingMultiplier + options.lineSpacingExtra
                if (h > maxH) maxH = h
                p += Character.charCount(cp)
                count++
            }
            if (piece.newlineAfter) break
            i++
            off = pieces.getOrNull(i)?.start ?: 0
        }
        return maxH
    }

    /** 锚点区域网格行高取该区域将排到的所有文字最大行高（不能只按首行估算）。 */
    private fun estimateRegionMaxLineHeight(
        article: Article, pieces: List<Piece>, startPi: Int, startOff: Int,
        options: Options, measurer: TextMeasurer,
        indexCache: com.sideroca.shinian.core.layout.TextBlockIndexCache
    ): Float {
        var maxH = options.defaultLineHeight
        var count = 0
        var i = startPi
        var off = startOff
        while (i < pieces.size && count < 4096) {
            val piece = pieces[i]
            val block = article.blocks[piece.blockId] as? TextBlock ?: break
            val blockIndex = indexCache.indexOf(block)
            var p = off.coerceAtLeast(piece.start)
            while (p < piece.end && count < 4096) {
                val cp = Character.codePointAt(block.text, p)
                val st = blockIndex.styleAt(p)
                val fs = options.baseFontPx * st.fontScale.coerceAtLeast(0.01f)
                val m = measurer.measure(cp, fs, st)
                val h = (m.descent - m.ascent) * options.lineSpacingMultiplier + options.lineSpacingExtra
                if (h > maxH) maxH = h
                p += Character.charCount(cp)
                count++
            }
            i++
            off = pieces.getOrNull(i)?.start ?: 0
        }
        return maxH
    }

    private fun nextCodePointBoundary(block: TextBlock, off: Int): Int {
        if (off >= block.text.length) return off + 1
        val cp = Character.codePointAt(block.text, off)
        return off + Character.charCount(cp)
    }

    private fun buildCarets(line: FlowLine): List<FlowCaret> {
        val out = ArrayList<FlowCaret>()
        if (line.runs.isEmpty()) {
            out.add(FlowCaret(line.regionId, line.order, 0, line.blockId, line.startOffset, line.fallbackX, line.y, line.y + line.height, CaretAffinity.DOWNSTREAM, line.lineIndex))
            return out
        }
        for (r in line.runs) {
            val gs = r.glyphs
            val x0 = gs.firstOrNull()?.x ?: r.x0
            val x1 = gs.lastOrNull()?.let { it.x + it.width } ?: r.x1
            out.add(FlowCaret(line.regionId, line.order, r.runIndex, r.blockId, r.startOffset, x0, line.y, line.y + line.height, CaretAffinity.UPSTREAM, line.lineIndex))
            out.add(FlowCaret(line.regionId, line.order, r.runIndex, r.blockId, r.endOffset, x1, line.y, line.y + line.height, CaretAffinity.DOWNSTREAM, line.lineIndex))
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

    /** 从最新排版结果按 blockId+offset(+偏好 runIndex/affinity) 重算光标槽；不持久化 runIndex。 */
    fun resolveCaret(
        result: FlowLayoutResult,
        blockId: BlockId,
        offset: Int,
        preferredRunIndex: Int? = null,
        affinity: CaretAffinity = CaretAffinity.DOWNSTREAM,
        preferredLineIndex: Int? = null
    ): FlowCaret? {
        var candidates = result.carets.filter { it.blockId == blockId && it.offset == offset }
        if (preferredLineIndex != null) {
            val lineCandidates = candidates.filter { it.lineIndex == preferredLineIndex }
            if (lineCandidates.isNotEmpty()) candidates = lineCandidates
        }
        if (candidates.isNotEmpty()) {
            preferredRunIndex?.let { pr ->
                candidates.firstOrNull { it.runIndex == pr && it.affinity == affinity }?.let { return it }
                candidates.firstOrNull { it.runIndex == pr }?.let { return it }
            }
            return candidates.firstOrNull { it.affinity == affinity } ?: candidates.last()
        }
        // 任意字符间 offset（不在 run 首尾）：直接按对应 run 的 glyph 盒插值出精确槽位
        val exact = ArrayList<FlowCaret>()
        for (line in result.lines) {
            for (run in line.runs) {
                if (run.blockId != blockId || offset < run.startOffset || offset > run.endOffset) continue
                val gs = run.glyphs
                val x: Float = when {
                    gs.isEmpty() -> run.x0
                    offset <= gs.first().from -> gs.first().x
                    else -> {
                        var vx = gs.last().let { it.x + it.width }
                        for (g in gs) {
                            if (offset < g.from) { vx = g.x; break }
                            if (offset <= g.to) {
                                vx = if (offset == g.from) g.x
                                else if (offset >= g.to) g.x + g.width
                                else g.x + g.width * (offset - g.from) / (g.to - g.from).coerceAtLeast(1)
                                break
                            }
                        }
                        vx
                    }
                }
                exact.add(FlowCaret(line.regionId, line.order, run.runIndex, blockId, offset,
                    x, line.y, line.y + line.height, affinity, line.lineIndex))
            }
        }
        if (exact.isEmpty()) return null
        preferredLineIndex?.let { li ->
            val byLine = exact.filter { it.lineIndex == li }
            if (byLine.isNotEmpty()) {
                preferredRunIndex?.let { pr -> byLine.firstOrNull { it.runIndex == pr }?.let { return it } }
                return byLine.first()
            }
        }
        preferredRunIndex?.let { pr -> exact.firstOrNull { it.runIndex == pr }?.let { return it } }
        return exact.first()
    }

    /** 给定行内 run 的线性区间；用于退格/删除边界判断。 */
    fun runAt(result: FlowLayoutResult, regionId: String, lineIndex: Int, runIndex: Int): FlowLineRun? =
        result.lines.asSequence().flatMap { it.runs.asSequence() }
            .firstOrNull { it.regionId == regionId && it.lineIndex == lineIndex && it.runIndex == runIndex }

    /** 输入位置归属：返回必须插入的 run；即使前一个 run 有空余，也不允许回流。 */
    fun runForInsertion(
        result: FlowLayoutResult,
        blockId: BlockId,
        offset: Int,
        preferredRunIndex: Int?,
        preferredLineIndex: Int? = null
    ): Int? {
        val caret = resolveCaret(result, blockId, offset, preferredRunIndex, CaretAffinity.UPSTREAM, preferredLineIndex)
            ?: resolveCaret(result, blockId, offset, preferredRunIndex, CaretAffinity.DOWNSTREAM, preferredLineIndex)
            ?: return null
        return caret.runIndex
    }
}
