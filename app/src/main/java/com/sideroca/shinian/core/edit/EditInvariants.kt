package com.sideroca.shinian.core.edit

import com.sideroca.shinian.core.layout.CaretPosition
import com.sideroca.shinian.core.layout.PageLayoutResult
import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.TextBlock
import kotlin.math.abs

/**
 * 编辑状态的不变量检查（纯 JVM，供测试 / fuzz / debug 断言用）。
 * 返回空列表 = 通过；非空 = 一条条可读的错误。
 */
object EditInvariants {

    fun check(
        article: Article,
        page: PageLayoutResult? = null,
        caret: CaretPosition? = null,
        selectionAnchor: CaretPosition? = null
    ): List<String> {
        val errors = ArrayList<String>()
        errors.addAll(article.validate())

        if (page != null) checkPage(article, page, caret, errors)

        if (selectionAnchor != null && caret != null) {
            val ranges = SelectionMath.textRanges(article, selectionAnchor, caret)
            for (r in ranges) {
                val b = article.blocks[r.blockId]
                if (b !is TextBlock) errors.add("选区范围指向非文字块：${r.blockId.value}")
                else if (r.start < 0 || r.end > b.text.length || r.end <= r.start) {
                    errors.add("选区范围越界：${r.blockId.value} ${r.start}..${r.end}")
                }
            }
            for (m in SelectionMath.mediaIds(article, selectionAnchor, caret)) {
                if (!article.blocks.containsKey(m)) errors.add("选区媒体不存在：${m.value}")
            }
            if (page != null) {
                if (selectionAnchor != null && selectionAnchor.pageIndex == page.pageIndex &&
                    selectionAnchor.blockId != null && page.resolveCaret(selectionAnchor) == null
                ) {
                    errors.add("选区起点无法解析：block=${selectionAnchor.blockId?.value} off=${selectionAnchor.offsetInBlock}")
                }
                if (caret != null && caret.pageIndex == page.pageIndex &&
                    caret.blockId != null && page.resolveCaret(caret) == null
                ) {
                    errors.add("选区终点无法解析：block=${caret.blockId?.value} off=${caret.offsetInBlock}")
                }
            }
        }
        return errors
    }

    private fun checkPage(
        article: Article,
        page: PageLayoutResult,
        caret: CaretPosition?,
        errors: MutableList<String>
    ) {
        val cw = page.config.contentWidth
        // 1) 所有非换行字符必须被某个视觉行覆盖（不允许 pending 静默不画）
        val linesByBlock = HashMap<BlockId, MutableList<Pair<Int, Int>>>()
        for (st in page.streams) for (l in st.lines) {
            if (l.endOffset <= l.startOffset) continue
            linesByBlock.getOrPut(l.blockId) { ArrayList() }.add(l.startOffset to l.endOffset)
        }
        val pageBlockIds = LinkedHashSet<BlockId>()
        for (st in article.streams.filter { it.pageIndex == page.pageIndex }) pageBlockIds.addAll(st.blockIds)
        for (bid in pageBlockIds) {
            val block = article.blocks[bid] as? TextBlock ?: continue
            val len = block.text.length
            if (len == 0) continue
            val intervals = linesByBlock[bid] ?: emptyList()
            val merged = ArrayList<Pair<Int, Int>>()
            for (iv in intervals.sortedBy { it.first }) {
                val s = iv.first.coerceIn(0, len)
                val e = iv.second.coerceIn(s, len)
                if (e <= s) continue
                val last = merged.lastOrNull()
                if (last != null && s <= last.second) {
                    merged[merged.size - 1] = last.first to maxOf(last.second, e)
                } else merged.add(s to e)
            }
            var k = 0
            for (i in 0 until len) {
                val ch = block.text[i]
                if (ch == '\n' || ch == '\r') continue
                while (k < merged.size && merged[k].second <= i) k++
                val covered = k < merged.size && i >= merged[k].first
                if (!covered) {
                    errors.add("文字未被排版覆盖：${bid.value} 第 $i 个字符")
                    break
                }
            }
        }

        // 2) 媒体矩形必须有限、正尺寸
        for (pm in page.media) {
            val pl = pm.placement
            if (!pl.width.isFinite() || !pl.height.isFinite() || pl.width <= 0f || pl.height <= 0f) {
                errors.add("媒体尺寸非法：${pm.blockId.value} ${pl.width}x${pl.height}")
            }
            if (!pl.occupancyWidth.isFinite() || !pl.occupancyHeight.isFinite() ||
                pl.occupancyWidth <= 0f || pl.occupancyHeight <= 0f) {
                errors.add("媒体占位尺寸非法：${pm.blockId.value} ${pl.occupancyWidth}x${pl.occupancyHeight}")
            }
            if (!pl.x.isFinite() || !pl.y.isFinite()) {
                errors.add("媒体坐标非法：${pm.blockId.value} (${pl.x},${pl.y})")
            }
            if (pl.x < -0.5f || pl.x + pl.width > cw + pl.width.coerceAtLeast(0f) * 4f + 1f) {
                // 允许用户把媒体放大到内容宽的 400%；只拦明显非法（负坐标等）
                if (pl.x < -0.5f) errors.add("媒体 x 为负：${pm.blockId.value} ${pl.x}")
            }
            if (abs(pl.rotationDeg) > 3600f) errors.add("媒体旋转角非法：${pm.blockId.value} ${pl.rotationDeg}")
        }

        // 3) 光标/选区端点必须能在当前页解析（跨页端点由各自页负责）
        if (caret != null && caret.pageIndex == page.pageIndex) {
            if (page.resolveCaret(caret) == null) {
                errors.add("光标无法解析：block=${caret.blockId?.value} off=${caret.offsetInBlock} stream=${caret.streamId.value}")
            }
        }
    }
}
