package com.sideroca.shinian.core.edit

import com.sideroca.shinian.core.layout.CaretAffinity
import com.sideroca.shinian.core.layout.CaretPosition
import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.MediaBlock
import com.sideroca.shinian.core.model.TextBlock

/** 按逻辑顺序解析后的一段文字选区范围（块内 [start,end)）。 */
data class TextSelectionRange(
    val blockId: BlockId,
    val start: Int,
    val end: Int
)

/** 选中范围内一种文字颜色（color=null 表示默认字色/跟随主题正文色）。 */
data class SelectedTextColor(
    val color: Int?,
    val count: Int
) {
    val isDefault: Boolean get() = color == null
}

/** 选中范围文字颜色统计：按首次出现顺序去重，区分默认色与显式字色。 */
data class SelectionColorStats(
    val colors: List<SelectedTextColor>,
    val totalChars: Int
) {
    val hasDefault: Boolean get() = colors.any { it.isDefault }
    val customColors: List<Int> get() = colors.mapNotNull { it.color }
    val hasCustom: Boolean get() = customColors.isNotEmpty()
    val hasMultipleColors: Boolean get() = colors.size > 1
    /** 两种及以上显式颜色，或默认色与显式色混用。 */
    val isMixed: Boolean get() = colors.size > 1
}

/**
 * 跨文字流/跨媒体的选区计算：选区两端是完整 CaretPosition，但排版上可能属于不同流；
 * 逻辑顺序 Article.logicalOrder 决定复制/删除/格式化的真实先后。
 * 只有文字块上的非虚拟位置才能作为选区端点。
 */
object SelectionMath {

    fun hasSelection(article: Article, anchor: CaretPosition?, focus: CaretPosition?): Boolean {
        if (anchor == null || focus == null) return false
        if (anchor.blockId == null || focus.blockId == null) return false
        if (anchor.blockId == focus.blockId) return anchor.offsetInBlock != focus.offsetInBlock
        return orderIndex(article, anchor.blockId) != null && orderIndex(article, focus.blockId) != null
    }

    /**
     * 返回逻辑先后排序后的 (startPos, endPos)；端点不合法返回 null。
     * 同一文字流内优先按「流内 blockIds 顺序」而不是全局 logicalOrder：
     * 多条并行流时，全局顺序可能把别的流的块夹在中间，导致选区的视觉范围与逻辑范围不一致。
     */
    fun ordered(article: Article, anchor: CaretPosition, focus: CaretPosition): Pair<CaretPosition, CaretPosition>? {
        val ab = anchor.blockId ?: return null
        val fb = focus.blockId ?: return null
        if (ab == fb) {
            return if (anchor.offsetInBlock <= focus.offsetInBlock) anchor to focus else focus to anchor
        }
        val sameStream = article.streams.firstOrNull { ab in it.blockIds && fb in it.blockIds }
        if (sameStream != null) {
            val ai = sameStream.blockIds.indexOf(ab)
            val fi = sameStream.blockIds.indexOf(fb)
            if (ai >= 0 && fi >= 0 && ai != fi) {
                return if (ai < fi) anchor to focus else focus to anchor
            }
        }
        val ai = orderIndex(article, ab) ?: return null
        val fi = orderIndex(article, fb) ?: return null
        return when {
            ai < fi -> anchor to focus
            ai > fi -> focus to anchor
            else -> if (anchor.offsetInBlock <= focus.offsetInBlock) anchor to focus else focus to anchor
        }
    }

    fun textRanges(article: Article, anchor: CaretPosition, focus: CaretPosition): List<TextSelectionRange> {
        val (a, b) = ordered(article, anchor, focus) ?: return emptyList()
        val ab = a.blockId ?: return emptyList()
        val bb = b.blockId ?: return emptyList()
        val out = ArrayList<TextSelectionRange>()
        if (ab == bb) {
            val block = article.blocks[ab] as? TextBlock ?: return emptyList()
            val s = minOf(a.offsetInBlock, b.offsetInBlock).coerceIn(0, block.text.length)
            val e = maxOf(a.offsetInBlock, b.offsetInBlock).coerceIn(0, block.text.length)
            if (e > s) out.add(TextSelectionRange(ab, s, e))
            return out
        }
        // 同一文字流：只按这条流的 blockIds 顺序选，绝不把全局 logicalOrder 里夹着的别的流带进来。
        val sameStream = article.streams.firstOrNull { ab in it.blockIds && bb in it.blockIds }
        if (sameStream != null) {
            val ai = sameStream.blockIds.indexOf(ab)
            val bi = sameStream.blockIds.indexOf(bb)
            if (ai >= 0 && bi >= 0 && ai != bi) {
                val forward = ai < bi
                val startPos = if (forward) a else b
                val endPos = if (forward) b else a
                val startIdx = minOf(ai, bi)
                val endIdx = maxOf(ai, bi)
                for (i in startIdx..endIdx) {
                    val id = sameStream.blockIds[i]
                    val block = article.blocks[id] as? TextBlock ?: continue
                    val len = block.text.length
                    val s = if (i == startIdx) startPos.offsetInBlock.coerceIn(0, len) else 0
                    val e = if (i == endIdx) endPos.offsetInBlock.coerceIn(0, len) else len
                    if (e > s) out.add(TextSelectionRange(id, s, e))
                }
                return out
            }
        }
        val ai = orderIndex(article, ab) ?: return emptyList()
        val bi = orderIndex(article, bb) ?: return emptyList()
        for (i in ai..bi) {
            val id = article.logicalOrder[i]
            val block = article.blocks[id] ?: continue
            if (block !is TextBlock) continue
            val len = block.text.length
            val s: Int
            val e: Int
            when (i) {
                ai -> {
                    s = a.offsetInBlock.coerceIn(0, len)
                    e = len
                }
                bi -> {
                    s = 0
                    e = b.offsetInBlock.coerceIn(0, len)
                }
                else -> {
                    s = 0
                    e = len
                }
            }
            if (e > s) out.add(TextSelectionRange(id, s, e))
        }
        return out
    }

    /** 选区逻辑范围内包含的媒体块编号（同一文字流内部的选区不包含任何媒体）。 */
    fun mediaIds(article: Article, anchor: CaretPosition, focus: CaretPosition): List<BlockId> {
        val (a, b) = ordered(article, anchor, focus) ?: return emptyList()
        val ab = a.blockId ?: return emptyList()
        val bb = b.blockId ?: return emptyList()
        if (ab == bb) return emptyList()
        // 同一文字流内只选文字，不把全局 logicalOrder 中间夹着的媒体也删掉。
        if (article.streams.any { ab in it.blockIds && bb in it.blockIds }) return emptyList()
        val ai = orderIndex(article, ab) ?: return emptyList()
        val bi = orderIndex(article, bb) ?: return emptyList()
        val out = ArrayList<BlockId>()
        for (i in ai..bi) {
            val id = article.logicalOrder[i]
            if (article.blocks[id] is MediaBlock) out.add(id)
        }
        return out
    }

    /** 拖选区手柄跨过媒体时用：媒体在逻辑顺序里前一个文字块的末尾光标。 */
    fun caretBeforeBlock(article: Article, blockId: BlockId): CaretPosition? {
        val idx = article.logicalOrder.indexOf(blockId)
        if (idx < 0) return null
        for (i in idx - 1 downTo 0) {
            val id = article.logicalOrder[i]
            val b = article.blocks[id] as? TextBlock ?: continue
            val st = article.streams.firstOrNull { id in it.blockIds } ?: continue
            return CaretPosition(
                pageIndex = st.pageIndex,
                streamId = st.id,
                blockId = id,
                offsetInBlock = b.text.length,
                affinity = CaretAffinity.DOWNSTREAM
            )
        }
        return null
    }

    /** 拖选区手柄跨过媒体时用：媒体在逻辑顺序里后一个文字块的开头光标。 */
    fun caretAfterBlock(article: Article, blockId: BlockId): CaretPosition? {
        val idx = article.logicalOrder.indexOf(blockId)
        if (idx < 0) return null
        for (i in idx + 1 until article.logicalOrder.size) {
            val id = article.logicalOrder[i]
            val b = article.blocks[id] as? TextBlock ?: continue
            val st = article.streams.firstOrNull { id in it.blockIds } ?: continue
            return CaretPosition(
                pageIndex = st.pageIndex,
                streamId = st.id,
                blockId = id,
                offsetInBlock = 0,
                affinity = CaretAffinity.UPSTREAM
            )
        }
        return null
    }

    /**
     * 选中范围内文字颜色统计（纯 JVM）：
     * - 走与复制/删除同一份 [textRanges]，因此兼容 flow/legacy/多 block；
     * - 行内对象占位字符按该字符样式计数（不拆对象内部，避免与选区范围不一致）；
     * - 换行符不计入；颜色按首次出现顺序去重（RGB 归一为不透明，实际透明度由 TextStyle.alpha 另管）。
     */
    fun textColorStats(article: Article, anchor: CaretPosition, focus: CaretPosition): SelectionColorStats {
        val ranges = textRanges(article, anchor, focus)
        if (ranges.isEmpty()) return SelectionColorStats(emptyList(), 0)
        val counts = LinkedHashMap<Int?, Int>()
        var total = 0
        for (r in ranges) {
            val block = article.blocks[r.blockId] as? TextBlock ?: continue
            val len = block.text.length
            val s = r.start.coerceIn(0, len)
            val e = r.end.coerceIn(s, len)
            var i = s
            while (i < e) {
                val cp = Character.codePointAt(block.text, i)
                val next = (i + Character.charCount(cp)).coerceAtMost(e)
                if (cp != '\n'.code && cp != '\r'.code) {
                    val st = TextStyleOps.styleAt(block, i)
                    val key = st.color?.let { (it and 0x00FFFFFF) or (0xFF shl 24) }
                    counts[key] = (counts[key] ?: 0) + 1
                    total++
                }
                i = if (next > i) next else i + 1
            }
        }
        return SelectionColorStats(
            colors = counts.map { SelectedTextColor(it.key, it.value) },
            totalChars = total
        )
    }

    /** 选中文字颜色列表（按首次出现顺序去重；null=默认字色）。 */
    fun selectedTextColors(article: Article, anchor: CaretPosition, focus: CaretPosition): List<Int?> =
        textColorStats(article, anchor, focus).colors.map { it.color }

    private fun orderIndex(article: Article, id: BlockId): Int? =
        article.logicalOrder.indexOf(id).takeIf { it >= 0 }
}
