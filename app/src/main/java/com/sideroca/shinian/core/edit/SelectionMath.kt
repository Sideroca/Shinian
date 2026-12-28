package com.sideroca.shinian.core.edit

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

    /** 返回逻辑先后排序后的 (startPos, endPos)；端点不合法返回 null。 */
    fun ordered(article: Article, anchor: CaretPosition, focus: CaretPosition): Pair<CaretPosition, CaretPosition>? {
        val ab = anchor.blockId ?: return null
        val fb = focus.blockId ?: return null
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

    /** 选区逻辑范围内包含的媒体块编号。 */
    fun mediaIds(article: Article, anchor: CaretPosition, focus: CaretPosition): List<BlockId> {
        val (a, b) = ordered(article, anchor, focus) ?: return emptyList()
        val ab = a.blockId ?: return emptyList()
        val bb = b.blockId ?: return emptyList()
        val ai = orderIndex(article, ab) ?: return emptyList()
        val bi = orderIndex(article, bb) ?: return emptyList()
        val out = ArrayList<BlockId>()
        for (i in ai..bi) {
            val id = article.logicalOrder[i]
            if (article.blocks[id] is MediaBlock) out.add(id)
        }
        return out
    }

    private fun orderIndex(article: Article, id: BlockId): Int? =
        article.logicalOrder.indexOf(id).takeIf { it >= 0 }
}
