package com.sideroca.shinian.core.flow

import com.sideroca.shinian.core.layout.ArticleLayout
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

/** 一条 FlowGraph sequence 的独立排版结果（INDEPENDENT 区域各成一条，CHAINED 拼成一条）。 */
data class FlowStoryLayout(
    val sequenceIndex: Int,
    val regions: List<FlowRegion>,
    val flow: FlowLayoutResult,
    val regionStreamIds: Map<String, StreamId>,
    val blockIds: List<BlockId>,
    val lineIndexOffset: Int = 0
)

/** flow 页的唯一排版结果：page 供旧渲染器/选区/IME 复用，flow/stories 供精确命中/光标/FlowBreak。 */
data class FlowPageLayout(
    val page: PageLayoutResult,
    val flow: FlowLayoutResult,
    val stories: List<FlowStoryLayout>,
    val regions: List<FlowRegion>,
    val regionStreamIds: Map<String, StreamId>,
    val streamRegionIds: Map<StreamId, String>,
    val fragments: List<Pair<BlockId, IntRange>>,
    /** 每个 region 当前有效锚点行网格（与 FlowAnchorPlan.validate 同源）。 */
    val regionGrids: Map<String, FlowRegionLineGrid> = emptyMap(),
    /** 媒体与手画区域重叠冲突（只报告，不挪媒体/不重排文字）。 */
    val mediaConflicts: List<FlowMediaConflict.Hit> = emptyList(),
    /** 未归属任何手画区域的原有文字仍走旧排版；命中兜底/调试用。 */
    val legacyPage: PageLayoutResult? = null,
    /** 各 region 的流向空间适配（默认横排 identity；非 identity 用于页面↔flow 换算）。 */
    val regionFrames: Map<String, FlowFrameSpace> = emptyMap()
) {
    fun gridFor(regionId: String): FlowRegionLineGrid? = regionGrids[regionId]
}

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
        val sequences = resolved.sequences.ifEmpty {
            listOf(rawRegions.sortedWith(compareBy<FlowRegion>({ it.order }, { it.id })))
        }
        val orderedRegions = sequences.flatten()
        val baseMetrics = measurer.base(config.baseFontPx)
        val defaultLh = ((baseMetrics.descent - baseMetrics.ascent) * config.lineSpacingMultiplier + config.lineSpacingExtra)
            .coerceAtLeast(1f)

        // 归属规则（用户 2027-01-02 确认）：手画区域只决定“之后输入的文字写在哪”，
        // 不会追溯把页面上已有文字吞进区域。只有显式 flowBlockRegions 归属（或空白区输入产生的
        // __flow_<region> 流）进入 flow；未归属的原有文字/媒体仍按旧排版留在原位。
        val pageStreams = article.streams.filter { it.pageIndex == pageIndex }
        val seqIndexByRegion = HashMap<String, Int>()
        sequences.forEachIndexed { si, seq -> for (r in seq) seqIndexByRegion[r.id] = si }
        val pageRegionIds = orderedRegions.mapTo(HashSet()) { it.id }
        val ownedRegionByBlock = LinkedHashMap<BlockId, String>()
        for ((bid, rid) in article.flowBlockRegions) {
            if (rid in pageRegionIds && article.blocks[bid] is TextBlock) ownedRegionByBlock[bid] = rid
        }
        for (st in pageStreams) {
            if (!st.id.value.startsWith("__flow_")) continue
            val rid = st.id.value.removePrefix("__flow_")
            if (rid !in pageRegionIds) continue
            for (bid in st.blockIds) if (article.blocks[bid] is TextBlock && bid !in ownedRegionByBlock) {
                ownedRegionByBlock[bid] = rid
            }
        }
        val ownedSet = ownedRegionByBlock.keys
        val orderedBlocks = ArrayList<BlockId>()
        for (id in article.logicalOrder) if (id in ownedSet) orderedBlocks.add(id)
        for (id in ownedSet) if (id !in orderedBlocks) orderedBlocks.add(id)
        val seqIndexByBlock = HashMap<BlockId, Int>()
        for (id in orderedBlocks) {
            val rid = ownedRegionByBlock[id] ?: continue
            val si = seqIndexByRegion[rid] ?: continue
            seqIndexByBlock[id] = si
        }
        val blocksPerStory = List(sequences.size) { ArrayList<BlockId>() }
        for (id in orderedBlocks) blocksPerStory[seqIndexByBlock[id] ?: 0].add(id)

        // 未归属的原有文字块交给旧排版（从 streams/logicalOrder/blocks 过滤掉 flow-owned 块），
        // 保证“画区前已有文字/媒体原地不动”，媒体仍由旧排版按原规则共存；
        // media 不参与 FlowLayoutEngine 的 flow 文字排版。
        val legacyStreams = article.streams.mapNotNull { st ->
            val remaining = st.blockIds.filter { it !in ownedSet }
            if (st.blockIds.isNotEmpty() && remaining.isEmpty()) null else st.copy(blockIds = remaining)
        }
        val legacyArticle = article.copy(
            blocks = article.blocks.filterKeys { it !in ownedSet },
            logicalOrder = article.logicalOrder.filter { it !in ownedSet },
            streams = legacyStreams,
            flowRegions = emptyList(),
            flowBreaks = emptyList(),
            flowBlockRegions = emptyMap()
        )
        // 无损快速路径：本页已没有任何未归属 stream（文字全部归 flow 或本页无 legacy 流）时，
        // 不必每次 layout 都对空 legacyArticle 跑完整 ArticleLayout/Contour 排版；只需保留本页媒体列表。
        val legacyPage = if (legacyStreams.none { it.pageIndex == pageIndex }) {
            val orderIndex = article.logicalOrder.withIndex().associate { it.value to it.index }
            val pageMedia = article.mediaPlacements
                .filterValues { it.pageIndex == pageIndex }
                .map { (bid, rawPl) ->
                    val pl = if (!config.simpleFlow && rawPl.occupancyWidth >= config.contentWidth - 0.5f)
                        rawPl.copy(x = 0f) else rawPl
                    PageMedia(bid, pl)
                }
                .sortedBy { orderIndex[it.blockId] ?: Int.MAX_VALUE }
            PageLayoutResult(
                pageIndex = pageIndex,
                config = config,
                regions = emptyList(),
                streams = emptyList(),
                media = pageMedia,
                issues = emptyList(),
                baseMetrics = measurer.base(config.baseFontPx)
            )
        } else {
            ArticleLayout.layout(legacyArticle, pageIndex, config, measurer)
        }

        val options = FlowLayoutEngine.Options(
            contentWidth = config.contentWidth,
            baseFontPx = config.baseFontPx,
            lineSpacingMultiplier = config.lineSpacingMultiplier,
            lineSpacingExtra = config.lineSpacingExtra,
            defaultLineHeight = defaultLh,
            // 用户口径：固定区域容量，不 AUTO_GROW 无限向下延长；超出文字保留 pending/overflow。
            autoGrowLastRegion = false
        )
        val regionStreamIdsAll = LinkedHashMap<String, StreamId>()
        val streamRegionIdsAll = LinkedHashMap<StreamId, String>()
        val stories = ArrayList<FlowStoryLayout>()
        val fragmentsAll = ArrayList<Pair<BlockId, IntRange>>()
        val mergedLines = ArrayList<FlowLine>()
        val mergedCarets = ArrayList<FlowCaret>()
        val mergedPending = ArrayList<FlowTextFragment>()
        val mergedExtensions = LinkedHashMap<String, FlowRegionExtension>()
        val mergedGrids = LinkedHashMap<String, FlowRegionLineGrid>()
        val mergedFrames = LinkedHashMap<String, FlowFrameSpace>()
        val mergedErrors = ArrayList<String>()
        var mergedOverflow = false
        var mergedExtendedBottom: Float? = null
        var globalLineOffset = 0
        sequences.forEachIndexed { si, seqRegions ->
            val storyBlocks = blocksPerStory[si]
            val frags = storyBlocks.map { id ->
                val len = (article.blocks[id] as? TextBlock)?.text?.length ?: 0
                id to (0 until len)
            }
            fragmentsAll.addAll(frags)
            val flow = FlowLayoutEngine.layoutSequence(seqRegions, frags, article, options, measurer)
            val storyStreamIds = LinkedHashMap<String, StreamId>()
            for (r in seqRegions) {
                val sid = StreamId("__flow_${r.id}")
                storyStreamIds[r.id] = sid
                regionStreamIdsAll[r.id] = sid
                streamRegionIdsAll[sid] = r.id
            }
            val storyOffset = globalLineOffset
            val maxLocalLine = maxOf(
                flow.lines.maxOfOrNull { it.lineIndex } ?: -1,
                flow.carets.maxOfOrNull { it.lineIndex } ?: -1
            )
            globalLineOffset += maxLocalLine + 1
            stories.add(FlowStoryLayout(si, seqRegions, flow, storyStreamIds, storyBlocks, storyOffset))
            // 合并后的 fp.flow 只用于诊断/展示：lineIndex 全局重编号，避免多个 story 的局部 0 混用；
            // 真正编辑/命中/hints 全部走 stories（局部 lineIndex 与 LineBox.rowIndex 一致）。
            mergedLines.addAll(flow.lines.map { ln ->
                ln.copy(lineIndex = ln.lineIndex + storyOffset,
                    runs = ln.runs.map { it.copy(lineIndex = it.lineIndex + storyOffset) })
            })
            mergedCarets.addAll(flow.carets.map { it.copy(lineIndex = it.lineIndex + storyOffset) })
            mergedPending.addAll(flow.pending)
            mergedExtensions.putAll(flow.extensions)
            mergedGrids.putAll(flow.regionGrids)
            mergedFrames.putAll(flow.regionFrames)
            mergedErrors.addAll(flow.anchorErrors)
            if (flow.overflow) mergedOverflow = true
            flow.autoExtendedBottom?.let { b ->
                mergedExtendedBottom = maxOf(mergedExtendedBottom ?: b, b)
            }
        }
        val allFragments = orderedBlocks.map { id ->
            id to (0 until ((article.blocks[id] as? TextBlock)?.text?.length ?: 0))
        }
        val flow = FlowLayoutResult(
            lines = mergedLines, carets = mergedCarets, pending = mergedPending,
            overflow = mergedOverflow || mergedPending.isNotEmpty(),
            autoExtendedBottom = mergedExtendedBottom,
            extensions = mergedExtensions,
            anchorErrors = mergedErrors,
            regionGrids = mergedGrids,
            regionFrames = mergedFrames
        )

        val regionStreamIds = regionStreamIdsAll
        val regionsById = orderedRegions.associateBy { it.id }
        val sxById = orderedRegions.associate { r ->
            r.id to config.contentWidth / r.referenceWidth.coerceAtLeast(1f)
        }

        // 将 FlowLine/run 转成旧 LineBox（一个 run 一条视觉行对象，共用 flow lineIndex 作为 rowIndex）
        val linesByRegion = HashMap<String, MutableList<LineBox>>()
        val linesForAdapt = stories.flatMap { st -> st.flow.lines }
        for (rl in linesForAdapt) {
            val sid = regionStreamIds[rl.regionId] ?: continue
            val key = "flow:${rl.regionId}"
            val space = mergedFrames[rl.regionId]
            val framed = space != null && !space.isIdentity
            if (rl.runs.isNotEmpty()) {
                for (run in rl.runs) {
                    val bid = run.blockId ?: continue
                    if (framed) {
                        val pgs = run.glyphs
                        if (pgs.isEmpty()) continue
                        val glyphs = pgs.map { g ->
                            GlyphBox(
                                blockId = g.blockId, from = g.from, to = g.to, x = g.pageX, width = g.pageWidth,
                                ascent = g.ascent, descent = g.descent, inlineObjectId = g.inlineObjectId,
                                baselineShiftY = g.baselineShiftY, pitchDeg = g.pitchDeg,
                                rotationDeg = g.rotationDeg, hang = g.hang
                            )
                        }
                        val minX = pgs.minOf { it.pageX }
                        val maxX = pgs.maxOf { it.pageX + it.pageWidth }
                        val minY = pgs.minOf { it.pageY }
                        val maxY = pgs.maxOf { it.pageY + it.pageHeight }
                        val h = (maxY - minY).coerceAtLeast(1f)
                        val box = LineBox(
                            pageIndex = pageIndex, streamId = sid, rowIndex = rl.lineIndex,
                            x0 = minX, x1 = maxX, y = minY, height = h, baseline = minY + h * 0.8f,
                            glyphs = glyphs, blockId = bid,
                            startOffset = run.startOffset, endOffset = run.endOffset,
                            regionKey = key, spanIndex = run.runIndex
                        )
                        linesByRegion.getOrPut(rl.regionId) { ArrayList() }.add(box)
                        continue
                    }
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
                val box = if (framed && space != null) {
                    val c1 = space.flowToPage(rl.fallbackX, rl.y)
                    val c2 = space.flowToPage(rl.fallbackRight.coerceAtLeast(rl.fallbackX), rl.y + rl.height)
                    val x0 = min(c1.x, c2.x); val x1 = max(c1.x, c2.x)
                    val y0 = min(c1.y, c2.y); val y1 = max(c1.y, c2.y)
                    val h = (y1 - y0).coerceAtLeast(1f)
                    LineBox(
                        pageIndex = pageIndex, streamId = sid, rowIndex = rl.lineIndex,
                        x0 = x0, x1 = x1.coerceAtLeast(x0 + 1f),
                        y = y0, height = h, baseline = y0 + h / 2f,
                        glyphs = emptyList(), blockId = rl.blockId,
                        startOffset = rl.startOffset, endOffset = rl.endOffset,
                        regionKey = key, isGhost = true
                    )
                } else LineBox(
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
        // 媒体不挤压文字：只报告本页媒体与手画区域重叠冲突，绝不回写文字/区域/媒体位置
        val pagePlacements = article.mediaPlacements.filterValues { it.pageIndex == pageIndex }
        val conflicts = FlowMediaConflict.find(orderedRegions, pagePlacements, config.contentWidth)
            .filter { it.pageIndex == pageIndex }
        val issues = legacyPage.issues + resolved.errors + flow.anchorErrors +
            conflicts.map { "媒体 ${it.blockId.value} 与区域 ${it.regionId} 重叠" }
        val page = PageLayoutResult(
            pageIndex = pageIndex,
            config = config,
            regions = legacyPage.regions + textRegions,
            streams = legacyPage.streams + streams,
            media = legacyPage.media,
            issues = issues,
            baseMetrics = legacyPage.baseMetrics
        )
        return FlowPageLayout(
            page, flow, stories, orderedRegions, regionStreamIds, streamRegionIdsAll, allFragments,
            regionGrids = mergedGrids, mediaConflicts = conflicts, legacyPage = legacyPage,
            regionFrames = mergedFrames
        )
    }

    /** flow 专用命中：媒体真实轮廓 → 各 story 行/锚点/精确字符间 → 区域内空白/ghost 虚拟光标（保留点击 x/y）；区域外 None。 */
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
        // 1) flow 真实字形命中优先（blockId != null）；flow 空区域/ghost 虚拟命中留到 legacy 真实文字之后判断，
        // 否则画区覆盖旧字后点击旧字会被 flow ghost 抢走（B225 不追溯吞并旧文字）。
        var flowGhostHit: Pair<FlowStoryLayout, FlowCaret>? = null
        for (story in fp.stories) {
            for (r in story.regions) {
                val fc = story.flow.hitCaretAt(r.id, x, y, page.config.contentWidth) ?: continue
                if (fc.blockId != null) return PageHit.Caret(flowCaretToPosition(story, fc))
                if (flowGhostHit == null) flowGhostHit = story to fc
            }
        }
        // 2) legacy 真实文字行命中优先于 flow ghost/空白虚拟光标。
        fp.legacyPage?.let { legacy ->
            val hit = legacy.hitTest(x, y)
            if (hit is PageHit.Caret && hit.position.blockId != null) {
                val bid = hit.position.blockId
                val onLine = legacy.streams.asSequence().flatMap { it.lines.asSequence() }.any { ln ->
                    if (ln.blockId != bid || y < ln.y - 0.5f || y > ln.bottom + 0.5f) return@any false
                    val lx0 = minOf(ln.x0, ln.glyphs.minOfOrNull { it.x } ?: ln.x0)
                    val lx1 = maxOf(ln.x1, ln.glyphs.maxOfOrNull { it.x + it.width } ?: ln.x1)
                    x >= lx0 - 0.5f && x <= lx1 + 0.5f
                }
                if (onLine) return hit
            }
            if (hit is PageHit.Media) return hit
        }
        // 3) flow 空行/ghost 字符间命中。
        flowGhostHit?.let { (story, fc) -> return PageHit.Caret(flowCaretToPosition(story, fc)) }
        // 点击区域内空白：保留点击 x/y 的虚拟光标，不再吸回区域左缘/第一行
        for (story in fp.stories.asReversed()) {
            for (r in story.regions.asReversed()) {
                if (!inRegionAt(story, r, x, y, page.config.contentWidth)) continue
                val sid = story.regionStreamIds[r.id] ?: continue
                val b = r.bounds
                val sx = page.config.contentWidth / r.referenceWidth.coerceAtLeast(1f)
                val ext = story.flow.extensions[r.id]
                val top = b?.top ?: 0f
                val bottom = maxOf(b?.bottom ?: y, ext?.extendedBottom ?: y)
                val vy = y.coerceIn(top, maxOf(top, bottom))
                val spans = when {
                    ext != null && vy > ext.originalBottom + 0.01f && vy <= ext.extendedBottom + 0.01f -> ext.tailSpans
                    else -> FlowRegionGeometry.spansAt(r, minOf(vy, maxOf(top, bottom - 0.01f)).coerceAtLeast(top), sx)
                }
                val space = story.flow.regionFrames[r.id] ?: FlowFrameSpace.of(r, page.config.contentWidth)
                val flowPt = if (!space.isIdentity) space.pageToFlow(x, y) else null
                val span = if (flowPt == null) XSpans.nearest(spans, x) else null
                val vx = if (span != null) x.coerceIn(span.x0, span.x1) else x
                val nearestLine = if (flowPt != null) {
                    story.flow.lines.filter { it.regionId == r.id }
                        .minByOrNull { kotlin.math.abs((it.y + it.height / 2f) - flowPt.y) }
                } else {
                    story.flow.lines.filter { it.regionId == r.id }
                        .minByOrNull { kotlin.math.abs((it.y + it.height / 2f) - vy) }
                }
                val lineIndex = nearestLine?.lineIndex ?: -1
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
                        flowRunIndex = if (nearestLine?.glyphs?.isEmpty() == true) 0 else -1,
                        flowRunStartOffset = -1
                    )
                )
            }
        }
        // 未归属手画区域的原有文字/媒体命中兜底：仍走旧排版，不在 flow 里被吞掉
        fp.legacyPage?.hitTest(x, y)?.let { if (it !is PageHit.None) return it }
        return PageHit.None
    }

    private fun inRegionAt(story: FlowStoryLayout, r: FlowRegion, x: Float, y: Float, contentWidth: Float): Boolean {
        val ext = story.flow.extensions[r.id]
        val sx = contentWidth / r.referenceWidth.coerceAtLeast(1f)
        if (ext != null && y > ext.originalBottom + 0.01f && y <= ext.extendedBottom + 0.01f) {
            return ext.tailSpans.any { x >= it.x0 - 0.5f && x <= it.x1 + 0.5f }
        }
        return FlowRegionGeometry.contains(r, x, y, sx)
    }

    fun flowCaretToPosition(fp: FlowPageLayout, fc: FlowCaret): CaretPosition {
        val story = fp.stories.firstOrNull { st -> st.regions.any { it.id == fc.regionId } } ?: fp.stories.first()
        // fp.flow 的 lineIndex 已全局重编号；story 内部使用局部 lineIndex
        val local = if (fc.lineIndex >= story.lineIndexOffset) fc.copy(lineIndex = fc.lineIndex - story.lineIndexOffset) else fc
        return flowCaretToPosition(story, local)
    }

    fun flowCaretToPosition(story: FlowStoryLayout, fc: FlowCaret): CaretPosition {
        val sid = story.regionStreamIds[fc.regionId] ?: StreamId("__flow_${fc.regionId}")
        val run = FlowEditRules.runAt(story.flow, fc.regionId, fc.lineIndex, fc.runIndex)
        val atRunStart = run != null && fc.runIndex >= 0 && fc.offset == run.startOffset
        return CaretPosition(
            pageIndex = story.regions.firstOrNull()?.pageIndex ?: 0,
            streamId = sid,
            blockId = fc.blockId,
            offsetInBlock = fc.offset,
            affinity = fc.affinity,
            rowHint = fc.lineIndex,
            virtualY = if (fc.blockId == null) fc.pageY else null,
            virtualRowIndex = if (fc.blockId == null) fc.lineIndex else -1,
            virtualX = if (fc.blockId == null) fc.pageX else null,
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
        for (story in fp.stories) {
            val fc = FlowEditRules.resolveCaret(
                story.flow, pos.blockId, pos.offsetInBlock,
                preferredRunIndex = prefRun,
                affinity = pos.affinity,
                preferredLineIndex = prefLine
            ) ?: continue
            val run = FlowEditRules.runAt(story.flow, fc.regionId, fc.lineIndex, fc.runIndex)
            val atRunStart = run != null && fc.runIndex >= 0 && fc.offset == run.startOffset
            return pos.copy(
                rowHint = fc.lineIndex,
                flowLineIndex = fc.lineIndex,
                flowRunIndex = fc.runIndex,
                flowRunStartOffset = if (atRunStart) run!!.startOffset else -1
            )
        }
        return pos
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
