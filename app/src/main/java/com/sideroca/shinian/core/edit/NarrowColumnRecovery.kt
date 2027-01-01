package com.sideroca.shinian.core.edit

import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.StreamId
import com.sideroca.shinian.core.model.TextBlock
import com.sideroca.shinian.core.model.TextStream

/** 旧版误点空白可能产生的窄列候选（只诊断；默认绝不自动合并）。 */
data class NarrowColumnCandidate(
    val streamId: StreamId,
    val width: Float,
    val blockIds: List<BlockId>,
    val preview: String
)

data class NarrowColumnMergePlan(
    val targetStreamId: StreamId,
    val mergedStreamIds: List<StreamId>,
    val orderedBlockIds: List<BlockId>
)

data class NarrowColumnRecoveryResult(
    val mergedStreams: Int,
    val movedBlocks: Int,
    val changed: Boolean
)

/**
 * 旧多窄列显式恢复工具（纯 JVM）：
 * - **默认不自动合并**：只有用户/AI 显式调用才执行；
 * - 只把识别为窄列（home 宽 < 内容宽一半且有可见内容）的流并入同页最宽流；
 * - 合并前按 Article.logicalOrder 保持文字逻辑顺序，不丢字、不改文字块内容/样式；
 * - 目标流清空 home（恢复按当前区域/整行重新排版），被并流删除；步骤由调用方一次 undo。
 */
object NarrowColumnRecovery {

    /** 流推断宽度：有 home 用 home 宽；没有（旧主整行流）按内容全宽处理。 */
    fun inferredWidth(stream: TextStream, contentWidth: Float): Float {
        val h = stream.home ?: return contentWidth
        val w = h.x1 - h.x0
        return if (w.isFinite() && w > 0.5f) w else contentWidth
    }

    private fun streamPreview(article: Article, stream: TextStream, maxChars: Int = 18): String {
        val sb = StringBuilder()
        for (bid in stream.blockIds) {
            val b = article.blocks[bid] as? TextBlock ?: continue
            for (ch in b.text) {
                if (ch == '\n' || ch == '\r') continue
                if (sb.isEmpty() && ch.isWhitespace()) continue
                sb.append(ch)
                if (sb.length >= maxChars) return sb.toString()
            }
        }
        return sb.toString()
    }

    private fun hasVisibleContent(article: Article, stream: TextStream): Boolean {
        for (bid in stream.blockIds) {
            val b = article.blocks[bid] as? TextBlock ?: continue
            if (b.objects.isNotEmpty()) return true
            if (b.text.any { !it.isWhitespace() }) return true
        }
        return false
    }

    /**
     * 找出本页疑似旧窄列（有可见内容、home 宽 < 内容宽一半、且同页存在更宽的流）。
     * 媒体旁的正常右栏也会被列出供用户确认；合不合并由用户显式选择。
     */
    fun candidates(article: Article, pageIndex: Int, contentWidth: Float): List<NarrowColumnCandidate> {
        if (contentWidth <= 1f) return emptyList()
        val streams = article.streams.filter { it.pageIndex == pageIndex && !it.id.value.startsWith("__") }
        if (streams.size < 2) return emptyList()
        val widths = streams.associate { it.id to inferredWidth(it, contentWidth) }
        val out = ArrayList<NarrowColumnCandidate>()
        for (st in streams) {
            val w = widths[st.id] ?: continue
            if (w >= contentWidth * 0.5f - 0.5f) continue
            if (!hasVisibleContent(article, st)) continue
            val hasWider = streams.any { other ->
                other.id != st.id && (widths[other.id] ?: 0f) > w * 1.3f + 0.5f
            }
            if (!hasWider) continue
            out.add(NarrowColumnCandidate(st.id, w, st.blockIds.toList(), streamPreview(article, st)))
        }
        return out
    }

    /** 生成合并计划：目标 = 同页最宽的非候选流（没有则用最宽流），按逻辑顺序合并块序列。 */
    fun planMerge(
        article: Article,
        pageIndex: Int,
        streamIds: Collection<StreamId>,
        contentWidth: Float
    ): NarrowColumnMergePlan? {
        if (streamIds.isEmpty()) return null
        val streams = article.streams.filter { it.pageIndex == pageIndex && !it.id.value.startsWith("__") }
        if (streams.size < 2) return null
        val wanted = streamIds.toSet()
        val toMerge = streams.filter { it.id in wanted }
        if (toMerge.isEmpty()) return null
        val remaining = streams.filter { it.id !in wanted }
        val pool = if (remaining.isNotEmpty()) remaining else streams
        val target = pool.maxByOrNull { inferredWidth(it, contentWidth) } ?: return null
        if (target.id in wanted && streams.all { it.id in wanted }) {
            // 全部都被选中时至少保留最宽的作为目标
        }
        val mergeIds = toMerge.map { it.id }.filter { it != target.id }
        val allBlocks = LinkedHashSet<BlockId>()
        allBlocks.addAll(target.blockIds)
        for (st in toMerge) if (st.id != target.id) allBlocks.addAll(st.blockIds)
        val orderIndex = article.logicalOrder.withIndex().associate { it.value to it.index }
        val ordered = allBlocks.sortedWith(compareBy<BlockId>({ orderIndex[it] ?: Int.MAX_VALUE }, { it.value }))
        return NarrowColumnMergePlan(target.id, mergeIds, ordered)
    }

    /** 应用计划到 Article（纯函数）：目标流清 home 并接管合并块，移除被并流；不改块内容。 */
    fun apply(article: Article, plan: NarrowColumnMergePlan): Article {
        val target = article.streams.firstOrNull { it.id == plan.targetStreamId } ?: return article
        val remove = plan.mergedStreamIds.toSet()
        val newStreams = ArrayList<TextStream>(article.streams.size)
        for (st in article.streams) {
            when {
                st.id == target.id -> newStreams.add(
                    st.copy(blockIds = plan.orderedBlockIds, home = null)
                )
                st.id in remove -> Unit
                else -> newStreams.add(st)
            }
        }
        return article.copy(streams = newStreams)
    }
}
