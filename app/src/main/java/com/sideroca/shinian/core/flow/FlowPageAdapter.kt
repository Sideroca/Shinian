package com.sideroca.shinian.core.flow

import com.sideroca.shinian.core.layout.CaretAffinity
import com.sideroca.shinian.core.layout.CaretPosition
import com.sideroca.shinian.core.layout.GlyphBox
import com.sideroca.shinian.core.layout.LineBox
import com.sideroca.shinian.core.layout.LayoutMode
import com.sideroca.shinian.core.layout.PageHit
import com.sideroca.shinian.core.layout.PageLayoutResult
import com.sideroca.shinian.core.layout.PageMedia
import com.sideroca.shinian.core.layout.RegionBounds
import com.sideroca.shinian.core.layout.RegionGeometry
import com.sideroca.shinian.core.layout.StreamLayoutConfig
import com.sideroca.shinian.core.layout.StreamLayoutResult
import com.sideroca.shinian.core.layout.TextMeasurer
import com.sideroca.shinian.core.layout.TextRegion
import com.sideroca.shinian.core.layout.XSpan
import com.sideroca.shinian.core.layout.XSpans
import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.MediaGeometry
import com.sideroca.shinian.core.model.StreamId
import com.sideroca.shinian.core.model.TextBlock
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** flow 页的唯一排版结果：page 供旧渲染器/选区/IME 复用，flow 供精确命中/光标/FlowBreak。 */
data class FlowPageLayout(
    val page: PageLayoutResult,
    val flow: FlowLayoutResult,
    val regions: List<FlowRegion>,
    val regionStreamIds: Map<String, StreamId>,
    val streamRegionIds: Map<StreamId, String>,
    val fragments: List<Pair<BlockId, IntRange>>
)

/** 复用旧渲染/IME 的只读适配器：所有 flow 页均由这里生成 PageLayoutResult，不再跑 ArticleLayout。 */
object FlowPageAdapter {
    fun layout(
        article: Article,
        pageIndex: Int,
        config: StreamLayoutConfig,
        measurer: TextMeasurer
    ): FlowPageLayout? {
        val rawRegions = article.flowRegions.filter { it.pageIndex == pageIndex }
        if (rawRegions.isEmpty()) return null
        val resolved = FlowGraph.resolve(rawRegions)
        val orderedRegions = resolved.sequences.flatten().ifEmpty {
            rawRegions.sortedWith(compareBy<FlowRegion>({ it.order }, { it.id }))
        }
        val baseMetrics = measurer.base(config.baseFontPx)
        val defaultLh = ((baseMetrics.descent - baseMetrics.ascent) * config.lineSpacingMultiplier + config.lineSpacingExtra)
            .coerceAtLeast(1f)

        // 归属规则（最小闭环）：当前页原有文字流的文字块按 logicalOrder 作为本页文本，依次进入本页 flow 区域序列。
        // 一个块只出现一次；没有显式 block→region 表，后续可扩展为多 story。
        val pageStreams = article.streams.filter { it.pageIndex == pageIndex }
        val pageBlockSet = LinkedHashSet<BlockId>()
        for (st in pageStreams) for (id in st.blockIds) if (article.blocks[id] is TextBlock) pageBlockSet.add(id)
        if (pageBlockSet.isEmpty()) {
            val ownedElsewhere = article.streams.filter { it.pageIndex != pageIndex }.flatMap { it.blockIds }.toSet()
            for (id in article.logicalOrder) {
                if (article.blocks[id] is TextBlock && id !in ownedElsewhere) pageBlockSet.add(id)
            }
        }
        val orderedBlocks = ArrayList<BlockId>()
        for (id in article.logicalOrder) if (id in pageBlockSet) orderedBlocks.add(id)
        for (id in pageBlockSet) if (id !in orderedBlocks) orderedBlocks.add(id)
        val fragments = orderedBlocks.map { id ->
            val len = (article.blocks[id] as? TextBlock)?.text?.length ?: 0
            id to (0 until len)
        }

        val options = FlowLayoutEngine.Options(
            contentWidth = config.contentWidth,
            baseFontPx = config.baseFontPx,
            lineSpacingMultiplier = config.lineSpacingMultiplier,
            lineSpacingExtra = config.lineSpacingExtra,
            defaultLineHeight = defaultLh,
            autoGrowLastRegion = true
        )
        val flow = FlowLayoutEngine.layoutSequence(orderedRegions, fragments, article, options, measurer)

        val regionStreamIds = LinkedHashMap<String, StreamId>()
        val streamRegionIds = LinkedHashMap<StreamId, String>()
        for (r in orderedRegions) {
            val sid = StreamId("__flow_${r.id}")
            regionStreamIds[r.id] = sid
            streamRegionIds[sid] = r.id
        }
        val regionsById = orderedRegions.associateBy { it.id }
        val sxById = orderedRegions.associate { r ->
            r.id to config.contentWidth / r.referenceWidth.coerceAtLeast(1f)
        }

        // 将 FlowLine/run 转成旧 LineBox（一个 run 一条视觉行对象，共用 flow lineIndex 作为 rowIndex）
        val linesByRegion = HashMap<String, MutableList<LineBox>>()
        for (rl in flow.lines) {
            val sid = regionStreamIds[rl.regionId] ?: continue
            val key = "flow:${rl.regionId}"
            if (rl.runs.isNotEmpty()) {
                for (run in rl.runs) {
                    val bid = run.blockId ?: continue
                    val glyphs = run.glyphs.map { g ->
                        GlyphBox(
                            blockId = g.blockId, from = g.from, to = g.to, x = g.x, width = g.width,
                            ascent = g.ascent, descent = g.descent, inlineObjectId = g.inlineObjectId,
                            baselineShiftY = g.baselineShiftY, pitchDeg = g.pitchDeg,
                            rotationDeg = g.rotationDeg, hang = g.hang
                        )
                    }
                    val lineAscent = glyphs.minOfOrNull { it.ascent } ?: -rl.height
                    val lineDescent = glyphs.maxOfOrNull { it.descent } ?: 0f
                    val baseline = rl.y + (rl.height - (lineDescent - lineAscent)) / 2f - lineAscent
                    val gx0 = glyphs.minOfOrNull { it.x } ?: run.x0
                    val gx1 = glyphs.maxOfOrNull { it.x + it.width } ?: run.x1
                    val box = LineBox(
                        pageIndex = pageIndex, streamId = sid, rowIndex = rl.lineIndex,
                        x0 = min(run.x0, gx0), x1 = max(run.x1, gx1),
                        y = rl.y, height = rl.height, baseline = baseline,
                        glyphs = glyphs, blockId = bid,
                        startOffset = run.startOffset, endOffset = run.endOffset,
                        regionKey = key, spanIndex = run.runIndex
                    )
                    linesByRegion.getOrPut(rl.regionId) { ArrayList() }.add(box)
                }
            } else if (rl.blockId != null) {
                // 空段落保留占位 LineBox
                val box = LineBox(
                    pageIndex = pageIndex, streamId = sid, rowIndex = rl.lineIndex,
                    x0 = rl.fallbackX, x1 = rl.fallbackRight.coerceAtLeast(rl.fallbackX),
                    y = rl.y, height = rl.height, baseline = rl.y + rl.height / 2f,
                    glyphs = emptyList(), blockId = rl.blockId,
                    startOffset = rl.startOffset, endOffset = rl.endOffset,
                    regionKey = key, isGhost = true
                )
                linesByRegion.getOrPut(rl.regionId) { ArrayList() }.add(box)
            }
        }

        val textRegions = ArrayList<TextRegion>()
        val streams = ArrayList<StreamLayoutResult>()
        for (r in orderedRegions) {
            val b = r.bounds ?: continue
            val sx = sxById[r.id] ?: 1f
            val ext = flow.extensions[r.id]
            val geo = FlowAdapterGeometry(r, sx, ext)
            val bottom = max(b.bottom, ext?.extendedBottom ?: b.bottom)
            val tr = TextRegion(
                x0 = b.left * sx, x1 = b.right * sx, y0 = b.top, y1 = bottom,
                geometry = geo, key = "flow:${r.id}"
            )
            textRegions.add(tr)
            val sid = regionStreamIds.getValue(r.id)
            streams.add(StreamLayoutResult(sid, tr, linesByRegion[r.id] ?: emptyList()))
        }
        val media = article.mediaPlacements.entries
            .filter { it.value.pageIndex == pageIndex }
            .map { PageMedia(it.key, it.value) }
        val page = PageLayoutResult(
            pageIndex = pageIndex,
            config = config,
            regions = textRegions,
            streams = streams,
            media = media,
            issues = resolved.errors + flow.anchorErrors,
            baseMetrics = baseMetrics
        )
        return FlowPageLayout(page, flow, orderedRegions, regionStreamIds, streamRegionIds, fragments)
    }

    /** flow 专用命中：媒体真实轮廓 → flow 行/锚点/精确字符间 → 区域内空白/ghost 虚拟光标；区域外 None。 */
    fun hit(fp: FlowPageLayout, x: Float, y: Float): PageHit {
        val page = fp.page
        // 媒体优先（真实 footprint；空角/洞不算媒体，落到 flow 区域）
        for (m in page.media.asReversed()) {
            val pl = m.placement
            if (MediaGeometry.footprintContains(pl, x, y)) {
                val cx = pl.x + pl.occupancyWidth / 2f
                return PageHit.Media(m.blockId, pl, x < cx)
            }
        }
        // 已有行/ghost 精确字符间命中
        for (r in fp.regions) {
            val fc = fp.flow.hitCaretAt(r.id, x, y, page.config.contentWidth)
            if (fc != null) return PageHit.Caret(flowCaretToPosition(fp, fc))
        }
        // 点击区域内空白（包括空区域 ghost 不在点击 y 的情况）：落该区域虚拟光标
        for (r in fp.regions.asReversed()) {
            if (!inRegionAt(fp, r, x, y)) continue
            val sid = fp.regionStreamIds[r.id] ?: continue
            val sx = page.config.contentWidth / r.referenceWidth.coerceAtLeast(1f)
            val ext = fp.flow.extensions[r.id]
            val spans = when {
                ext != null && y > ext.originalBottom + 0.01f && y <= ext.extendedBottom + 0.01f -> ext.tailSpans
                else -> FlowRegionGeometry.spansAt(r, y, sx)
            }
            val span = XSpans.nearest(spans, x)
            val vx = span?.x0 ?: x
            val ghostLine = fp.flow.lines.firstOrNull { it.regionId == r.id && it.glyphs.isEmpty() }
                ?: fp.flow.lines.firstOrNull { it.regionId == r.id }
            val lineIndex = ghostLine?.lineIndex ?: -1
            val vy = ghostLine?.y ?: y
            return PageHit.Caret(
                CaretPosition(
                    pageIndex = page.pageIndex,
                    streamId = sid,
                    blockId = null,
                    offsetInBlock = 0,
                    affinity = CaretAffinity.DOWNSTREAM,
                    rowHint = -1,
                    virtualY = vy,
                    virtualRowIndex = lineIndex,
                    virtualX = vx,
                    flowLineIndex = lineIndex,
                    flowRunIndex = if (ghostLine != null) 0 else -1,
                    flowRunStartOffset = -1
                )
            )
        }
        return PageHit.None
    }

    private fun inRegionAt(fp: FlowPageLayout, r: FlowRegion, x: Float, y: Float): Boolean {
        val cw = fp.page.config.contentWidth
        val sx = cw / r.referenceWidth.coerceAtLeast(1f)
        val ext = fp.flow.extensions[r.id]
        if (ext != null && y > ext.originalBottom + 0.01f && y <= ext.extendedBottom + 0.01f) {
            return ext.tailSpans.any { x >= it.x0 - 0.5f && x <= it.x1 + 0.5f }
        }
        return FlowRegionGeometry.contains(r, x, y, sx)
    }

    fun flowCaretToPosition(fp: FlowPageLayout, fc: FlowCaret): CaretPosition {
        val sid = fp.regionStreamIds[fc.regionId] ?: StreamId("__flow_${fc.regionId}")
        val run = FlowEditRules.runAt(fp.flow, fc.regionId, fc.lineIndex, fc.runIndex)
        val atRunStart = run != null && fc.runIndex >= 0 && fc.offset == run.startOffset
        return CaretPosition(
            pageIndex = fp.page.pageIndex,
            streamId = sid,
            blockId = fc.blockId,
            offsetInBlock = fc.offset,
            affinity = fc.affinity,
            rowHint = fc.lineIndex,
            virtualY = if (fc.blockId == null) fc.top else null,
            virtualRowIndex = if (fc.blockId == null) fc.lineIndex else -1,
            virtualX = if (fc.blockId == null) fc.x else null,
            flowLineIndex = fc.lineIndex,
            flowRunIndex = fc.runIndex,
            flowRunStartOffset = if (atRunStart) run!!.startOffset else -1
        )
    }

    /** 排版后把派生 hints 回填到 CaretPosition（不落盘）；blockId=null 的虚拟光标保持原样。 */
    fun withCaretHints(fp: FlowPageLayout, pos: CaretPosition?): CaretPosition? {
        if (pos == null || pos.blockId == null) return pos
        val prefRun = pos.flowRunIndex.takeIf { it >= 0 }
        val prefLine = pos.flowLineIndex.takeIf { it >= 0 } ?: pos.rowHint.takeIf { it >= 0 }
        val fc = FlowEditRules.resolveCaret(
            fp.flow, pos.blockId, pos.offsetInBlock,
            preferredRunIndex = prefRun,
            affinity = pos.affinity,
            preferredLineIndex = prefLine
        ) ?: return pos
        val run = FlowEditRules.runAt(fp.flow, fc.regionId, fc.lineIndex, fc.runIndex)
        val atRunStart = run != null && fc.runIndex >= 0 && fc.offset == run.startOffset
        return pos.copy(
            rowHint = fc.lineIndex,
            flowLineIndex = fc.lineIndex,
            flowRunIndex = fc.runIndex,
            flowRunStartOffset = if (atRunStart) run!!.startOffset else -1
        )
    }
}

/** FlowRegion 几何适配成旧 RegionGeometry（供旧光标槽/渲染/手柄/滚动高度使用；命中本身仍走 FlowPageAdapter.hit）。 */
class FlowAdapterGeometry(
    val region: FlowRegion,
    val scaleX: Float,
    val extension: FlowRegionExtension? = null
) : RegionGeometry {
    private val b = region.bounds
    private val extBottom = extension?.extendedBottom
    override val bounds: RegionBounds
        get() {
            val bb = b ?: return RegionBounds(0f, 0f, 0f, 0f)
            return RegionBounds(
                bb.left * scaleX, bb.right * scaleX, bb.top,
                max(bb.bottom, extBottom ?: bb.bottom)
            )
        }

    override fun canStartLine(yTop: Float): Boolean = spansAt(yTop + 0.01f).isNotEmpty()

    override fun spansAt(y: Float): List<XSpan> {
        val e = extension
        if (e != null && y > e.originalBottom + 0.01f && y <= e.extendedBottom + 0.01f) return e.tailSpans
        return FlowRegionGeometry.spansAt(region, y, scaleX)
    }

    override fun spansForBand(yTop: Float, yBottom: Float): List<XSpan> {
        val y0 = yTop.coerceAtMost(yBottom)
        val y1 = yBottom.coerceAtLeast(yTop)
        val samples = listOf(y0 + 0.01f, (y0 + y1) / 2f, (y1 - 0.01f).coerceAtLeast(y0 + 0.01f))
        var acc: List<XSpan>? = null
        for (sy in samples) {
            val sp = spansAt(sy)
            acc = if (acc == null) sp else XSpans.intersect(acc, sp)
            if (acc!!.isEmpty()) break
        }
        val out = acc?.filter { it.isValid } ?: emptyList()
        return out.ifEmpty { spansAt(y0 + 0.01f).filter { it.isValid } }
    }

    override fun contains(x: Float, y: Float): Boolean =
        spansAt(y).any { x >= it.x0 - 0.5f && x <= it.x1 + 0.5f } ||
            FlowRegionGeometry.contains(region, x, y, scaleX)

    override fun horizontalDistance(x: Float): Float {
        val bb = bounds
        return when {
            x < bb.x0 -> bb.x0 - x
            x > bb.x1 -> x - bb.x1
            else -> 0f
        }
    }

    override fun horizontalDistanceAt(x: Float, y: Float): Float {
        val sp = spansAt(y)
        if (sp.isEmpty()) return horizontalDistance(x)
        return sp.minOf { s -> when { x < s.x0 -> s.x0 - x; x > s.x1 -> x - s.x1; else -> 0f } }
    }

    override val key: String get() = "flow:${region.id}"
}
