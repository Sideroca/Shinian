package com.sideroca.shinian.core.flow

import com.sideroca.shinian.core.layout.XSpan

/** 锚点派生的流动 chunk（仅记录本区从锚点开始的可见 span；空 anchors 返回空列表=调用方走默认自然流）。 */
data class FlowChunk(
    val anchorId: String,
    val order: Int,
    val y: Float,
    val spans: List<XSpan>
)

object FlowAnchorPlan {
    /**
     * 无锚点 → 空列表（默认自然流：左上起、右下止、每行左→右、行上→下）。
     * 有锚点 → 按 order 升序生成 chunk；同 order 用 id 稳定；锚点必须在区域内可写 span 上。
     */
    fun chunks(region: FlowRegion, contentWidth: Float): List<FlowChunk> {
        if (region.anchors.isEmpty()) return emptyList()
        val sx = contentWidth / region.referenceWidth.coerceAtLeast(1f)
        val b = region.bounds ?: return emptyList()
        val out = ArrayList<FlowChunk>()
        for (a in region.anchors.sortedWith(compareBy<FlowAnchor>({ it.order }, { it.id }))) {
            val y = a.y.coerceIn(b.top + 0.001f, (b.bottom - 0.001f).coerceAtLeast(b.top + 0.001f))
            val raw = FlowRegionGeometry.spansAt(region, y, sx)
            if (raw.isEmpty()) continue
            val ax = a.x * sx
            val hit = raw.firstOrNull { ax >= it.x0 - 0.5f && ax <= it.x1 + 0.5f } ?: continue
            // 从锚点 x 开始向右：本行 chunk 只消费锚点右侧可用部分；左侧留给别的锚点/默认流之外的空白
            val startX = ax.coerceIn(hit.x0, hit.x1)
            if (hit.x1 - startX <= 0.01f) continue
            out.add(FlowChunk(a.id, a.order, y, listOf(XSpan(startX, hit.x1))))
        }
        return out
    }

    /** 校验锚点是否合法：必须落在区域外轮廓内（洞不算）且至少能命中一个 span；返回错误列表。 */
    fun validate(region: FlowRegion, contentWidth: Float): List<String> {
        val errors = ArrayList<String>()
        if (region.anchors.isEmpty()) return errors
        val ids = HashSet<String>()
        val orders = HashSet<Int>()
        val sx = contentWidth / region.referenceWidth.coerceAtLeast(1f)
        val b = region.bounds
        if (b == null) {
            errors.add("区域无几何")
            return errors
        }
        for (a in region.anchors) {
            if (a.regionId != region.id) errors.add("锚点 ${a.id} regionId 不匹配")
            if (!ids.add(a.id)) errors.add("重复锚点 id: ${a.id}")
            if (!orders.add(a.order)) errors.add("重复锚点 order: ${a.order}")
            val y = a.y.coerceIn(b.top + 0.001f, (b.bottom - 0.001f).coerceAtLeast(b.top + 0.001f))
            val spans = FlowRegionGeometry.spansAt(region, y, sx)
            val ax = a.x * sx
            if (spans.none { ax >= it.x0 - 0.5f && ax < it.x1 - 0.01f }) {
                errors.add("锚点 ${a.id} 不在区域可写 span 内（洞/区域外/越靠右缘没有可写宽度）")
            }
        }
        return errors
    }
}
