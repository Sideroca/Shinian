package com.sideroca.shinian.core.layout

import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.MediaGeometry
import com.sideroca.shinian.core.model.StreamId
import com.sideroca.shinian.core.model.TextBlock
import com.sideroca.shinian.core.model.TextStream
import kotlin.math.max

/**
 * 多文字流文章排版入口。
 * 每条流独立排版；某流放不下的片段通过 [fallback] 交给另一条流（如左流→媒体下方整行流），
 * 回退流从“自身区域顶边”和“来源越界行底边”中较晚的位置继续。
 */
object ArticleLayout {

    fun layout(
        article: Article,
        pageIndex: Int,
        config: StreamLayoutConfig,
        measurer: TextMeasurer,
        fallback: Map<StreamId, StreamId> = emptyMap(),
        autoFallback: Boolean = true
    ): PageLayoutResult {
        if (config.layoutMode != LayoutMode.LEGACY_RECT) {
            return ContourArticleLayout.layout(article, pageIndex, config, measurer, fallback, autoFallback)
        }
        val issues = ArrayList<String>()
        val orderIndex = article.logicalOrder.withIndex().associate { it.value to it.index }
        val pageMedia = article.mediaPlacements
            .filterValues { it.pageIndex == pageIndex }
            .map { (bid, rawPl) ->
                // 满宽按占位框判断并强制整行铺满 x=0（旧行为）。
                // simpleFlow 下改面积必须保持媒体左上角 x/y 不动，不能在布局副本里偷偷改 x。
                val pl = if (!config.simpleFlow && rawPl.occupancyWidth >= config.contentWidth - 0.5f)
                    rawPl.copy(x = 0f) else rawPl
                PageMedia(bid, pl)
            }
            .sortedBy { orderIndex[it.blockId] ?: Int.MAX_VALUE }

        val mediaRects = pageMedia.map {
            val pl = it.placement
            // 排版避让只用占位框（旋转时取旋转后的外接矩形，90° 宽高互换）。
            val box = MediaGeometry.rotatedOccupancyBounds(pl)
            MediaRect(box.left, box.top, box.right, box.bottom)
        }
        val regions = TextRegions.compute(
            media = mediaRects,
            contentWidth = config.contentWidth,
            minTextWidth = config.minTextWidth,
            pad = config.textMediaGapPx,
            verticalPad = config.mediaVerticalPad
        )
        val simpleOutlines = if (config.simpleFlow) {
            pageMedia.map { pm ->
                val box = MediaGeometry.rotatedOccupancyBounds(pm.placement)
                MediaOutlines.fromRect(pm.blockId, MediaRect(box.left, box.top, box.right, box.bottom))
            }
        } else null
        val simpleObstacles = if (simpleOutlines != null) {
            MediaObstacles(simpleOutlines, config.textMediaGapPx, config.contentWidth)
        } else null

        val streamsForPage = article.streams.filter { it.pageIndex == pageIndex }
        val streamById = streamsForPage.associateBy { it.id }
        val docIndex = streamsForPage.withIndex().associate { it.value.id to it.index }

        val regionByStream = HashMap<StreamId, TextRegion>()
        // 弹性恢复：“home”只再作为「列偏好 + 起始 y」：取当前计算区域中覆盖 home.y0 的区域，
        // 与 home 列 [x0,x1] 求交；y 的下界用当前区域（可能是无限 y）而不是旧 home.y1。
        // 旧数据里有限的 homeY1 不再截断文字（那会把流钉在媒体旁窄框里 → pending 不画）。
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
            for (r in assignableRegions) {
                // simpleFlow：按 x 范围认横向区域，允许 home.y0 已经落在媒体底边以下（下方续写）
                if (!config.simpleFlow) {
                    if (r.y0 > wantY + 0.5f) continue
                    if (r.y1 <= wantY + 0.5f) continue
                }
                val ix0 = maxOf(hx0, r.x0)
                val ix1 = minOf(hx1, r.x1)
                val overlap = ix1 - ix0
                if (overlap > bestOverlap + 0.01f) {
                    bestOverlap = overlap
                    best = TextRegion(ix0, ix1, maxOf(wantY, r.y0), r.y1)
                }
            }
            return if (bestOverlap > 0.5f) best else null
        }
        val fixedBase = HashMap<StreamId, TextRegion>()
        for (stream in streamsForPage) {
            val homeRegion = homeRegionOf(stream.home)
            val region = homeRegion ?: TextRegions.pickRegion(assignableRegions, stream.anchor)
            if (region == null) {
                issues.add("文字流 ${stream.id.value} 找不到对应文字区域")
            } else {
                val base = if (config.simpleFlow && simpleObstacles != null) {
                    // simpleFlow 且已有 home：直接用 home 的 x 范围作为固定横向区域，不按媒体 slab 缩小。
                    val h = stream.home
                    if (h != null && h.x1 - h.x0 > 0.5f) {
                        val hx0 = h.x0.coerceIn(0f, config.contentWidth)
                        val hx1 = h.x1.coerceIn(hx0, config.contentWidth)
                        val hy0 = h.y0.coerceAtLeast(0f)
                        TextRegion(hx0, hx1, hy0, hy0 + 1f)
                    } else region
                } else region
                if (config.simpleFlow && simpleOutlines != null) {
                    fixedBase[stream.id] = base
                } else {
                    regionByStream[stream.id] = base
                }
            }
        }
        if (config.simpleFlow && simpleOutlines != null) {
            // 横向文字列持续向下（Q13/Q15）：非满宽的固定列作为其它流的保留列，
            // 整行流在下方给侧列让出宽度、文字顺延到下一行，避免多条流重叠/抢命中。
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
                val others = reserved.filter { it.id != id &&
                    (it.priorityY > myY + 0.01f || (kotlin.math.abs(it.priorityY - myY) <= 0.01f && it.priorityIndex > myIdx))
                }.map { it.rect }
                val obstacles = if (others.isEmpty()) simpleObstacles!!!!
                else MediaObstacles(simpleOutlines, config.textMediaGapPx, config.contentWidth, others)
                regionByStream[id] = extendSimpleRegion(base, obstacles, config)
            }
        }

        // 未显式指定回退关系时：区域写到媒体底部后，自动落到同页“媒体下方整行”等更晚出现的区域流。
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
        // 回退关系按拓扑序处理，保证上游先把片段交给下游再排下游。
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
        // 多条流可能因为媒体移开/移入暂时落到同一个区域：保留各流原锚点，区域里按顺序向下栈式排列；
        // 媒体回到不遮挡原区域的位置时，各流会按原锚点自动回到原区域（弹性恢复，不丢原位置）。
        val regionStackBottom = HashMap<Any, Float>()
        // simpleFlow：同 x 范围的多条流（尤其两条满宽流）按列栈式向下排，不能叠在同一位置。
        fun stackKey(r: TextRegion): Any =
            if (config.simpleFlow) "${r.x0.toRawBits()}_${r.x1.toRawBits()}" else r

        // 没有其它流可接住越界片段时，允许一条流按“顶部整行 → 左侧窄列 → 下方整行”这样的区域链继续排，
        // 避免长文第一次插入媒体后大量文字因为“没有回退流”而直接消失。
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
                own.addAll(paragraphFragments(block))
            }
            val all = incoming[id].orEmpty() + own
            val stackStart = regionStackBottom[stackKey(region)]
            val inMin = incomingMinY[id]
            val anchorMin = if (config.simpleFlow) {
                val h = stream.home
                val start = (h?.y0 ?: (stream.anchor.y - 1f)).coerceAtLeast(region.y0)
                start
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
                        measurer = measurer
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
                measurer = measurer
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

        // 把行所属页补成真实页号（引擎不关心页号）。
        val orderedReal = streamsForPage.mapNotNull { results[it.id] }.map { s ->
            s.copy(lines = s.lines.map { it.copy(pageIndex = pageIndex) })
        }

        // 安全兜底：任何文字都不允许“pending 了但没人画”。
        // 如果前面的区域分配/回退链仍留下未覆盖的文字片段，把它们排到全页内容下方的整行无限区。
        // （测试里同时断言“所有文字块被行覆盖”，防止这个兜底掩盖真正的回退 bug。）
        val realWithOverflow = ArrayList<StreamLayoutResult>()
        realWithOverflow.addAll(orderedReal)
        // simpleFlow：固定 x 范围向下续写，不再造 __overflow_* 兜底流（文字由区域几何保证排下）。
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
                // 只统计“可见字符”：换行符不参与行 glyph 覆盖，不能把 \n 当成丢字去兜底。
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
                    measurer = measurer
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
        // simpleFlow 安全网：避免旧流被压窄后 pending 无人绘制（视觉隐身但 Article 仍有字）。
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

        // 没有任何文字流认领的空区域：给每个空区域一个合成空流，让点击空白能落虚拟光标；
        // 用户第一次输入时 EditorSession 才会按该区域锚点真正创建 TextStream。
        // 注意：不要因为兜底区在底部把整个底部区域“认领”掉，否则会漏掉点击空白所需的合成流。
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
        }.map { r ->
            val sid = StreamId(
                "__empty_${pageIndex}_${r.x0.toRawBits().toString(16)}_${r.x1.toRawBits().toString(16)}_" +
                    "${r.y0.toRawBits().toString(16)}_${r.y1.toRawBits().toString(16)}"
            )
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

    /**
     * 一条流自己的“区域续排链”：从当前区域往下、左边缘不回退的最近区域开始，
     * 依次排到媒体下方整行区域。媒体在中间时通常得到 顶部整行 → 左侧窄列 → 下方整行。
     * 只用于没有其它文字流接住越界片段的情况。
     */
    /** simpleFlow：把流所在的横向区域固定 x 范围向下无限延伸；障碍仍按几何绕开。 */
    private fun extendSimpleRegion(
        r: TextRegion,
        obstacles: MediaObstacles,
        config: StreamLayoutConfig
    ): TextRegion {
        val y0 = r.y0.coerceAtLeast(0f)
        val bounds = RegionBounds(r.x0, r.x1, y0, Float.MAX_VALUE)
        val key = "s_${r.x0.toRawBits().toString(16)}_${r.x1.toRawBits().toString(16)}_${y0.toRawBits().toString(16)}"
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
            val next = regions.asSequence()
                .filter { r ->
                    !r.caretOnly && r.width > 0.5f && r !in used &&
                        r.y0 >= cur.y1 - 0.5f && r.y0 > cur.y0 + 0.5f &&
                        r.x0 <= cur.x0 + 0.5f
                }
                .sortedWith(compareBy<TextRegion>({ it.y0 }, { -it.x1 }))
                .firstOrNull() ?: break
            out.add(next)
            used.add(next)
            cur = next
        }
        return out
    }

    /** 把一个文字块按换行拆成段落片段；空文字/末尾换行都会保留一个空段落。 */
    internal fun paragraphFragments(block: TextBlock): List<TextFragment> {
        val out = ArrayList<TextFragment>()
        val text = block.text
        var start = 0
        for (i in text.indices) {
            if (text[i] == '\n') {
                out.add(TextFragment(block.id, start, i))
                start = i + 1
            }
        }
        out.add(TextFragment(block.id, start, text.length))
        return out
    }
}

/** 构造简单单文字流文章的小工具（迁移器/测试/命令层可用）。 */
object ArticleBuilder {
    fun singleStream(
        id: String,
        text: String,
        title: String = "",
        streamId: StreamId = StreamId("main")
    ): Article {
        val bid = BlockId("b0")
        return Article(
            id = id,
            title = title,
            blocks = mapOf(bid to TextBlock(bid, text)),
            logicalOrder = listOf(bid),
            streams = listOf(TextStream(streamId, 0, com.sideroca.shinian.core.model.StreamAnchor(0f, 0f), listOf(bid))),
            mediaPlacements = emptyMap()
        )
    }
}
