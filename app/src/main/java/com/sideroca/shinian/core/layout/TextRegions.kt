package com.sideroca.shinian.core.layout

import com.sideroca.shinian.core.model.StreamAnchor
import kotlin.math.abs
import kotlin.math.max

/** 媒体在页内的固定矩形。 */
data class MediaRect(
    val x0: Float,
    val y0: Float,
    val x1: Float,
    val y1: Float
)

/** 一块可写文字区域（区域只由媒体几何产生，与文字内容无关）。 */
data class TextRegion(
    val x0: Float,
    val x1: Float,
    val y0: Float,
    val y1: Float,
    /** 仅用于落光标的右缘窄缝/零宽槽；不接管已有真实文字流的区域分配（用户在其中输入后靠 home 保持）。 */
    val caretOnly: Boolean = false,
    /** 区域几何查询接口；默认是旧矩形退化实现（与四元组逐值等价）。 */
    val geometry: RegionGeometry = RectRegionGeometry(RegionBounds(x0, x1, y0, y1)),
    /** 稳定区域键；null = 旧矩形路径（兼容旧 LineBox/hitTest）。 */
    val key: String? = null
) {
    val width: Float get() = x1 - x0
    val height: Float get() = y1 - y0
    val bottom: Float get() = y1

    fun coversY(y: Float): Boolean = y >= y0 - 0.5f && y < y1 - 0.5f
    fun coversPoint(x: Float, y: Float): Boolean =
        coversY(y) && x >= x0 - 0.5f && x <= x1 + 0.5f

    fun spansAt(y: Float): List<XSpan> = geometry.spansAt(y)
    fun spansForBand(yTop: Float, yBottom: Float): List<XSpan> = geometry.spansForBand(yTop, yBottom)
    fun distanceTo(x: Float, y: Float): Float = geometry.horizontalDistanceAt(x, y)
}

/**
 * 终局区域几何（纯计算）。
 * 规则与现行交互一致：横向只分左/中/右；多媒体的缝够宽可成中区；
 * 媒体下方整行；短媒体后空白自然扩展；太窄缝不成区；区域高度是软边界由排版处理。
 */
object TextRegions {

    fun compute(
        media: List<MediaRect>,
        contentWidth: Float,
        minTextWidth: Float,
        pad: Float,
        verticalPad: Float = 0f
    ): List<TextRegion> {
        if (contentWidth <= 0f) return emptyList()
        if (media.isEmpty()) return listOf(TextRegion(0f, contentWidth, 0f, Float.MAX_VALUE))
        val cw = contentWidth
        val safePad = pad.coerceAtLeast(0f)
        val minW = minTextWidth.coerceAtLeast(1f)

        val ys = sortedSetOf(0f)
        var maxBottom = 0f
        for (m in media) {
            val a = m.y0.coerceAtLeast(0f)
            val b = m.y1.coerceAtLeast(a)
            ys.add(a); ys.add(b)
            if (b > maxBottom) maxBottom = b
        }
        val bounds = ys.toList()
        val slabs = ArrayList<TextRegion>()
        for (i in 0 until bounds.size - 1) {
            val y0 = bounds[i]
            val y1 = bounds[i + 1]
            if (y1 <= y0 + 0.01f) continue
            val midY = (y0 + y1) / 2f
            val active = media.filter { it.y0 <= midY + 0.01f && it.y1 > midY - 0.01f }
            if (active.isEmpty()) {
                val vp = if (y0 > 0.5f) verticalPad.coerceAtLeast(0f) else 0f
                val ry0 = (y0 + vp).coerceAtMost(y1)
                if (y1 > ry0 + 0.01f) slabs.add(TextRegion(0f, cw, ry0, y1))
                continue
            }
            val occupied = ArrayList<Pair<Float, Float>>()
            for (m in active) {
                val a = (m.x0 - safePad).coerceIn(0f, cw)
                val b = (m.x1 + safePad).coerceIn(0f, cw)
                if (b > a + 0.01f) occupied.add(a to b)
            }
            occupied.sortBy { it.first }
            val merged = ArrayList<Pair<Float, Float>>()
            for (o in occupied) {
                if (merged.isEmpty() || o.first > merged.last().second + 0.01f) {
                    merged.add(o)
                } else {
                    val last = merged.removeAt(merged.size - 1)
                    merged.add(last.first to max(last.second, o.second))
                }
            }
            var cur = 0f
            for (seg in merged) {
                if (seg.first - cur >= minW) slabs.add(TextRegion(cur, seg.first, y0, y1))
                cur = max(cur, seg.second)
            }
            val tailW = cw - cur
            val coversWholeRow = merged.size == 1 && merged[0].first <= 0.01f && merged[0].second >= cw - 0.01f
            if (tailW > 0.01f) {
                // 右侧尾部狭缝：即使宽度小于 minTextWidth 也保留可落光标的右区；
                // 媒体在屏幕最右边时，点它右侧的狭缝/右内边距也要能把光标放到媒体右边。
                slabs.add(TextRegion(cur, cw, y0, y1, caretOnly = tailW < minW))
            } else if (tailW >= -0.01f && !coversWholeRow && merged.isNotEmpty()) {
                // 媒体已贴到内容右边缘（无剩余像素）：保留一个零宽右侧光标槽，供右内边距点击使用；
                // 满宽媒体（整行铺满 x=0..cw）除外，遵守“满宽媒体左右不再塞文字”。
                slabs.add(TextRegion(cw, cw, y0, y1, caretOnly = true))
            }
        }
        if (maxBottom > 0f) {
            slabs.add(TextRegion(0f, cw, maxBottom + verticalPad.coerceAtLeast(0f), Float.MAX_VALUE))
        }

        // 合并上下相邻且左右边界一致的区域：同一列家族是一条可连续向下的区域。
        val out = ArrayList<TextRegion>()
        for (r in slabs) {
            val last = out.lastOrNull()
            if (last != null &&
                abs(last.x0 - r.x0) < 0.5f &&
                abs(last.x1 - r.x1) < 0.5f &&
                abs(last.y1 - r.y0) < 0.5f &&
                last.caretOnly == r.caretOnly &&
                last.y1 < Float.MAX_VALUE / 2f
            ) {
                out[out.size - 1] = TextRegion(last.x0, last.x1, last.y0, r.y1, last.caretOnly)
            } else {
                out.add(r)
            }
        }
        return out.sortedWith(compareBy<TextRegion>({ it.y0 }, { it.x0 }))
    }

    /** 某高度上覆盖它的所有区域（从左到右）。 */
    fun regionsAt(regions: List<TextRegion>, y: Float): List<TextRegion> =
        regions.filter { it.coversY(y) }.sortedBy { it.x0 }

    /**
     * 把文字流的页内锚点解析成它所属的区域。
     * 优先选同一纵向带里横向距离最近的区域；若锚点落在媒体占据的高度且没有区域，则选最近区域。
     * 这样右流锚点 x 靠右，就会稳定落在右区；下方流锚点 y 选在媒体底边之下，会落在整行区。
     */
    fun pickRegion(regions: List<TextRegion>, anchor: StreamAnchor): TextRegion? {
        if (regions.isEmpty()) return null
        val atY = regions.filter { it.coversY(anchor.y) }
        if (atY.isNotEmpty()) {
            return atY.minByOrNull { it.distanceTo(anchor.x, anchor.y) }
        }
        return regions.minByOrNull { region ->
            val dy = when {
                anchor.y < region.y0 -> region.y0 - anchor.y
                anchor.y > region.y1 -> anchor.y - region.y1
                else -> 0f
            }
            dy * 1000f + region.distanceTo(anchor.x, anchor.y)
        }
    }

    private fun horizontalDistance(x: Float, r: TextRegion): Float = when {
        x < r.x0 -> r.x0 - x
        x > r.x1 -> x - r.x1
        else -> 0f
    }
}
