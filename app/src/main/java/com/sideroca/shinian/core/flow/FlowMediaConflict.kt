package com.sideroca.shinian.core.flow

import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.MediaPlacement

/** 媒体与手画文字区域重叠检测：只报告冲突，绝不自动挪媒体/改文字。 */
object FlowMediaConflict {
    data class Hit(val regionId: String, val blockId: BlockId, val pageIndex: Int)

    fun find(regions: List<FlowRegion>, placements: Map<BlockId, MediaPlacement>, contentWidth: Float): List<Hit> {
        val out = ArrayList<Hit>()
        for (r in regions) {
            val sx = contentWidth / r.referenceWidth.coerceAtLeast(1f)
            val pts = r.rings.flatMap { it.points }
            if (pts.isEmpty()) continue
            for ((id, pl) in placements) {
                if (pl.pageIndex != r.pageIndex) continue
                val l = pl.x; val t = pl.y; val rr = pl.x + pl.occupancyWidth; val b = pl.y + pl.occupancyHeight
                var hit = false
                // 媒体占位框四角在区域内 / 区域顶点在媒体框内 / 采样线相交
                for ((cx, cy) in listOf(l to t, rr to t, rr to b, l to b)) {
                    if (FlowRegionGeometry.contains(r, cx, cy, sx)) { hit = true; break }
                }
                if (!hit) {
                    for (p in pts) {
                        if (p.x * sx in l..rr && p.y in t..b) { hit = true; break }
                    }
                }
                if (!hit) {
                    var y = t
                    val step = ((b - t) / 16f).coerceAtLeast(1f)
                    while (y <= b && !hit) {
                        for (sp in FlowRegionGeometry.spansAt(r, y, sx)) {
                            if (sp.x1 > l + 0.01f && sp.x0 < rr - 0.01f) { hit = true; break }
                        }
                        y += step
                    }
                }
                if (hit) out.add(Hit(r.id, id, r.pageIndex))
            }
        }
        return out
    }
}
