package com.sideroca.shinian.core.flow

import com.sideroca.shinian.core.layout.XSpan
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** 页内内容坐标点：x 为当前内容宽度下的像素坐标（换宽时由 referenceWidth 缩放），y 为页面内容 y。 */
data class FlowPoint(val x: Float, val y: Float)

data class FlowRing(val points: List<FlowPoint>)

/** 手画区域/顶点上的因果编号：数字越大 = 因果上越靠后（果）。 */
data class FlowMarker(
    val id: String,
    val x: Float,
    val y: Float,
    val number: Int,
    /** 吸附到的顶点下标（-1 = 不在顶点上，区域自由标记）。 */
    val vertexIndex: Int = -1
)

/** 显式段内跳段断点：保证 run N 开头输入的新字留在 run N，不因前一段有余宽回流；不是 runIndex 持久化。 */
data class FlowBreak(val blockId: com.sideroca.shinian.core.model.BlockId, val offset: Int)

/** 可选流动锚点：只在用户主动摆放时覆盖区域默认的“左上→右下”自然流。order 小先大后。 */
data class FlowAnchor(
    val id: String,
    val regionId: String,
    val x: Float,
    val y: Float,
    val order: Int
)

enum class FlowRegionMode { INDEPENDENT, CHAINED }

/** 显式可选流向预设；null/默认永远是横排左上→右下，绝不默认竖排右上。 */
enum class FlowFramePreset {
    HORIZONTAL_LTR,
    /** 竖排左起：每列上→下，列左→右。 */
    VERTICAL_LTR,
    /** 古式竖排：每列上→下，列右→左。 */
    VERTICAL_RTL,
    /** 任意角度倾斜（可带 shear 剪切）。 */
    ANGLED,
    /** 沿中心线 path 的圆柱/弯曲 ribbon。 */
    RIBBON
}

/**
 * FlowRegion 可选的流向描述（可序列化 spec；数学层由 FlowFrame/FlowRibbonPath 负责）。
 * - preset=HORIZONTAL_LTR 且 angle/shear/origin=0 时等价旧默认横排；
 * - origin 用当前内容坐标（与 rings 的 referenceWidth 缩放一致）；
 * - ribbonCenterline 是页面内容坐标折线，gyphFollowPath=true 时字形跟随切线旋转。
 */
data class FlowFrameSpec(
    val preset: FlowFramePreset = FlowFramePreset.HORIZONTAL_LTR,
    val angleDeg: Float = 0f,
    val shearDeg: Float = 0f,
    val originX: Float = 0f,
    val originY: Float = 0f,
    val ribbonCenterline: List<FlowPoint> = emptyList(),
    val ribbonWidth: Float = 0f,
    val glyphFollowPath: Boolean = false
) {
    val isDefaultHorizontal: Boolean
        get() = preset == FlowFramePreset.HORIZONTAL_LTR &&
            abs(angleDeg) < 1e-4f && abs(shearDeg) < 1e-4f &&
            abs(originX) < 1e-4f && abs(originY) < 1e-4f
    val isVertical: Boolean
        get() = preset == FlowFramePreset.VERTICAL_LTR || preset == FlowFramePreset.VERTICAL_RTL

    companion object {
        val HORIZONTAL_LTR = FlowFrameSpec()
        fun verticalLtr() = FlowFrameSpec(preset = FlowFramePreset.VERTICAL_LTR)
        fun verticalRtl() = FlowFrameSpec(preset = FlowFramePreset.VERTICAL_RTL)
        fun angled(angleDeg: Float, shearDeg: Float = 0f, origin: FlowPoint = FlowPoint(0f, 0f)) =
            FlowFrameSpec(
                preset = FlowFramePreset.ANGLED, angleDeg = angleDeg, shearDeg = shearDeg,
                originX = origin.x, originY = origin.y
            )
        fun ribbon(
            centerline: List<FlowPoint>,
            width: Float = 0f,
            glyphFollowPath: Boolean = false
        ) = FlowFrameSpec(
            preset = FlowFramePreset.RIBBON, ribbonCenterline = centerline,
            ribbonWidth = width, glyphFollowPath = glyphFollowPath
        )
    }
}

/**
 * 手画文字流动区域：只描述“文字可以在哪里写、按什么顺序流”，不参与媒体面积/位置求解。
 * 顶点是编辑元数据：不生成 Glyph/LineBox/CaretSlot，不占版面，可隐藏。
 */
data class FlowRegion(
    val id: String,
    val pageIndex: Int,
    val rings: List<FlowRing>,
    /** 因果/流动顺序：小的先流（因），大的后流（果）；区域内始终从左到右。 */
    val order: Int,
    val mode: FlowRegionMode = FlowRegionMode.INDEPENDENT,
    val start: FlowPoint? = null,
    val end: FlowPoint? = null,
    /** 显式串联下一块区域；为空时 CHAINED 按 order 顺序连接。 */
    val nextIds: List<String> = emptyList(),
    val markers: List<FlowMarker> = emptyList(),
    /** UI 显示状态；只影响辅助层绘制，不参与几何/布局/缓存 key。 */
    val hiddenVertices: Boolean = false,
    /** 画图时的页面内容宽度，用于换宽/旋转时缩放 x。 */
    val referenceWidth: Float = 300f,
    /** 可选流动锚点；为空=默认左上→右下、从上到下从左到右。 */
    val anchors: List<FlowAnchor> = emptyList(),
    /** 手绘原始 stroke（永不改）；为 null=旧数据/直接几何，纠正模式不可从 source 重建。 */
    val sourceStroke: List<FlowPoint>? = null,
    /** 生效纠正档（FILL/POLYGONIZE/RAW）；rings 始终是当前 effectiveRings，唯一布局真相。 */
    val correctionMode: SketchCorrectionMode? = null,
    /** 可选流向（默认 null = 横排左上→右下）；显式竖排/斜向/ribbon 才设置。 */
    val flowFrame: FlowFrameSpec? = null
) {
    val effectiveFlowFrame: FlowFrameSpec get() = flowFrame ?: FlowFrameSpec.HORIZONTAL_LTR
    val outer: FlowRing? get() = rings.firstOrNull()
    val holes: List<FlowRing> get() = if (rings.size > 1) rings.drop(1) else emptyList()
    val bounds: FlowBounds? get() = FlowRegionGeometry.bounds(this)
}

data class FlowBounds(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    fun contains(x: Float, y: Float, eps: Float = 0.01f): Boolean =
        x >= left - eps && x <= right + eps && y >= top - eps && y <= bottom + eps
}

data class FlowCaretSlot(
    val regionId: String,
    val order: Int,
    val runIndex: Int,
    val x: Float,
    val top: Float,
    val bottom: Float
)

object FlowRegionGeometry {
    fun sanitize(region: FlowRegion): FlowRegion? {
        if (region.rings.isEmpty()) return null
        val out = ArrayList<FlowRing>()
        for (ring in region.rings) {
            val pts = dedupe(ring.points)
            if (pts.size < 3) return null
            if (abs(signedArea(pts)) < 0.5f) return null
            if (selfIntersects(pts, closed = true)) return null
            out.add(FlowRing(pts))
        }
        // 洞必须在外轮廓内
        val outer = out.first().points
        for (i in 1 until out.size) {
            for (p in out[i].points) if (!pointInPolygon(p, outer)) return null
        }
        if (region.referenceWidth <= 0.01f || !region.referenceWidth.isFinite()) return null
        return region.copy(rings = out)
    }

    fun dedupe(points: List<FlowPoint>): List<FlowPoint> {
        val out = ArrayList<FlowPoint>()
        for (p in points) {
            if (!p.x.isFinite() || !p.y.isFinite()) continue
            val last = out.lastOrNull()
            if (last != null && abs(last.x - p.x) < 0.01f && abs(last.y - p.y) < 0.01f) continue
            out.add(p)
        }
        if (out.size > 2) {
            val a = out.first(); val b = out.last()
            if (abs(a.x - b.x) < 0.01f && abs(a.y - b.y) < 0.01f) out.removeAt(out.size - 1)
        }
        return out
    }

    fun signedArea(points: List<FlowPoint>): Float {
        if (points.size < 3) return 0f
        var s = 0f
        for (i in points.indices) {
            val a = points[i]; val b = points[(i + 1) % points.size]
            s += a.x * b.y - b.x * a.y
        }
        return s / 2f
    }

    fun selfIntersects(points: List<FlowPoint>, closed: Boolean = true): Boolean {
        val n = points.size
        if (n < 4) return false
        val edges = if (closed) n else n - 1
        for (i in 0 until edges) {
            val a1 = points[i]; val a2 = points[(i + 1) % n]
            for (j in i + 1 until edges) {
                if (closed && (j == i + 1 || (i == 0 && j == edges - 1))) continue
                val b1 = points[j]; val b2 = points[(j + 1) % n]
                if (segmentsIntersect(a1, a2, b1, b2)) return true
            }
        }
        return false
    }

    private fun segmentsIntersect(a: FlowPoint, b: FlowPoint, c: FlowPoint, d: FlowPoint): Boolean {
        fun cross(o: FlowPoint, p: FlowPoint, q: FlowPoint) =
            (p.x - o.x) * (q.y - o.y) - (p.y - o.y) * (q.x - o.x)
        fun onSeg(p: FlowPoint, q: FlowPoint, r: FlowPoint) =
            r.x >= min(p.x, q.x) - 0.01f && r.x <= max(p.x, q.x) + 0.01f &&
                r.y >= min(p.y, q.y) - 0.01f && r.y <= max(p.y, q.y) + 0.01f
        val d1 = cross(a, b, c); val d2 = cross(a, b, d)
        val d3 = cross(c, d, a); val d4 = cross(c, d, b)
        if (((d1 > 0.01f && d2 < -0.01f) || (d1 < -0.01f && d2 > 0.01f)) &&
            ((d3 > 0.01f && d4 < -0.01f) || (d3 < -0.01f && d4 > 0.01f))
        ) return true
        if (abs(d1) <= 0.01f && onSeg(a, b, c)) return true
        if (abs(d2) <= 0.01f && onSeg(a, b, d)) return true
        if (abs(d3) <= 0.01f && onSeg(c, d, a)) return true
        if (abs(d4) <= 0.01f && onSeg(c, d, b)) return true
        return false
    }

    fun pointInPolygon(p: FlowPoint, ring: List<FlowPoint>): Boolean {
        var inside = false
        var j = ring.size - 1
        for (i in ring.indices) {
            val a = ring[i]; val b = ring[j]
            if ((a.y > p.y) != (b.y > p.y)) {
                val x = (b.x - a.x) * (p.y - a.y) / (b.y - a.y).let { if (abs(it) < 1e-6f) 1e-6f else it } + a.x
                if (p.x < x) inside = !inside
            }
            j = i
        }
        return inside
    }

    fun bounds(region: FlowRegion): FlowBounds? {
        val pts = region.rings.flatMap { it.points }
        if (pts.isEmpty()) return null
        var l = Float.MAX_VALUE; var t = Float.MAX_VALUE
        var r = -Float.MAX_VALUE; var b = -Float.MAX_VALUE
        for (p in pts) {
            l = min(l, p.x); r = max(r, p.x); t = min(t, p.y); b = max(b, p.y)
        }
        return FlowBounds(l, t, r, b)
    }

    /** 指定 y 处区域内的可写横向区间（外环减洞，even-odd）；顶点不参与任何区间。 */
    fun spansAt(region: FlowRegion, y: Float, scaleX: Float = region.referenceWidth / region.referenceWidth): List<XSpan> {
        val outer = region.outer?.points ?: return emptyList()
        val sc = if (scaleX.isFinite() && scaleX > 0f) scaleX else 1f
        fun p(pt: FlowPoint) = FlowPoint(pt.x * sc, pt.y)
        val ring = outer.map(::p)
        val xs = ArrayList<Float>()
        for (i in ring.indices) {
            val a = ring[i]; val b = ring[(i + 1) % ring.size]
            if ((a.y > y) != (b.y > y)) {
                val denom = b.y - a.y
                if (abs(denom) > 1e-6f) xs.add(a.x + (b.x - a.x) * (y - a.y) / denom)
            }
        }
        if (xs.size < 2) return emptyList()
        xs.sort()
        val spans = ArrayList<XSpan>()
        for (i in 0 until xs.size - 1 step 2) {
            val l = xs[i]; val r = xs[i + 1]
            if (r - l > 0.01f) spans.add(XSpan(l, r))
        }
        if (spans.isEmpty()) return emptyList()
        // 扣除洞
        var cur = spans
        for (holeRing in region.holes) {
            val hp = holeRing.points.map(::p)
            val hxs = ArrayList<Float>()
            for (i in hp.indices) {
                val a = hp[i]; val b = hp[(i + 1) % hp.size]
                if ((a.y > y) != (b.y > y)) {
                    val denom = b.y - a.y
                    if (abs(denom) > 1e-6f) hxs.add(a.x + (b.x - a.x) * (y - a.y) / denom)
                }
            }
            if (hxs.size < 2) continue
            hxs.sort()
            val holes = ArrayList<XSpan>()
            for (i in 0 until hxs.size - 1 step 2) if (hxs[i + 1] - hxs[i] > 0.01f) holes.add(XSpan(hxs[i], hxs[i + 1]))
            val next = ArrayList<XSpan>()
            for (s in cur) {
                var pieces = listOf(s)
                for (h in holes) {
                    val np = ArrayList<XSpan>()
                    for (pc in pieces) {
                        if (h.x1 <= pc.x0 || h.x0 >= pc.x1) { np.add(pc); continue }
                        if (h.x0 > pc.x0 + 0.01f) np.add(XSpan(pc.x0, h.x0))
                        if (h.x1 < pc.x1 - 0.01f) np.add(XSpan(h.x1, pc.x1))
                    }
                    pieces = np
                }
                next.addAll(pieces)
            }
            cur = next
        }
        return cur
    }

    /** 区域内部从左到右；y 扫描顺序从上到下。 */
    fun contains(region: FlowRegion, x: Float, y: Float, scaleX: Float = 1f): Boolean {
        val pts = region.outer?.points ?: return false
        fun p(pt: FlowPoint) = FlowPoint(pt.x * scaleX, pt.y)
        if (!pointInPolygon(FlowPoint(x, y), pts.map(::p))) return false
        for (h in region.holes) {
            if (pointInPolygon(FlowPoint(x, y), h.points.map(::p))) return false
        }
        return true
    }
}
