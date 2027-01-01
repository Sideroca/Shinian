package com.sideroca.shinian.core.flow

import com.sideroca.shinian.core.layout.XSpan
import kotlin.math.abs
import kotlin.math.min

/**
 * 某个 FlowRegion 当前有效行网格：top + n*lineHeight。
 * 由 FlowLayoutEngine 按“该区域实际排版将用到的最大行高”统一产出，
 * UI/AI/FlowAnchorPlan.validate 共用同一份，不允许再用 page.baseLineHeight 另算一套。
 */
data class FlowRegionLineGrid(
    val regionId: String,
    val top: Float,
    val lineHeight: Float,
    val bottom: Float
) {
    val validLineHeight: Float get() = if (lineHeight.isFinite() && lineHeight > 0.01f) lineHeight else 13f

    fun yForRow(rowIndex: Int): Float = top + rowIndex.coerceAtLeast(0) * validLineHeight

    fun rowIndexForY(y: Float): Int =
        kotlin.math.round((y - top) / validLineHeight).toInt().coerceAtLeast(0)

    fun snapY(y: Float): Float = yForRow(rowIndexForY(y))

    /** 合法锚点行 y 数组（整行带落在区域底边内；区域比一行还矮时为空）。 */
    fun rowYs(): List<Float> {
        val lh = validLineHeight
        if (bottom <= top + 0.01f) return emptyList()
        val out = ArrayList<Float>()
        var y = top
        var guard = 0
        while (y + lh <= bottom + 0.5f && guard++ < 10_000) {
            out.add(y)
            y += lh
        }
        return out
    }
}

/** 锚点/尾部自然流 chunk：claimedByAnchor=true 表示用户锚点先认领；false 为尾部未认领自然流。 */
data class FlowChunk(
    val regionId: String,
    val anchorId: String,
    val order: Int,
    val y: Float,
    val spans: List<XSpan>,
    val lineHeight: Float = 13f,
    val claimedByAnchor: Boolean = true
)

data class FlowAnchorPlanResult(
    val chunks: List<FlowChunk>,
    val errors: List<String>
) {
    val ok: Boolean get() = errors.isEmpty()
}

object FlowAnchorPlan {
    /**
     * 无锚点 → chunks 空 + errors 空（明确走默认自然流，不是“非法”）。
     * 有锚点 → 锚点 chunk 按 order 升序在前 + 未认领区域按自然顺序追加在后；每个可写区间恰好归属一次。
     * 有错误 → chunks 为空，调用方不得静默退回自然流。
     */
    fun plan(region: FlowRegion, contentWidth: Float, lineHeight: Float = 13f): FlowAnchorPlanResult {
        val space = FlowFrameSpace.of(region, contentWidth)
        if (!space.isIdentity) return plan(space.layoutRegion, contentWidth, lineHeight)
        val errors = validate(region, contentWidth, lineHeight)
        if (region.anchors.isEmpty()) return FlowAnchorPlanResult(emptyList(), emptyList())
        if (errors.isNotEmpty()) return FlowAnchorPlanResult(emptyList(), errors)
        val sx = contentWidth / region.referenceWidth.coerceAtLeast(1f)
        val b = region.bounds ?: return FlowAnchorPlanResult(emptyList(), listOf("区域无几何"))

        // 把锚点按所在行分组（y 近似相同视为同一行）
        val sortedByY = region.anchors.sortedBy { it.y }
        val rowGroups = ArrayList<MutableList<FlowAnchor>>()
        for (a in sortedByY) {
            val last = rowGroups.lastOrNull()
            if (last != null && abs(last[0].y - a.y) <= 1f) last.add(a) else rowGroups.add(mutableListOf(a))
        }
        // 每行内按 x 切分互不重叠区间；记录每个锚点的 interval
        data class Interval(val y: Float, val x0: Float, val x1: Float)
        val intervalByAnchor = HashMap<String, Interval>()
        val claimed = ArrayList<Pair<Float, XSpan>>()
        for (group in rowGroups) {
            val rowY = group.map { it.y }.average().toFloat()
            val band = bandSpans(region, rowY, lineHeight, sx)
            if (band.isEmpty()) continue
            val byX = group.sortedBy { it.x }
            for (i in byX.indices) {
                val a = byX[i]
                val ax = a.x * sx
                val sp = band.firstOrNull { ax >= it.x0 - 0.5f && ax <= it.x1 + 0.5f } ?: continue
                val nextX = byX.getOrNull(i + 1)?.x?.times(sx)
                val right = if (nextX != null && nextX > ax + 0.01f) min(sp.x1, nextX) else sp.x1
                if (right > ax + 0.01f) {
                    val iv = Interval(rowY, ax, right)
                    intervalByAnchor[a.id] = iv
                    claimed.add(rowY to XSpan(ax, right))
                }
            }
        }
        val out = ArrayList<FlowChunk>()
        val anchorsById = region.anchors.associateBy { it.id }
        for (a in region.anchors.sortedWith(compareBy<FlowAnchor>({ it.order }, { it.id }))) {
            val iv = intervalByAnchor[a.id] ?: continue
            // 同一行若后续还有锚点区间重叠，已被切分保证不重叠
            out.add(FlowChunk(region.id, a.id, a.order, iv.y, listOf(XSpan(iv.x0, iv.x1)), lineHeight, true))
        }
        // 尾部自然流：按 lineHeight 网格扫全区域，扣除锚点已认领区间
        var y = b.top
        var naturalIdx = 0
        var guard = 0
        var maxOrder = region.anchors.maxOfOrNull { it.order } ?: 0
        // 固定区域：整行带必须落在区域底边内（与 validate 的 y+lineHeight<=bottom 一致），不生成超界自然尾行。
        while (y + lineHeight <= b.bottom + 0.5f && y < b.bottom - 0.01f && guard++ < 10_000) {
            val band = bandSpans(region, y, lineHeight, sx)
            val remain = ArrayList<XSpan>()
            for (sp in band) {
                var pieces = listOf(sp)
                for ((cy, cs) in claimed) {
                    // 只扣与当前自然行带 [y,y+lineHeight) 真正纵向相交的锚点区间；相邻行不算重叠
                    if (cy >= y + lineHeight - 0.01f || cy + lineHeight <= y + 0.01f) continue
                    val np = ArrayList<XSpan>()
                    for (pc in pieces) {
                        if (cs.x1 <= pc.x0 + 0.01f || cs.x0 >= pc.x1 - 0.01f) { np.add(pc); continue }
                        if (cs.x0 > pc.x0 + 0.01f) np.add(XSpan(pc.x0, cs.x0))
                        if (cs.x1 < pc.x1 - 0.01f) np.add(XSpan(cs.x1, pc.x1))
                    }
                    pieces = np
                }
                remain.addAll(pieces)
            }
            if (remain.isNotEmpty()) {
                out.add(FlowChunk(region.id, "natural_${naturalIdx++}", ++maxOrder, y, remain, lineHeight, false))
            }
            y += lineHeight
        }
        return FlowAnchorPlanResult(out, emptyList())
    }

    /** 兼容旧调用：只返回全部计划 chunk（调用方需用 plan().errors 判断合法性）。 */
    fun chunks(region: FlowRegion, contentWidth: Float): List<FlowChunk> =
        plan(region, contentWidth, 13f).chunks

    /** 加载/存档用结构校验：不依赖 contentWidth/lineHeight；布局行带校验仍走 validate/plan。 */
    fun validateStructure(region: FlowRegion): List<String> {
        val errors = ArrayList<String>()
        if (region.anchors.isEmpty()) return errors
        val ids = HashSet<String>()
        val orders = HashSet<Int>()
        for (a in region.anchors) {
            if (a.id.isBlank()) errors.add("锚点 id 为空")
            if (!ids.add(a.id)) errors.add("重复锚点 id: ${a.id}")
            if (!orders.add(a.order)) errors.add("重复锚点 order: ${a.order}")
            if (a.regionId != region.id) errors.add("锚点 ${a.id} regionId 不匹配")
            if (!a.x.isFinite() || !a.y.isFinite()) errors.add("锚点 ${a.id} 坐标非有限值")
            else if (!FlowRegionGeometry.contains(region, a.x, a.y, 1f)) errors.add("锚点 ${a.id} 在区域外/洞内")
        }
        return errors
    }

    /** 用给定 lineHeight 构造该 region 的行网格（top/bottom 取 region 几何）。 */
    fun gridFor(region: FlowRegion, lineHeight: Float): FlowRegionLineGrid {
        val b = region.bounds
        return FlowRegionLineGrid(
            regionId = region.id,
            top = b?.top ?: 0f,
            lineHeight = lineHeight,
            bottom = b?.bottom ?: 0f
        )
    }

    /** UI/AI 放置锚点时吸附到当前行网格（与 validate 的 b.top + n*lineHeight 规则一致）。 */
    fun rowIndexForY(region: FlowRegion, y: Float, lineHeight: Float): Int {
        val b = region.bounds ?: return 0
        if (lineHeight <= 0.01f) return 0
        return kotlin.math.round((y - b.top) / lineHeight).toInt().coerceAtLeast(0)
    }

    fun snapY(region: FlowRegion, y: Float, lineHeight: Float): Float {
        val b = region.bounds ?: return y
        if (lineHeight <= 0.01f) return y
        val idx = rowIndexForY(region, y, lineHeight)
        return b.top + idx * lineHeight
    }

    /** 任意流向：页面锚点坐标 → frame 流坐标 (u,v)（横向流 v 即行；竖排 v 为列）。 */
    fun anchorToFlow(region: FlowRegion, contentWidth: Float, anchor: FlowAnchor): FlowPoint? {
        val space = FlowFrameSpace.of(region, contentWidth)
        val sx = contentWidth / region.referenceWidth.coerceAtLeast(0.01f)
        return space.pageToFlow(anchor.x * sx, anchor.y)
    }

    fun rowIndexForPoint(region: FlowRegion, contentWidth: Float, lineHeight: Float, pageX: Float, pageY: Float): Int {
        val space = FlowFrameSpace.of(region, contentWidth)
        val f = space.pageToFlow(pageX, pageY) ?: return 0
        val b = space.layoutRegion.bounds ?: return 0
        if (lineHeight <= 0.01f) return 0
        return kotlin.math.round((f.y - b.top) / lineHeight).toInt().coerceAtLeast(0)
    }

    /** 任意流向：把页面点吸附到该 region 当前有效行/列网格（v 方向），返回页面坐标。 */
    fun snapAnchorPoint(
        region: FlowRegion, contentWidth: Float, lineHeight: Float, pageX: Float, pageY: Float
    ): FlowPoint? {
        val space = FlowFrameSpace.of(region, contentWidth)
        val f = space.pageToFlow(pageX, pageY) ?: return null
        if (lineHeight <= 0.01f) return FlowPoint(pageX, pageY)
        val b = space.layoutRegion.bounds ?: return FlowPoint(pageX, pageY)
        val idx = kotlin.math.round((f.y - b.top) / lineHeight).toInt().coerceAtLeast(0)
        return space.flowToPage(f.x, b.top + idx * lineHeight)
    }

    fun validate(region: FlowRegion, contentWidth: Float, lineHeight: Float = 13f): List<String> {
        val space = FlowFrameSpace.of(region, contentWidth)
        if (!space.isIdentity) return validate(space.layoutRegion, contentWidth, lineHeight)
        val errors = ArrayList<String>()
        if (region.anchors.isEmpty()) return errors
        val ids = HashSet<String>()
        val orders = HashSet<Int>()
        val sx = contentWidth / region.referenceWidth.coerceAtLeast(1f)
        val b = region.bounds
        if (b == null) { errors.add("区域无几何"); return errors }
        for (a in region.anchors) {
            if (a.regionId != region.id) errors.add("锚点 ${a.id} regionId 不匹配")
            if (!ids.add(a.id)) errors.add("重复锚点 id: ${a.id}")
            if (!orders.add(a.order)) errors.add("重复锚点 order: ${a.order}")
            if (a.y < b.top - 0.01f || a.y + lineHeight > b.bottom + 0.5f) {
                errors.add("锚点 ${a.id} 行带超出区域上下边界")
                continue
            }
            // 锚点行必须落在统一自然行网格 b.top + n*lineHeight 上，避免与自然流行带纵向错位重叠
            val gridPos = (a.y - b.top) / lineHeight
            if (abs(gridPos - kotlin.math.round(gridPos)) > 0.05f) {
                errors.add("锚点 ${a.id} 未对齐行网格（y 应为区域顶+整数倍行高）")
            }
            val band = bandSpans(region, a.y, lineHeight, sx)
            val ax = a.x * sx
            if (band.none { ax >= it.x0 - 0.5f && ax <= it.x1 - 0.01f }) {
                errors.add("锚点 ${a.id} 不在整行可写 span 内（洞/区域外/贴右缘）")
            }
        }
        // 同一行 x 不能重复（同 x 无法切分区间）；不同锚点行带不能纵向重叠
        val byY = region.anchors.sortedBy { it.y }
        var i = 0
        var prevRowY: Float? = null
        while (i < byY.size) {
            var j = i + 1
            while (j < byY.size && abs(byY[j].y - byY[i].y) <= 1f) j++
            val row = byY.subList(i, j).sortedBy { it.x }
            for (k in 1 until row.size) {
                if (abs(row[k].x - row[k - 1].x) <= 0.01f) errors.add("同行锚点 ${row[k - 1].id}/${row[k].id} x 重复")
            }
            val rowY = row.map { it.y }.average().toFloat()
            prevRowY?.let { py ->
                if (py + lineHeight > rowY + 0.01f) {
                    errors.add("锚点行带纵向重叠: y=${py} 与 y=${rowY}（行高 $lineHeight）")
                }
            }
            prevRowY = rowY
            i = j
        }
        return errors
    }

    private fun bandSpans(region: FlowRegion, yTop: Float, lineHeight: Float, sx: Float): List<XSpan> {
        val b = region.bounds ?: return emptyList()
        val y0 = yTop.coerceIn(b.top, b.bottom)
        val y1 = (yTop + lineHeight).coerceIn(b.top, b.bottom)
        if (y1 <= y0 + 0.01f) return emptyList()
        val eps = ((y1 - y0) * 0.02f).coerceAtLeast(0.001f)
        // 收集整行带内所有多边形顶点 y（外环+洞）与边界/分段中点：线性边的宽度变化极值在顶点 y 处，
        // 比只采 3 条线更不容易漏掉窄洞/斜边收窄。
        val keyYs = sortedSetOf<Float>()
        keyYs.add((y0 + eps).coerceAtMost(y1 - 0.0005f))
        keyYs.add(((y0 + y1) / 2f).coerceIn(y0, y1))
        keyYs.add((y1 - eps).coerceAtLeast(y0 + 0.0005f))
        for (ring in region.rings) {
            for (pt in ring.points) {
                if (pt.y > y0 + 0.0001f && pt.y < y1 - 0.0001f) keyYs.add(pt.y)
            }
        }
        val base = keyYs.toList()
        for (i in 0 until base.size - 1) {
            val a = base[i]; val b = base[i + 1]
            if (b - a > 0.002f) keyYs.add((a + b) * 0.5f)
        }
        val samples = keyYs.toList()
        var acc: List<XSpan>? = null
        for (sy in samples) {
            val sp = FlowRegionGeometry.spansAt(region, sy, sx)
            acc = if (acc == null) sp else com.sideroca.shinian.core.layout.XSpans.intersect(acc, sp)
            if (acc!!.isEmpty()) return emptyList()
        }
        return acc ?: emptyList()
    }
}
