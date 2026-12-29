package com.sideroca.shinian.core.layout

import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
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
        val issues = ArrayList<String>()
        val orderIndex = article.logicalOrder.withIndex().associate { it.value to it.index }
        val pageMedia = article.mediaPlacements
            .filterValues { it.pageIndex == pageIndex }
            .map { (bid, rawPl) ->
                // 满宽媒体强制整行铺满 x=0，不能在左边留下可写缝隙（仅影响本次布局的有效几何）。
                val pl = if (rawPl.width >= config.contentWidth - 0.5f) rawPl.copy(x = 0f) else rawPl
                PageMedia(bid, pl)
            }
            .sortedBy { orderIndex[it.blockId] ?: Int.MAX_VALUE }

        val mediaRects = pageMedia.map {
            val pl = it.placement
            MediaRect(pl.x, pl.y, pl.x + pl.width, pl.y + pl.height)
        }
        val regions = TextRegions.compute(
            media = mediaRects,
            contentWidth = config.contentWidth,
            minTextWidth = config.minTextWidth,
            pad = config.textMediaGapPx,
            verticalPad = config.mediaVerticalPad
        )

        val streamsForPage = article.streams.filter { it.pageIndex == pageIndex }
        val streamById = streamsForPage.associateBy { it.id }
        val docIndex = streamsForPage.withIndex().associate { it.value.id to it.index }

        val regionByStream = HashMap<StreamId, TextRegion>()
        // 弹性恢复：流首次排版所在的区域矩形（home）；媒体不再遮挡该矩形时优先回到这里，
        // 只有 home 被媒体覆盖时才按锚点落到当前可用区域（临时挤压/换栏）。
        val gapPad = config.textMediaGapPx.coerceAtLeast(0f)
        val vPad = config.mediaVerticalPad.coerceAtLeast(0f)
        fun homeBlocked(h: com.sideroca.shinian.core.model.StreamHome): Boolean {
            val hx1 = h.x1.coerceAtMost(config.contentWidth)
            val hx0 = h.x0.coerceIn(0f, config.contentWidth)
            if (hx1 <= hx0 + 0.5f) return true
            return mediaRects.any { m ->
                (m.x1 + gapPad) > hx0 + 0.01f && (m.x0 - gapPad) < hx1 - 0.01f &&
                    (m.y1 + vPad) > h.y0 + 0.01f && (m.y0 - vPad) < h.y1 - 0.01f
            }
        }
        val assignableRegions = regions.filter { !it.caretOnly }.ifEmpty { regions }
        for (stream in streamsForPage) {
            val h = stream.home
            val homeRegion = if (h != null && !homeBlocked(h)) {
                val x0 = h.x0.coerceIn(0f, config.contentWidth)
                val x1 = h.x1.coerceIn(0f, config.contentWidth)
                if (x1 > x0 + 0.5f) TextRegion(x0, x1, h.y0.coerceAtLeast(0f), h.y1) else null
            } else null
            val region = homeRegion ?: TextRegions.pickRegion(assignableRegions, stream.anchor)
            if (region == null) {
                issues.add("文字流 ${stream.id.value} 找不到对应文字区域")
            } else {
                regionByStream[stream.id] = region
            }
        }

        // 未显式指定回退关系时：区域写到媒体底部后，自动落到同页“媒体下方整行”等更晚出现的区域流。
        val effectiveFallback = HashMap<StreamId, StreamId>()
        effectiveFallback.putAll(fallback)
        if (autoFallback && fallback.isEmpty()) {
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
        val regionStackBottom = HashMap<TextRegion, Float>()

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
            val stackStart = regionStackBottom[region]
            val inMin = incomingMinY[id]
            val initialMin = when {
                stackStart == null -> inMin
                inMin == null -> stackStart
                else -> max(stackStart, inMin)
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
                val old = regionStackBottom[region]
                regionStackBottom[region] = if (old == null) bottom else max(old, bottom)
            }
            if (res.pending.isNotEmpty()) {
                val dst = fallbackInPage[id]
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
        // 没有任何文字流认领的空区域：给每个空区域一个合成空流，让点击空白能落虚拟光标；
        // 用户第一次输入时 EditorSession 才会按该区域锚点真正创建 TextStream。
        val claimed = regionByStream.values.toSet()
        fun overlapsClaimed(r: TextRegion): Boolean = claimed.any { c ->
            c.x1 > r.x0 + 0.5f && c.x0 < r.x1 - 0.5f && c.y1 > r.y0 + 0.5f && c.y0 < r.y1 - 0.5f
        }
        val synthetic = regions.filter { !overlapsClaimed(it) }.map { r ->
            val sid = StreamId("__empty_${pageIndex}_${r.x0.toInt()}_${r.y0.toInt()}_${r.x1.toInt()}")
            StreamLayoutResult(sid, r, emptyList())
        }
        val ordered = orderedReal + synthetic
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
