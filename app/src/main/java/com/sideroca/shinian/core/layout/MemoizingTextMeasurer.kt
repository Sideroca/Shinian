package com.sideroca.shinian.core.layout

import com.sideroca.shinian.core.edit.EditorPerfCounters
import com.sideroca.shinian.core.model.TextStyle

/**
 * 无损测量缓存包装：同字号/样式/码点的 TextMetrics 直接复用，降低长文本每次重排的
 * Paint.measureText/fontMetrics 调用量（不改变任何画质/字体渲染）。
 * 有界 LRU 防止内存无限增长。
 */
class MemoizingTextMeasurer(
    private val delegate: TextMeasurer,
    maxEntries: Int = 16_384
) : TextMeasurer {
    private data class MeasureKey(val codePoint: Int, val fontSizeBits: Int, val style: TextStyle)
    private data class BaseKey(val fontSizeBits: Int)

    private val limit = maxEntries.coerceAtLeast(64)
    private val measureCache = object : LinkedHashMap<MeasureKey, TextMetrics>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<MeasureKey, TextMetrics>?): Boolean =
            size > limit
    }
    private val baseCache = object : LinkedHashMap<BaseKey, TextMetrics>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<BaseKey, TextMetrics>?): Boolean =
            size > limit
    }

    override fun base(fontSizePx: Float): TextMetrics {
        val key = BaseKey(fontSizePx.toRawBits())
        val cached = baseCache[key]
        if (cached != null) {
            if (EditorPerfCounters.enabled) EditorPerfCounters.baseMeasureHits++
            return cached
        }
        if (EditorPerfCounters.enabled) EditorPerfCounters.baseMeasureMisses++
        val fresh = delegate.base(fontSizePx)
        baseCache[key] = fresh
        return fresh
    }

    override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle): TextMetrics {
        val key = MeasureKey(codePoint, fontSizePx.toRawBits(), style)
        val cached = measureCache[key]
        if (cached != null) {
            if (EditorPerfCounters.enabled) EditorPerfCounters.measureHits++
            return cached
        }
        if (EditorPerfCounters.enabled) {
            EditorPerfCounters.measureCalls++
            EditorPerfCounters.measureMisses++
        }
        val fresh = delegate.measure(codePoint, fontSizePx, style)
        measureCache[key] = fresh
        return fresh
    }
}
