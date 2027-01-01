package com.sideroca.shinian.core.layout

import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.InlineObject
import com.sideroca.shinian.core.model.TextBlock
import com.sideroca.shinian.core.model.TextStyle

/**
 * 只读文本块索引（纯 JVM、无损优化）：
 * - 规范有序且不重叠的 spans/objects 走前缀起点二分，避免每个字符线性扫全部区间；
 * - 非规范数据（乱序/重叠）仍走原始线性合并逻辑，结果与原实现完全一致。
 */
class BlockTextIndex(val block: TextBlock) {
    private val spans = block.spans
    /** 该块是否存在任何手动纸底区间（渲染纸底前可先据此跳过逐字扫描）。 */
    val hasManualPaper: Boolean = spans.any { it.style.paperColor != null }
    private val objects = block.objects
    private val canonicalSpans: Boolean
    private val canonicalObjects: Boolean
    private val spanStarts: IntArray
    private val spanStyles: List<TextStyle>
    private val objectStarts: IntArray

    init {
        var ok = true
        var prevEnd = Int.MIN_VALUE
        for (sp in spans) {
            if (sp.start >= sp.end || sp.start < prevEnd) { ok = false; break }
            prevEnd = sp.end
        }
        canonicalSpans = ok && spans.isNotEmpty()
        if (canonicalSpans) {
            spanStarts = IntArray(spans.size) { spans[it].start }
            spanStyles = spans.map { EMPTY_STYLE.merged(it.style) }
        } else {
            spanStarts = IntArray(0)
            spanStyles = emptyList()
        }
        var objOk = true
        var prevObjEnd = Int.MIN_VALUE
        for (o in objects) {
            if (o.start >= o.end || o.start < prevObjEnd) { objOk = false; break }
            prevObjEnd = o.end
        }
        canonicalObjects = objOk && objects.isNotEmpty()
        objectStarts = if (canonicalObjects) IntArray(objects.size) { objects[it].start } else IntArray(0)
    }

    fun styleAt(offset: Int): TextStyle {
        if (canonicalSpans) {
            val idx = upperBound(spanStarts, offset) - 1
            if (idx >= 0 && offset < spans[idx].end) return spanStyles[idx]
            return EMPTY_STYLE
        }
        if (spans.isEmpty()) return EMPTY_STYLE
        var st = EMPTY_STYLE
        for (sp in spans) {
            if (offset >= sp.start && offset < sp.end) st = st.merged(sp.style)
        }
        return st
    }

    fun objectAt(offset: Int): InlineObject? {
        if (canonicalObjects) {
            val idx = upperBound(objectStarts, offset) - 1
            if (idx >= 0 && offset < objects[idx].end) return objects[idx]
            return null
        }
        if (objects.isEmpty()) return null
        return objects.firstOrNull { offset >= it.start && offset < it.end }
    }

    private fun upperBound(starts: IntArray, key: Int): Int {
        var lo = 0
        var hi = starts.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (starts[mid] <= key) lo = mid + 1 else hi = mid
        }
        return lo
    }

    companion object {
        private val EMPTY_STYLE = TextStyle()
    }
}

/** 单次布局内按块复用索引（同一 BlockId 的不可变块实例复用，避免每行重建）。 */
internal class TextBlockIndexCache {
    private val cache = HashMap<BlockId, BlockTextIndex>()
    fun indexOf(block: TextBlock): BlockTextIndex {
        val cached = cache[block.id]
        if (cached != null && cached.block === block) return cached
        val fresh = BlockTextIndex(block)
        cache[block.id] = fresh
        return fresh
    }
}
