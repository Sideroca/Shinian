package com.sideroca.shinian.core.edit

import com.sideroca.shinian.core.layout.CaretAffinity
import com.sideroca.shinian.core.layout.CaretPosition
import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.TextBlock

/** 正文搜索命中：块内 [start,end) 与用于下拉列表展示的摘要片段。 */
data class ArticleSearchMatch(
    val blockId: BlockId,
    val start: Int,
    val end: Int,
    /** 单行摘要（换行压成空格，过长加省略号）。 */
    val snippet: String,
    /** 关键词在 snippet 中的 [start,end)（0 起，UTF-16）。 */
    val snippetMatchStart: Int,
    val snippetMatchEnd: Int,
    /** 命中文字里是否已有显式字色（高亮覆盖时可跳过，尊重用户字色）。 */
    val hasCustomColor: Boolean,
    val pageIndex: Int,
    /** 全文逻辑顺序中的序号（0 起，用于显示“第 n 处”）。 */
    val index: Int
)

/**
 * 编辑器正文搜索（纯 JVM）：
 * - 按 Article.logicalOrder 顺序扫描所有文字块（兼容 flow/legacy/多 block）；
 * - 跳过行内对象占位字符内部，避免搜到占位符；
 * - 输出摘要片段 + 命中范围 + 跳转选区；高亮由渲染层按 match 范围绘制。
 */
object ArticleSearch {
    const val DEFAULT_SNIPPET_RADIUS = 18
    const val DEFAULT_MAX_MATCHES = 300

    fun findAll(
        article: Article,
        query: String,
        caseSensitive: Boolean = false,
        maxMatches: Int = DEFAULT_MAX_MATCHES
    ): List<ArticleSearchMatch> {
        val q = query
        if (q.isEmpty() || maxMatches <= 0) return emptyList()
        val out = ArrayList<ArticleSearchMatch>()
        var order = 0
        for (bid in article.logicalOrder) {
            val block = article.blocks[bid] as? TextBlock ?: continue
            val text = block.text
            if (text.isEmpty()) continue
            var from = 0
            while (from <= text.length - q.length) {
                val hit = text.indexOf(q, from, ignoreCase = !caseSensitive)
                if (hit < 0) break
                val end = hit + q.length
                val insideObject = block.objects.any { o -> hit < o.end && end > o.start }
                if (!insideObject) {
                    val (snippet, ms, me) = snippetFor(text, hit, end)
                    val page = article.streams.firstOrNull { bid in it.blockIds }?.pageIndex ?: 0
                    out.add(
                        ArticleSearchMatch(
                            blockId = bid,
                            start = hit,
                            end = end,
                            snippet = snippet,
                            snippetMatchStart = ms,
                            snippetMatchEnd = me,
                            hasCustomColor = hasCustomColor(block, hit, end),
                            pageIndex = page,
                            index = order++
                        )
                    )
                    if (out.size >= maxMatches) return out
                }
                from = hit + 1
            }
        }
        return out
    }

    /** 命中片段展开展示（下拉列表/卡片用）：把换行/制表压成空格并截取上下文。 */
    fun snippetFor(
        text: String,
        start: Int,
        end: Int,
        radius: Int = DEFAULT_SNIPPET_RADIUS
    ): Triple<String, Int, Int> {
        val len = text.length
        val s = start.coerceIn(0, len)
        val e = end.coerceIn(s, len)
        val r = radius.coerceAtLeast(0)
        val from = (s - r).coerceAtLeast(0)
        val to = (e + r).coerceAtMost(len)
        val sb = StringBuilder()
        if (from > 0) sb.append('…')
        val prefixLen = sb.length
        for (i in from until to) {
            val c = text[i]
            sb.append(if (c == '\n' || c == '\r' || c == '\t') ' ' else c)
        }
        val ms = prefixLen + (s - from)
        val me = prefixLen + (e - from)
        if (to < len) sb.append('…')
        return Triple(sb.toString(), ms, me)
    }

    /** 命中范围内是否有任意字符带显式字色（默认字色返回 false）。 */
    fun hasCustomColor(block: TextBlock, start: Int, end: Int): Boolean {
        val len = block.text.length
        val s = start.coerceIn(0, len)
        val e = end.coerceIn(s, len)
        var i = s
        while (i < e) {
            val cp = Character.codePointAt(block.text, i)
            val st = TextStyleOps.styleAt(block, i)
            if (st.color != null) return true
            val next = i + Character.charCount(cp)
            i = if (next > i) next else i + 1
        }
        return false
    }

    /**
     * 命中对应的选区端点（anchor=起点, focus=终点）；块不存在或没有所属流返回 null。
     * 跳转时调用方按 pageIndex 切页后 setSelection 即可。
     */
    fun selectionFor(article: Article, match: ArticleSearchMatch): Pair<CaretPosition, CaretPosition>? {
        val block = article.blocks[match.blockId] as? TextBlock ?: return null
        val stream = article.streams.firstOrNull { match.blockId in it.blockIds } ?: return null
        val len = block.text.length
        val s = match.start.coerceIn(0, len)
        val e = match.end.coerceIn(s, len)
        if (e <= s) return null
        val anchor = CaretPosition(
            pageIndex = stream.pageIndex,
            streamId = stream.id,
            blockId = match.blockId,
            offsetInBlock = s,
            affinity = CaretAffinity.UPSTREAM,
            rowHint = -1
        )
        val focus = CaretPosition(
            pageIndex = stream.pageIndex,
            streamId = stream.id,
            blockId = match.blockId,
            offsetInBlock = e,
            affinity = CaretAffinity.DOWNSTREAM,
            rowHint = -1
        )
        return anchor to focus
    }

    /** 摘要里关键词的显示范围（供 UI 用 Spannable 着色）；越界时自动夹回。 */
    fun snippetHighlight(match: ArticleSearchMatch): IntRange? {
        val s = match.snippetMatchStart.coerceIn(0, match.snippet.length)
        val e = match.snippetMatchEnd.coerceIn(s, match.snippet.length)
        return if (e > s) s..(e - 1) else null
    }
}
