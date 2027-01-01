package com.sideroca.shinian.core.flow

import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.ContentBlock
import com.sideroca.shinian.core.model.TextBlock

/** FlowBreak 与文本编辑同步维护（和媒体 anchor 同级别；不是光标提示）。 */
object FlowBreakMaintenance {
    fun afterEdit(
        breaks: List<FlowBreak>, blockId: BlockId,
        start: Int, end: Int, insertedLen: Int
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
                off == s -> if (e == s) s + insertedLen else s // 断点处插入留在插入前；删到断点则保留边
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
        var cur = breaks
        // 从后往前删，避免偏移连锁
        for (r in ranges.sortedByDescending { it.first }) cur = afterEdit(cur, blockId, r.first, r.last + 1, 0)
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

    /** 真正 sanitize：删不存在/非文字块、越界 clamp、去重；调用方传 article.blocks。 */
    fun sanitize(breaks: List<FlowBreak>, blocks: Map<BlockId, ContentBlock>): List<FlowBreak> {
        val out = LinkedHashMap<Pair<BlockId, Int>, FlowBreak>()
        for (b in breaks) {
            val tb = blocks[b.blockId] as? TextBlock ?: continue
            val off = b.offset.coerceIn(0, tb.text.length)
            out[b.blockId to off] = b.copy(offset = off)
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
