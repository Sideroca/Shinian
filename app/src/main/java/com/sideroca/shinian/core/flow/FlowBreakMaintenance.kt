package com.sideroca.shinian.core.flow

import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.ContentBlock
import com.sideroca.shinian.core.model.TextBlock

/** FlowBreak 与文本编辑同步维护（和媒体 anchor 同级别；不是光标提示）。 */
object FlowBreakMaintenance {
    fun afterEdit(
        breaks: List<FlowBreak>, blockId: BlockId,
        start: Int, end: Int, insertedLen: Int,
        /** 插入点正好在旧断点处时：true=光标属于断点右侧(run N 开头)，旧断点留在原位；false=左侧，断点后移。 */
        breakAtStartStays: Boolean = false
    ): List<FlowBreak> {
        val s = start.coerceAtLeast(0)
        val e = end.coerceAtLeast(s)
        val delta = insertedLen - (e - s)
        val out = LinkedHashMap<Pair<BlockId, Int>, FlowBreak>()
        for (b in breaks) {
            if (b.blockId != blockId) { out[b.blockId to b.offset] = b; continue }
            val off = b.offset
            val next: Int? = when {
                off < s -> off
                off == s -> if (e == s) (if (breakAtStartStays) s else s + insertedLen) else s
                off > e -> off + delta
                off == e -> s + insertedLen
                else -> null // 严格位于被删区间内 → 断点消失
            }
            if (next != null && next >= 0) out[blockId to next] = b.copy(offset = next)
        }
        return out.values.toList()
    }

    fun afterDeletedRanges(
        breaks: List<FlowBreak>, blockId: BlockId,
        ranges: List<IntRange>, newLen: Int
    ): List<FlowBreak> {
        if (ranges.isEmpty()) return sanitizeWithLen(breaks, blockId, newLen)
        // 先合并重叠/相邻区间，避免重复位移
        val sorted = ranges.map { it.first.coerceAtLeast(0) to (it.last + 1).coerceAtLeast(it.first + 1) }
            .sortedBy { it.first }
        val merged = ArrayList<Pair<Int, Int>>()
        for (r in sorted) {
            val last = merged.lastOrNull()
            if (last != null && r.first <= last.second) {
                merged[merged.size - 1] = last.first to maxOf(last.second, r.second)
            } else merged.add(r)
        }
        var cur = breaks
        for ((a, b) in merged.sortedByDescending { it.first }) cur = afterEdit(cur, blockId, a, b, 0)
        return sanitizeWithLen(cur, blockId, newLen)
    }

    fun remapOnMerge(
        breaks: List<FlowBreak>, keepId: BlockId, dropId: BlockId,
        keepOldLen: Int, mergedLen: Int
    ): List<FlowBreak> {
        val out = LinkedHashMap<Pair<BlockId, Int>, FlowBreak>()
        for (b in breaks) {
            when (b.blockId) {
                dropId -> {
                    val no = (keepOldLen + b.offset).coerceIn(0, mergedLen.coerceAtLeast(0))
                    out[keepId to no] = b.copy(blockId = keepId, offset = no)
                }
                keepId -> {
                    val no = b.offset.coerceIn(0, mergedLen.coerceAtLeast(0))
                    out[keepId to no] = b.copy(offset = no)
                }
                else -> out[b.blockId to b.offset] = b
            }
        }
        return out.values.toList()
    }

    /**
     * 块在 splitAt 处拆成 source(前缀) + newBlockId(后缀) 时迁移 FlowBreak：
     * - offset < splitAt：留在 source 原 offset；
     * - offset > splitAt：迁到 newBlockId，offset = offset - splitAt；
     * - offset == splitAt：丢弃（前半末尾/新块开头 offset 0 都无意义）。
     * 保持顺序并按 (blockId, offset) 去重；最终由调用方用 sanitize 过滤边界/换行/对象内部/越界。
     */
    fun remapOnSplit(
        breaks: List<FlowBreak>,
        sourceBlockId: BlockId,
        newBlockId: BlockId,
        splitAt: Int
    ): List<FlowBreak> {
        val out = LinkedHashMap<Pair<BlockId, Int>, FlowBreak>()
        for (b in breaks) {
            if (b.blockId != sourceBlockId) {
                out[b.blockId to b.offset] = b
                continue
            }
            val off = b.offset
            when {
                off < splitAt -> out[sourceBlockId to off] = b
                off > splitAt -> {
                    val no = off - splitAt
                    out[newBlockId to no] = b.copy(blockId = newBlockId, offset = no)
                }
                else -> {} // off == splitAt：交界处无意义断点丢弃
            }
        }
        return out.values.toList()
    }

    /** 真正 sanitize：删不存在/非文字块、越界 clamp、去重；调用方传 article.blocks。 */
    fun sanitize(breaks: List<FlowBreak>, blocks: Map<BlockId, ContentBlock>): List<FlowBreak> {
        val out = LinkedHashMap<Pair<BlockId, Int>, FlowBreak>()
        for (b in breaks) {
            val tb = blocks[b.blockId] as? TextBlock ?: continue
            val len = tb.text.length
            // 断点只允许 1..len-1：开头/末尾无意义；贴换行或行内对象边界不强制跳段，避免幽灵空行。
            if (len <= 1) continue
            val off = b.offset
            if (off <= 0 || off >= len) continue
            if (tb.text[off - 1] == '\n' || tb.text[off] == '\n') continue
            // 行内对象边界允许断点（run 开头刚好是公式/折叠/音频时需要它防回流）；只过滤对象内部。
            if (tb.objects.any { off > it.start && off < it.end }) continue
            out[b.blockId to off] = b
        }
        return out.values.toList()
    }

    private fun sanitizeWithLen(breaks: List<FlowBreak>, blockId: BlockId, newLen: Int): List<FlowBreak> {
        val out = LinkedHashMap<Pair<BlockId, Int>, FlowBreak>()
        for (b in breaks) {
            if (b.blockId != blockId) { out[b.blockId to b.offset] = b; continue }
            val off = b.offset.coerceIn(0, newLen.coerceAtLeast(0))
            out[b.blockId to off] = b.copy(offset = off)
        }
        return out.values.toList()
    }

    /** 在指定插入偏移新增断点（去重）。 */
    fun addBreak(breaks: List<FlowBreak>, blockId: BlockId, offset: Int): List<FlowBreak> {
        val off = offset.coerceAtLeast(0)
        if (breaks.any { it.blockId == blockId && it.offset == off }) return breaks
        return breaks + FlowBreak(blockId, off)
    }
}
