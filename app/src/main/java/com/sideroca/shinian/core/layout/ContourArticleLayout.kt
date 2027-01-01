package com.sideroca.shinian.core.layout

import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.LayoutContourMode
import com.sideroca.shinian.core.model.MediaGeometry
import com.sideroca.shinian.core.model.StreamId
import com.sideroca.shinian.core.model.TextBlock
import com.sideroca.shinian.core.model.TextStream
import kotlin.math.max
import kotlin.math.min

/**
 * 新几何（POLYGON_V1/V2）文章排版入口：轮廓障碍 + 走廊区域 + 几何 fallback。
 * LEGACY_RECT 仍走 ArticleLayout 原实现，保证旧笔记逐行逐坐标不变。
 */
internal object ContourArticleLayout {

    fun layout(
        article: Article,
        pageIndex: Int,
        config: StreamLayoutConfig,
        measurer: TextMeasurer,
        fallback: Map<StreamId, StreamId> = emptyMap(),
        autoFallback: Boolean = true
    ): PageLayoutResult {
        val issues = ArrayList<String>()
        val orderIndex = article.logicalOrder.withIndex().associate { it.value to it.index }
        val pageMedia = article.mediaPlacements
            .filterValues { it.pageIndex == pageIndex }
            .map { (bid, rawPl) ->
                val pl = if (!config.simpleFlow && rawPl.occupancyWidth >= config.contentWidth - 0.5f)
                    rawPl.copy(x = 0f) else rawPl
                PageMedia(bid, pl)
            }
            .sortedBy { orderIndex[it.blockId] ?: Int.MAX_VALUE }

        // 块级媒体：插在空段落(blank paragraph)上的媒体独占该段高度，后续段落从媒体底部+间距开始；
        // 同一段内部的媒体不加 break，继续正常左右绕排。不触碰媒体面积/位置求解。
        val blockMediaBreaks = if (config.simpleFlow) pageMedia.mapNotNull { pm ->
            val pl = pm.placement
            val ab = pl.anchorBlockId ?: return@mapNotNull null
            val b = article.blocks[ab] as? TextBlock ?: return@mapNotNull null
            val off = pl.anchorOffset
            if (off < 0 || off > b.text.length) return@mapNotNull null
            val prevBreak = off == 0 || b.text[off - 1] == '\n'
            val nextBreak = off >= b.text.length || b.text[off] == '\n'
            if (!prevBreak || !nextBreak) return@mapNotNull null
            BlockMediaBreak(
                blockId = ab,
                anchorOffset = off,
                bottomY = pl.y + pl.occupancyHeight,
                gap = config.mediaVerticalPad.coerceAtLeast(0f)
            )
        } else emptyList()

        val outlines = pageMedia.map { pm ->
            val pl = pm.placement
            val custom = if (pl.layoutContour == LayoutContourMode.OCCUPANCY_SHAPE || config.useDisplayShapeContour) {
                MediaOutlines.fromPlacement(pl, config.contentWidth)?.copy(blockId = pm.blockId)
            } else null
            custom ?: run {
                val box = MediaGeometry.rotatedOccupancyBounds(pl)
                MediaOutlines.fromRect(pm.blockId, MediaRect(box.left, box.top, box.right, box.bottom))
            }
        }
        val regions = ContourRegions.compute(
            outlines = outlines,
            contentWidth = config.contentWidth,
            minTextWidth = config.minTextWidth,
            pad = config.textMediaGapPx,
            verticalPad = config.mediaVerticalPad
        )
        val simpleObstacles = if (config.simpleFlow) {
            MediaObstacles(outlines, config.textMediaGapPx, config.contentWidth)
        } else null

        val streamsForPage = article.streams.filter { it.pageIndex == pageIndex }
        val streamById = streamsForPage.associateBy { it.id }
        val docIndex = streamsForPage.withIndex().associate { it.value.id to it.index }

        val regionByStream = HashMap<StreamId, TextRegion>()
        val assignableRegions = regions.filter { !it.caretOnly }.ifEmpty { regions }

        fun homeRegionOf(h: com.sideroca.shinian.core.model.StreamHome?): TextRegion? {
            if (h == null) return null
            val cw = config.contentWidth
            val hx0 = h.x0.coerceIn(0f, cw)
            val hx1 = h.x1.coerceIn(0f, cw)
            if (hx1 <= hx0 + 0.5f) return null
            val wantY = h.y0.coerceAtLeast(0f)
            var best: TextRegion? = null
            var bestOverlap = 0f
            if (config.simpleFlow) {
                // simpleFlow：按 x 范围认横向区域，允许 home.y0 在媒体底边以下继续写
                for (r in assignableRegions) {
                    val ix0 = maxOf(hx0, r.x0)
                    val ix1 = minOf(hx1, r.x1)
                    val overlap = ix1 - ix0
                    if (overlap > bestOverlap + 0.01f) {
                        bestOverlap = overlap
                        best = TextRegion(ix0, ix1, r.y0, r.y1)
                    }
                }
                return if (bestOverlap > 0.5f) best else null
            }
            for (r in assignableRegions) {
                if (r.y0 > wantY + 0.5f) continue
                if (r.y1 <= wantY + 0.5f) continue
                val spans = r.geometry.spansAt(wantY).ifEmpty {
                    r.geometry.spansAt((wantY + 0.5f).coerceAtMost(r.y1 - 0.01f))
                }
                for (s in spans) {
                    val ix0 = maxOf(hx0, s.x0)
                    val ix1 = minOf(hx1, s.x1)
                    val overlap = ix1 - ix0
                    if (overlap > bestOverlap + 0.01f) {
                        bestOverlap = overlap
                        best = r
                    }
                }
            }
            if (best != null) return best
            return null
        }
        val fixedBase = HashMap<StreamId, TextRegion>()
        for (stream in streamsForPage) {
            val homeRegion = homeRegionOf(stream.home)
            val region = homeRegion ?: TextRegions.pickRegion(assignableRegions, stream.anchor)
            if (region == null) {
                issues.add("文字流 ${stream.id.value} 找不到对应文字区域")
            } else {
                val base = if (config.simpleFlow && simpleObstacles != null) {
                    val h = stream.home
                    if (h != null && h.x1 - h.x0 > 0.5f) {
                        val hx0 = h.x0.coerceIn(0f, config.contentWidth)
                        val hx1 = h.x1.coerceIn(hx0, config.contentWidth)
                        val hy0 = h.y0.coerceAtLeast(0f)
                        TextRegion(hx0, hx1, hy0, hy0 + 1f)
                    } else region
                } else region
                if (config.simpleFlow && simpleObstacles != null) {
                    fixedBase[stream.id] = base
                } else {
                    regionByStream[stream.id] = base
                }
            }
        }
        if (config.simpleFlow && simpleObstacles != null) {
            data class ReservedCol(val id: StreamId, val rect: MediaRect, val priorityY: Float, val priorityIndex: Int)
            val reserved = fixedBase.mapNotNull { (id, r) ->
                val stream = streamById[id]
                val hasContent = stream?.blockIds?.any { bid ->
                    (article.blocks[bid] as? TextBlock)?.let { b ->
                        // 仅含 \n/空白的新列不算“保留列”，不能挤压旧文字成窄列。
                        b.text.any { ch -> !ch.isWhitespace() } || b.objects.isNotEmpty()
                    } == true
                } == true
                if (hasContent && !r.caretOnly && r.width > 0.5f && r.width < config.contentWidth - 0.5f) {
                    val py = stream?.home?.y0 ?: r.y0
                    ReservedCol(id, MediaRect(r.x0, r.y0, r.x1, 1e8f), py, docIndex[id] ?: 0)
                } else null
            }
            for ((id, base) in fixedBase) {
                val myY = streamById[id]?.home?.y0 ?: base.y0
                val myIdx = docIndex[id] ?: 0
                // 后面的/更晚起始的横向区域优先：旧左列在点击 y 以下让出被新列占用的部分。
                val others = reserved.filter { it.id != id &&
                    (it.priorityY > myY + 0.01f || (kotlin.math.abs(it.priorityY - myY) <= 0.01f && it.priorityIndex > myIdx))
                }.map { it.rect }
                val obstacles = if (others.isEmpty()) simpleObstacles
                else MediaObstacles(outlines, config.textMediaGapPx, config.contentWidth, others)
                regionByStream[id] = extendSimpleRegion(base, obstacles, config)
            }
        }

        fun horizOverlap(a: TextRegion, b: TextRegion): Float =
            max(0f, min(a.x1, b.x1) - max(a.x0, b.x0))

        val effectiveFallback = HashMap<StreamId, StreamId>()
        effectiveFallback.putAll(fallback)
        if (!config.simpleFlow && autoFallback && fallback.isEmpty()) {
            for (src in streamsForPage) {
                val sr = regionByStream[src.id] ?: continue
                if (sr.y1 >= Float.MAX_VALUE / 4f) continue
                val dst = streamsForPage.asSequence()
                    .filter { it.id != src.id }
                    .mapNotNull { other ->
                        val r = regionByStream[other.id] ?: return@mapNotNull null
                        if (r.y0 >= sr.y1 - 0.5f && r.y0 > sr.y0 + 0.5f &&
                            r.x0 <= sr.x0 + 0.5f && r.x1 >= sr.x1 - 0.5f
                        ) other.id to r.y0 else null
                    }
                    .minByOrNull { it.second }
                    ?.first
                if (dst != null) effectiveFallback[src.id] = dst
            }
        }

        val fallbackInPage = HashMap<StreamId, StreamId>()
        for ((src, dst) in effectiveFallback) {
            if (src in streamById && dst in streamById && src != dst) fallbackInPage[src] = dst
        }
        val indegree = HashMap<StreamId, Int>()
        for (s in streamsForPage) indegree[s.id] = 0
        for ((_, dst) in fallbackInPage) indegree[dst] = (indegree[dst] ?: 0) + 1
        val queue = streamsForPage.map { it.id }.filter { (indegree[it] ?: 0) == 0 }
            .sortedBy { docIndex[it] ?: 0 }.toMutableList()
        val topo = ArrayList<StreamId>()
        while (queue.isNotEmpty()) {
            val id = queue.removeAt(0)
            topo.add(id)
            val dst = fallbackInPage[id]
            if (dst != null) {
                val d = (indegree[dst] ?: 0) - 1
                indegree[dst] = d
                if (d == 0) {
                    queue.add(dst)
                    queue.sortBy { docIndex[it] ?: 0 }
                }
            }
        }
        if (topo.size < streamsForPage.size) {
            issues.add("文字流回退关系存在环，剩余流按文档顺序处理")
            for (s in streamsForPage) if (s.id !in topo) topo.add(s.id)
        }

        val incoming = HashMap<StreamId, MutableList<TextFragment>>()
        val incomingMinY = HashMap<StreamId, Float>()
        val results = LinkedHashMap<StreamId, StreamLayoutResult>()
        val regionStackBottom = HashMap<Any, Float>()
        // simpleFlow：同 x 范围的多条流（尤其两条满宽流）按列栈式向下排，不能叠在同一位置。
        fun stackKey(r: TextRegion): Any =
            if (config.simpleFlow) "${r.x0.toRawBits()}_${r.x1.toRawBits()}" else r

        val continuationByStream = HashMap<StreamId, List<TextRegion>>()
        if (!config.simpleFlow) {
            for (s in streamsForPage) {
                if (s.id in fallbackInPage) continue
                val primary = regionByStream[s.id] ?: continue
                val chain = continuationRegions(primary, assignableRegions)
                if (chain.isNotEmpty()) continuationByStream[s.id] = chain
            }
        }

        for (id in topo) {
            val stream = streamById[id] ?: continue
            val region = regionByStream[id]
            if (region == null) continue
            val own = ArrayList<TextFragment>()
            for (bid in stream.blockIds) {
                val block = article.blocks[bid]
                if (block !is TextBlock) {
                    issues.add("文字流 ${id.value} 里的块不是文字块：${bid.value}")
                    continue
                }
                own.addAll(ArticleLayout.paragraphFragments(block))
            }
            val all = incoming[id].orEmpty() + own
            val stackStart = regionStackBottom[stackKey(region)]
            val inMin = incomingMinY[id]
            val anchorMin = if (config.simpleFlow) {
                val h = stream.home
                (h?.y0 ?: (stream.anchor.y - 1f)).coerceAtLeast(region.y0)
            } else null
            var initialMin = when {
                stackStart == null -> inMin
                inMin == null -> stackStart
                else -> max(stackStart, inMin)
            }
            if (anchorMin != null) initialMin = if (initialMin == null) anchorMin else max(initialMin, anchorMin)
            val dst = fallbackInPage[id]
            if (dst == null && continuationByStream.containsKey(id)) {
                val chain = listOf(region) + continuationByStream[id].orEmpty()
                val accLines = ArrayList<LineBox>()
                var frags = all
                var minY = initialMin
                var pending: List<TextFragment> = emptyList()
                var pendingMinY: Float? = null
                for (r in chain) {
                    val bottomAtRegion = regionStackBottom[stackKey(r)]
                    val startY = when {
                        minY == null -> bottomAtRegion
                        bottomAtRegion == null -> minY
                        else -> max(minY, bottomAtRegion)
                    }
                    val res = StreamLayoutEngine.layout(
                        article = article,
                        streamId = id,
                        region = r,
                        fragments = frags,
                        initialMinY = startY,
                        cfg = config,
                        measurer = measurer,
                        blockMediaBreaks = blockMediaBreaks
                    )
                    if (res.lines.isNotEmpty()) {
                        val baseRow = accLines.size
                        for (line in res.lines) accLines.add(line.copy(rowIndex = line.rowIndex + baseRow))
                        val bottom = res.contentBottom
                        val old = regionStackBottom[stackKey(r)]
                        regionStackBottom[stackKey(r)] = if (old == null) bottom else max(old, bottom)
                    }
                    pending = res.pending
                    pendingMinY = res.pendingMinY
                    if (pending.isEmpty()) break
                    frags = pending
                    minY = pendingMinY
                }
                results[id] = StreamLayoutResult(
                    streamId = id,
                    region = region,
                    lines = accLines,
                    pending = pending,
                    pendingMinY = pendingMinY
                )
                if (pending.isNotEmpty()) {
                    issues.add("文字流 ${id.value} 有 ${pending.size} 个片段放不下且没有回退流")
                }
                continue
            }
            val res = StreamLayoutEngine.layout(
                article = article,
                streamId = id,
                region = region,
                fragments = all,
                initialMinY = initialMin,
                cfg = config,
                measurer = measurer,
                blockMediaBreaks = blockMediaBreaks
            )
            results[id] = res
            if (res.lines.isNotEmpty()) {
                val bottom = res.contentBottom
                val old = regionStackBottom[stackKey(region)]
                regionStackBottom[stackKey(region)] = if (old == null) bottom else max(old, bottom)
            }
            if (res.pending.isNotEmpty()) {
                if (dst != null) {
                    incoming.getOrPut(dst) { ArrayList() }.addAll(res.pending)
                    val py = res.pendingMinY
                    if (py != null) {
                        val old = incomingMinY[dst]
                        incomingMinY[dst] = if (old == null) py else max(old, py)
                    }
                } else {
                    issues.add("文字流 ${id.value} 有 ${res.pending.size} 个片段放不下且没有回退流")
                }
            }
        }

        val orderedReal = streamsForPage.mapNotNull { results[it.id] }.map { s ->
            s.copy(lines = s.lines.map { it.copy(pageIndex = pageIndex) })
        }

        // 安全兜底：任何文字都不允许 pending 后没人画。
        val realWithOverflow = ArrayList<StreamLayoutResult>()
        realWithOverflow.addAll(orderedReal)
        if (!config.simpleFlow) run {
            val textBlockIds = LinkedHashSet<BlockId>()
            for (st in streamsForPage) for (bid in st.blockIds) {
                if (article.blocks[bid] is TextBlock) textBlockIds.add(bid)
            }
            val orderedIds = ArrayList<BlockId>()
            orderedIds.addAll(article.logicalOrder.filter { it in textBlockIds })
            orderedIds.addAll(textBlockIds.filter { it !in orderedIds })
            val missing = ArrayList<TextFragment>()
            for (bid in orderedIds) {
                val block = article.blocks[bid] as? TextBlock ?: continue
                val len = block.text.length
                if (len <= 0) continue
                val intervals = ArrayList<Pair<Int, Int>>()
                for (st in results.values) for (l in st.lines) {
                    if (l.blockId != bid || l.endOffset <= l.startOffset) continue
                    val s = l.startOffset.coerceIn(0, len)
                    val e = l.endOffset.coerceIn(0, len)
                    if (e > s) intervals.add(s to e)
                }
                intervals.sortBy { it.first }
                fun addGap(from: Int, to: Int) {
                    if (to <= from) return
                    var segStart = from
                    for (i in from until to) {
                        if (block.text[i] == '\n' || block.text[i] == '\r') {
                            if (i > segStart) missing.add(TextFragment(bid, segStart, i))
                            segStart = i + 1
                        }
                    }
                    if (to > segStart) missing.add(TextFragment(bid, segStart, to))
                }
                var cur = 0
                for ((s, e) in intervals) {
                    if (s > cur) addGap(cur, s)
                    if (e > cur) cur = e
                }
                if (cur < len) addGap(cur, len)
            }
            if (missing.isNotEmpty()) {
                var maxBottom = 0f
                for (s in orderedReal) for (l in s.lines) if (l.bottom > maxBottom) maxBottom = l.bottom
                for (m in pageMedia) {
                    val b = m.placement.y + m.placement.occupancyHeight
                    if (b > maxBottom) maxBottom = b
                }
                val yStart = maxBottom + config.mediaVerticalPad.coerceAtLeast(0f)
                val cw = config.contentWidth
                val region = TextRegion(0f, cw, yStart, Float.MAX_VALUE)
                val res = StreamLayoutEngine.layout(
                    article = article,
                    streamId = StreamId("__overflow_${pageIndex}_${missing.first().blockId.value}"),
                    region = region,
                    fragments = missing,
                    initialMinY = yStart,
                    cfg = config,
                    measurer = measurer,
                    blockMediaBreaks = blockMediaBreaks
                )
                if (res.lines.isNotEmpty()) {
                    realWithOverflow.add(
                        res.copy(
                            lines = res.lines.map { it.copy(pageIndex = pageIndex) },
                            pending = res.pending,
                            pendingMinY = res.pendingMinY
                        )
                    )
                }
                if (res.pending.isNotEmpty()) {
                    issues.add("文字兜底区仍有 ${res.pending.size} 个片段放不下")
                }
            }
        }
        // simpleFlow 安全网：若某个旧流因宽度被压到 minTextWidth 以下等原因仍留下 pending，
        // 在全页内容下方用整行无限区把未显示片段排出来，绝不让文字视觉隐身（数据本来就在 Article）。
        if (config.simpleFlow) {
            val pendingFrags = ArrayList<TextFragment>()
            for (st in streamsForPage) {
                if (fallbackInPage[st.id] != null) continue
                val res = results[st.id] ?: continue
                if (res.pending.isNotEmpty()) pendingFrags.addAll(res.pending)
            }
            if (pendingFrags.isNotEmpty()) {
                var maxBottom = 0f
                for (s in orderedReal) for (l in s.lines) if (l.bottom > maxBottom) maxBottom = l.bottom
                for (m in pageMedia) {
                    val b = m.placement.y + m.placement.occupancyHeight
                    if (b > maxBottom) maxBottom = b
                }
                val yStart = maxBottom + config.mediaVerticalPad.coerceAtLeast(0f)
                val cw = config.contentWidth
                val recRegion = TextRegion(0f, cw, yStart, Float.MAX_VALUE)
                val rec = StreamLayoutEngine.layout(
                    article = article,
                    streamId = StreamId("__recover_${pageIndex}_${pendingFrags.first().blockId.value}"),
                    region = recRegion,
                    fragments = pendingFrags,
                    initialMinY = yStart,
                    cfg = config,
                    measurer = measurer
                )
                if (rec.lines.isNotEmpty()) {
                    realWithOverflow.add(rec.copy(
                        lines = rec.lines.map { it.copy(pageIndex = pageIndex) },
                        pending = rec.pending,
                        pendingMinY = rec.pendingMinY
                    ))
                }
                if (rec.pending.isNotEmpty()) {
                    issues.add("文字恢复区仍有 ${rec.pending.size} 个片段放不下")
                }
            }
        }

        val claimed = regionByStream.values.toMutableSet()
        fun overlapsClaimed(r: TextRegion): Boolean = claimed.any { c ->
            c.x1 > r.x0 + 0.5f && c.x0 < r.x1 - 0.5f && c.y1 > r.y0 + 0.5f && c.y0 < r.y1 - 0.5f
        }
        fun sameWidthClaimed(r: TextRegion): Boolean = claimed.any { c ->
            kotlin.math.abs(c.x0 - r.x0) < 0.5f && kotlin.math.abs(c.x1 - r.x1) < 0.5f
        }
        val synthetic = regions.filter { r ->
            if (!overlapsClaimed(r)) true
            // simpleFlow：允许“媒体下方整行区”(y1=MAX) 生成独立合成流；否则左/右窄列流派生区域
            // 永远覆盖不到媒体下方整宽区域，用户点媒体下方会被强制送回原列最左，无法在那里输入。
            else config.simpleFlow && !sameWidthClaimed(r)
        }.mapIndexed { idx, r ->
            val sid = StreamId("__empty_${pageIndex}_c${idx}")
            val reg = if (config.simpleFlow && simpleObstacles != null)
                extendSimpleRegion(r, simpleObstacles, config) else r
            StreamLayoutResult(sid, reg, emptyList())
        }
        val ordered = realWithOverflow + synthetic
        return PageLayoutResult(
            pageIndex = pageIndex,
            config = config,
            regions = regions,
            streams = ordered,
            media = pageMedia,
            issues = issues,
            baseMetrics = measurer.base(config.baseFontPx)
        )
    }

    private fun extendSimpleRegion(
        r: TextRegion,
        obstacles: MediaObstacles,
        config: StreamLayoutConfig
    ): TextRegion {
        val y0 = r.y0.coerceAtLeast(0f)
        val bounds = RegionBounds(r.x0, r.x1, y0, Float.MAX_VALUE)
        val key = "sc_${r.x0.toRawBits().toString(16)}_${r.x1.toRawBits().toString(16)}_${y0.toRawBits().toString(16)}"
        return TextRegion(
            x0 = r.x0,
            x1 = r.x1,
            y0 = y0,
            y1 = Float.MAX_VALUE,
            caretOnly = r.caretOnly,
            geometry = ContourRegionGeometry(bounds, obstacles, config.minTextWidth, r.caretOnly, key),
            key = key
        )
    }

    private fun continuationRegions(primary: TextRegion, regions: List<TextRegion>): List<TextRegion> {
        if (primary.y1 >= Float.MAX_VALUE / 4f) return emptyList()
        val out = ArrayList<TextRegion>()
        val used = HashSet<TextRegion>()
        used.add(primary)
        var cur = primary
        while (cur.y1 < Float.MAX_VALUE / 4f) {
            val candidates = regions.filter { r ->
                !r.caretOnly && r.width > 0.5f && r !in used &&
                    r.y0 >= cur.y1 - 0.5f && r.y0 > cur.y0 + 0.5f
            }
            if (candidates.isEmpty()) break
            val primaryCandidates = candidates.filter { it.x0 <= cur.x0 + 0.5f }
            val pool = if (primaryCandidates.isNotEmpty()) primaryCandidates else candidates.filter { r ->
                max(0f, min(r.x1, cur.x1) - max(r.x0, cur.x0)) > 0.5f
            }
            val next = pool.sortedWith(compareBy<TextRegion>({ it.y0 }, { -it.x1 })).firstOrNull() ?: break
            out.add(next)
            used.add(next)
            cur = next
        }
        return out
    }
}
