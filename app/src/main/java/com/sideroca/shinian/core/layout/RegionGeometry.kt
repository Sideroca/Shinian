package com.sideroca.shinian.core.layout

import kotlin.math.max
import kotlin.math.min

/**
 * 一行/一条扫描线上可用的一段 x 区间（左闭右闭、按左到右排序）。
 * 区域查询接口统一返回它，旧矩形区域退化为单段 [x0,x1]。
 */
data class XSpan(val x0: Float, val x1: Float) {
    val width: Float get() = x1 - x0
    val isValid: Boolean get() = x1 > x0 + 0.01f

    fun intersects(other: XSpan): Boolean =
        x1 > other.x0 + 0.01f && x0 < other.x1 - 0.01f

    fun intersection(other: XSpan): XSpan? {
        val l = max(x0, other.x0)
        val r = min(x1, other.x1)
        return if (r > l + 0.01f) XSpan(l, r) else null
    }
}

data class RegionBounds(
    val x0: Float,
    val x1: Float,
    val y0: Float,
    val y1: Float
)

/**
 * 文字区域几何：回答“某个 y 带/扫描线有哪些可用 x 区间”。
 * - 换行/命中/光标/插入求解只通过本接口取区间；
 * - 旧矩形实现 [RectRegionGeometry] 与旧 TextRegion 逐值等价；
 * - 轮廓实现 [ContourRegionGeometry] 允许每行宽度不同。
 */
interface RegionGeometry {
    val bounds: RegionBounds

    /** 旧语义软边界：这一行顶 y 是否还能在本区域起行。 */
    fun canStartLine(yTop: Float): Boolean

    /**
     * 行盒 [yTop, yBottom] 可用的 x 区间（升序、互不相交、已含文字↔媒体 gap）。
     * 矩形退化：canStartLine(yTop) 为真时固定返回 [bounds.x0,bounds.x1]，
     * 即使 yBottom 越过软边界（对应旧 softOverflow），保证旧行为逐行不变。
     */
    fun spansForBand(yTop: Float, yBottom: Float): List<XSpan>

    /** 单扫描线可用区间（命中/光标/虚拟行/插入锚点用）。 */
    fun spansAt(y: Float): List<XSpan>

    fun contains(x: Float, y: Float): Boolean
    fun horizontalDistance(x: Float): Float

    /** 按 y 所在区间计算横向距离；矩形实现与旧 horizontalDistance 相同。 */
    fun horizontalDistanceAt(x: Float, y: Float): Float = horizontalDistance(x)

    /** 稳定区域键：null 表示走旧矩形路径（LineBox.regionKey 兼容）。 */
    val key: String? get() = null

    /**
     * 从 fromY 起找下一个可起行 y（用于斜边/尖角连续推进）；默认无特殊推进。
     * 返回值保持 Float 精确值，不做整数/网格取整。
     */
    fun nextStartY(fromY: Float, minLineHeight: Float, minWidth: Float): Float? = null
}

/** 矩形区域：与旧 TextRegion 语义逐值等价。 */
data class RectRegionGeometry(val b: RegionBounds) : RegionGeometry {
    override val bounds: RegionBounds get() = b

    override fun canStartLine(yTop: Float): Boolean =
        b.y1 >= Float.MAX_VALUE / 4f || yTop < b.y1 - 0.5f

    override fun spansForBand(yTop: Float, yBottom: Float): List<XSpan> =
        if (canStartLine(yTop)) listOf(XSpan(b.x0, b.x1)) else emptyList()

    override fun spansAt(y: Float): List<XSpan> =
        if (y >= b.y0 - 0.5f && y < b.y1 - 0.5f) listOf(XSpan(b.x0, b.x1)) else emptyList()

    override fun contains(x: Float, y: Float): Boolean =
        y >= b.y0 - 0.5f && y < b.y1 - 0.5f && x >= b.x0 - 0.5f && x <= b.x1 + 0.5f

    override fun horizontalDistance(x: Float): Float = when {
        x < b.x0 -> b.x0 - x
        x > b.x1 -> x - b.x1
        else -> 0f
    }
}

object XSpans {
    fun intersect(a: List<XSpan>, b: List<XSpan>): List<XSpan> {
        if (a.isEmpty() || b.isEmpty()) return emptyList()
        val out = ArrayList<XSpan>()
        var i = 0
        var j = 0
        while (i < a.size && j < b.size) {
            val x = a[i]
            val y = b[j]
            val l = max(x.x0, y.x0)
            val r = min(x.x1, y.x1)
            if (r > l + 0.01f) out.add(XSpan(l, r))
            if (x.x1 < y.x1 - 0.01f) i++ else j++
        }
        return out
    }

    fun complement(occupied: List<XSpan>, x0: Float, x1: Float): List<XSpan> {
        if (x1 <= x0 + 0.01f) return emptyList()
        val sorted = occupied
            .mapNotNull { s ->
                val l = max(x0, s.x0)
                val r = min(x1, s.x1)
                if (r > l + 0.01f) XSpan(l, r) else null
            }
            .sortedBy { it.x0 }
        val merged = ArrayList<XSpan>()
        for (s in sorted) {
            val last = merged.lastOrNull()
            if (last != null && s.x0 <= last.x1 + 0.01f) {
                merged[merged.size - 1] = last.copy(x1 = max(last.x1, s.x1))
            } else {
                merged.add(s)
            }
        }
        val out = ArrayList<XSpan>()
        var cur = x0
        for (s in merged) {
            if (s.x0 > cur + 0.01f) out.add(XSpan(cur, s.x0))
            cur = max(cur, s.x1)
        }
        if (x1 > cur + 0.01f) out.add(XSpan(cur, x1))
        return out
    }

    fun nearest(spans: List<XSpan>, x: Float): XSpan? {
        if (spans.isEmpty()) return null
        return spans.minByOrNull { s -> when {
            x < s.x0 -> s.x0 - x
            x > s.x1 -> x - s.x1
            else -> 0f
        } }
    }
}
