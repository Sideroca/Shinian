package com.sideroca.shinian.core.flow

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

enum class SketchCorrectionMode {
    /** 强纠正：每条线经过的格子都涂满；格子视为矩形/区域以内（闭合轮廓内部也填满）。 */
    FILL,
    /** 弱纠正：只去重、闭合、轻微 RDP、直线连接；不吸附标准形状、不填格。 */
    POLYGONIZE,
    /** 无纠正：保留原始点，只用直线边构成多边形；仍计算面积。 */
    RAW
}

data class SketchCorrectionOptions(
    val cellSize: Float = 8f,
    /** 网格原点（页面坐标）；默认与页面 0,0 对齐。 */
    val originX: Float = 0f,
    val originY: Float = 0f,
    /** POLYGONIZE 轻微简化容差（px）。 */
    val polygonEpsilon: Float = 1.5f
)

data class SketchComponent(
    val outer: FlowRing,
    val holes: List<FlowRing> = emptyList()
)

data class CorrectedSketch(
    val mode: SketchCorrectionMode,
    /** 原始手绘点永不丢/不改。 */
    val sourceStroke: List<FlowPoint>,
    val components: List<SketchComponent>,
    /** 有效区域面积（px²）：FILL=填充格子面积之和；POLYGONIZE/RAW=鞋带公式外环减洞。 */
    val area: Float,
    val cellSize: Float? = null,
    val cellCount: Int = 0,
    val selfIntersecting: Boolean = false
) {
    /** 单组件兼容旧 FlowRegion（外环+洞）；多组件时取主组件，完整结果看 components。 */
    val effectiveRings: List<FlowRing>
        get() = components.firstOrNull()?.let { listOf(it.outer) + it.holes }.orEmpty()

    fun ringsForComponent(index: Int): List<FlowRing> =
        components.getOrNull(index)?.let { listOf(it.outer) + it.holes }.orEmpty()
}

/**
 * 三档手绘纠正（非破坏式）：
 * - FILL：线段经过的格子全部涂满；闭合轮廓时内部格子也填满；输出格子并集的矩形轮廓组件；
 * - POLYGONIZE：只连直线/去重/轻微简化，保留凹形/尖角；不吸附矩形/圆；
 * - RAW：原样保留点，直线边构成多边形，可带自交标记，仍能算面积。
 */
object SketchCorrection {
    fun correct(
        rawStroke: List<FlowPoint>,
        mode: SketchCorrectionMode,
        options: SketchCorrectionOptions = SketchCorrectionOptions(),
        closed: Boolean = true
    ): CorrectedSketch? {
        val source = rawStroke.toList()
        if (source.isEmpty()) return null
        return when (mode) {
            SketchCorrectionMode.FILL -> fill(source, options, closed)
            SketchCorrectionMode.POLYGONIZE -> polygonize(source, options)
            SketchCorrectionMode.RAW -> raw(source)
        }
    }

    /** 合并/洞面积鞋带公式：外环面积减所有洞面积，按 scaleX 缩放 x。 */
    fun areaOfRings(rings: List<FlowRing>, scaleX: Float = 1f): Float {
        if (rings.isEmpty()) return 0f
        val sx = scaleX.coerceAtLeast(0.01f)
        fun ringArea(ring: FlowRing): Float {
            val pts = ring.points
            if (pts.size < 3) return 0f
            var s = 0f
            for (i in pts.indices) {
                val a = pts[i]; val b = pts[(i + 1) % pts.size]
                val ax = a.x * sx; val bx = b.x * sx
                s += ax * b.y - bx * a.y
            }
            return abs(s) / 2f
        }
        var area = ringArea(rings.first())
        for (i in 1 until rings.size) area -= ringArea(rings[i])
        return area.coerceAtLeast(0f)
    }

    fun regionArea(region: FlowRegion, scaleX: Float = 1f): Float = areaOfRings(region.rings, scaleX)

    // ── RAW ──
    private fun raw(source: List<FlowPoint>): CorrectedSketch? {
        val pts = dedupeKeepOrder(source)
        if (pts.size < 3) return null
        val inter = FlowRegionGeometry.selfIntersects(pts, closed = true)
        val area = areaOfRings(listOf(FlowRing(pts)))
        return CorrectedSketch(
            mode = SketchCorrectionMode.RAW,
            sourceStroke = source,
            components = listOf(SketchComponent(FlowRing(pts))),
            area = area,
            selfIntersecting = inter
        )
    }

    // ── POLYGONIZE ──
    private fun polygonize(source: List<FlowPoint>, options: SketchCorrectionOptions): CorrectedSketch? {
        val dedup = dedupeKeepOrder(source)
        if (dedup.size < 3) return null
        val eps = options.polygonEpsilon.coerceAtLeast(0.01f)
        val simp = simplifyClosed(dedup, eps).let { if (it.size >= 3) it else dedup }
        val interRaw = FlowRegionGeometry.selfIntersects(dedup, closed = true)
        val work = if (!FlowRegionGeometry.selfIntersects(simp, closed = true)) simp else dedup
        val inter = FlowRegionGeometry.selfIntersects(work, closed = true)
        if (inter) {
            // 只连直线不制造新交点；自交原样保留并标记，仍给面积
            val area = areaOfRings(listOf(FlowRing(work)))
            return CorrectedSketch(SketchCorrectionMode.POLYGONIZE, source,
                listOf(SketchComponent(FlowRing(work))), area, selfIntersecting = true)
        }
        val area = areaOfRings(listOf(FlowRing(work)))
        if (area < 0.5f) return null
        return CorrectedSketch(SketchCorrectionMode.POLYGONIZE, source,
            listOf(SketchComponent(FlowRing(work))), area, selfIntersecting = interRaw && inter)
    }

    // ── FILL（格子涂满）──
    private fun fill(source: List<FlowPoint>, options: SketchCorrectionOptions, closed: Boolean): CorrectedSketch? {
        val cell = options.cellSize.coerceAtLeast(0.5f)
        val pts = dedupeKeepOrder(source)
        if (pts.size < 2) return null
        val ox = options.originX; val oy = options.originY
        fun cellX(x: Float): Int = floor((x - ox) / cell).toInt()
        fun cellY(y: Float): Int = floor((y - oy) / cell).toInt()
        val minX = pts.minOf { it.x }; val maxX = pts.maxOf { it.x }
        val minY = pts.minOf { it.y }; val maxY = pts.maxOf { it.y }
        val ci0 = cellX(minX); val ci1 = cellX(maxX)
        val cj0 = cellY(minY); val cj1 = cellY(maxY)
        // 防止极端坐标撑爆内存：限制格子数并退回采样线
        val span = (ci1 - ci0 + 1).toLong() * (cj1 - cj0 + 1).toLong()
        if (span <= 0L || span > 250_000L) return fillBySampling(source, options, cell)
        val filled = HashSet<Long>()
        fun key(i: Int, j: Int): Long = (i.toLong() shl 32) xor (j.toLong() and 0xffffffffL)

        // 1) 每条线经过的格子全部涂满
        val segCount = if (closed) pts.size else pts.size - 1
        for (s in 0 until segCount) {
            val a = pts[s]; val b = pts[(s + 1) % pts.size]
            val sx0 = cellX(min(a.x, b.x)); val sx1 = cellX(max(a.x, b.x))
            val sy0 = cellY(min(a.y, b.y)); val sy1 = cellY(max(a.y, b.y))
            for (j in sy0..sy1) for (i in sx0..sx1) {
                val l = ox + i * cell; val r = l + cell
                val t = oy + j * cell; val bt = t + cell
                if (segmentIntersectsRect(a, b, l, t, r, bt)) filled.add(key(i, j))
            }
        }
        // 2) 闭合轮廓内部格子也尽量涂满（用格子中心 even-odd 判定；即使手抖有小折也不怕）
        if (closed && pts.size >= 3) {
            for (j in cj0..cj1) for (i in ci0..ci1) {
                val cx = ox + (i + 0.5f) * cell; val cy = oy + (j + 0.5f) * cell
                if (pointInPolygon(FlowPoint(cx, cy), pts)) filled.add(key(i, j))
            }
        }
        if (filled.isEmpty()) return null
        return buildFilledResult(source, filled, cell, ox, oy)
    }

    private fun fillBySampling(source: List<FlowPoint>, options: SketchCorrectionOptions, cell: Float): CorrectedSketch? {
        val ox = options.originX; val oy = options.originY
        val filled = HashSet<Long>()
        fun key(i: Int, j: Int): Long = (i.toLong() shl 32) xor (j.toLong() and 0xffffffffL)
        fun mark(x: Float, y: Float) {
            filled.add(key(floor((x - ox) / cell).toInt(), floor((y - oy) / cell).toInt()))
        }
        val step = cell * 0.2f
        for (s in 0 until source.size - 1) {
            val a = source[s]; val b = source[s + 1]
            val dx = b.x - a.x; val dy = b.y - a.y
            val len = hypot(dx, dy)
            val n = ceil(len / step).toInt().coerceIn(1, 20_000)
            for (k in 0..n) {
                val t = k.toFloat() / n
                mark(a.x + dx * t, a.y + dy * t)
            }
        }
        if (filled.isEmpty()) return null
        return buildFilledResult(source, filled, cell, ox, oy)
    }

    private fun buildFilledResult(
        source: List<FlowPoint>, filled: HashSet<Long>, cell: Float, ox: Float, oy: Float
    ): CorrectedSketch? {
        fun unkey(k: Long): Pair<Int, Int> = (k shr 32).toInt() to (k and 0xffffffffL).toInt()
        fun key(i: Int, j: Int): Long = (i.toLong() shl 32) xor (j.toLong() and 0xffffffffL)
        val remaining = HashSet(filled)
        val comps = ArrayList<SketchComponent>()
        while (remaining.isNotEmpty()) {
            val start = remaining.first()
            val comp = HashSet<Long>()
            val q = ArrayDeque<Long>()
            q.add(start); remaining.remove(start)
            while (q.isNotEmpty()) {
                val cur = q.removeFirst(); comp.add(cur)
                val (i, j) = unkey(cur)
                for ((di, dj) in listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)) {
                    val nk = key(i + di, j + dj)
                    if (nk in remaining) { remaining.remove(nk); q.add(nk) }
                }
            }
            val compResult = componentFromCells(comp, cell, ox, oy)
            if (compResult != null) comps.add(compResult)
        }
        if (comps.isEmpty()) return null
        val area = filled.size.toFloat() * cell * cell
        return CorrectedSketch(
            mode = SketchCorrectionMode.FILL,
            sourceStroke = source,
            components = comps,
            area = area,
            cellSize = cell,
            cellCount = filled.size
        )
    }

    private fun componentFromCells(comp: HashSet<Long>, cell: Float, ox: Float, oy: Float): SketchComponent? {
        fun unkey(k: Long): Pair<Int, Int> = (k shr 32).toInt() to (k and 0xffffffffL).toInt()
        fun key(i: Int, j: Int): Long = (i.toLong() shl 32) xor (j.toLong() and 0xffffffffL)
        // 收集并集边界有向边（绕填充格顺时针/屏幕坐标正面积方向）
        data class Edge(val a: FlowPoint, val b: FlowPoint)
        val edges = ArrayList<Edge>()
        for (k in comp) {
            val (i, j) = unkey(k)
            val x0 = ox + i * cell; val x1 = x0 + cell
            val y0 = oy + j * cell; val y1 = y0 + cell
            if (key(i, j - 1) !in comp) edges.add(Edge(FlowPoint(x0, y0), FlowPoint(x1, y0)))
            if (key(i + 1, j) !in comp) edges.add(Edge(FlowPoint(x1, y0), FlowPoint(x1, y1)))
            if (key(i, j + 1) !in comp) edges.add(Edge(FlowPoint(x1, y1), FlowPoint(x0, y1)))
            if (key(i - 1, j) !in comp) edges.add(Edge(FlowPoint(x0, y1), FlowPoint(x0, y0)))
        }
        fun pkey(p: FlowPoint): Long {
            val x = kotlin.math.round(p.x * 1000f).toLong()
            val y = kotlin.math.round(p.y * 1000f).toLong()
            return (x shl 32) xor (y and 0xffffffffL)
        }
        val byStart = HashMap<Long, ArrayDeque<Edge>>()
        for (e in edges) byStart.getOrPut(pkey(e.a)) { ArrayDeque() }.add(e)
        val loops = ArrayList<List<FlowPoint>>()
        var guard = 0
        while (guard++ < edges.size * 4) {
            var startEdge: Edge? = null
            for (list in byStart.values) if (list.isNotEmpty()) { startEdge = list.removeFirst(); break }
            if (startEdge == null) break
            val loop = ArrayList<FlowPoint>()
            var cur = startEdge
            var steps = 0
            while (cur != null && steps++ < edges.size + 4) {
                loop.add(cur.a)
                val endKey = pkey(cur.b)
                val nextList = byStart[endKey]
                val next = if (nextList != null && nextList.isNotEmpty()) nextList.removeFirst() else null
                if (endKey == pkey(loop.first())) break
                cur = next
            }
            if (loop.size >= 3) loops.add(simplifyCollinear(loop))
        }
        if (loops.isEmpty()) return null
        val outers = ArrayList<List<FlowPoint>>()
        val holesRaw = ArrayList<List<FlowPoint>>()
        for (lp in loops) {
            val sa = FlowRegionGeometry.signedArea(lp)
            if (abs(sa) < 0.01f) continue
            if (sa > 0f) outers.add(lp) else holesRaw.add(lp)
        }
        if (outers.isEmpty()) {
            // 极端兜底：全当外环
            outers.addAll(loops)
        }
        // 主外环取面积最大；洞按包含关系分配到外环（FILL 同一连通块通常只有一个外环）
        val outer = outers.maxByOrNull { abs(FlowRegionGeometry.signedArea(it)) } ?: return null
        val holes = holesRaw.filter { h -> h.any { FlowRegionGeometry.pointInPolygon(it, outer) } }
            .map { FlowRing(it) }
        return SketchComponent(FlowRing(outer), holes)
    }

    // ── helpers ──
    private fun dedupeKeepOrder(points: List<FlowPoint>): List<FlowPoint> {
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

    private fun simplifyCollinear(pts: List<FlowPoint>): List<FlowPoint> {
        if (pts.size <= 3) return pts
        val out = ArrayList<FlowPoint>()
        for (i in pts.indices) {
            val a = pts[(i + pts.size - 1) % pts.size]
            val b = pts[i]
            val c = pts[(i + 1) % pts.size]
            val cross = (b.x - a.x) * (c.y - a.y) - (b.y - a.y) * (c.x - a.x)
            if (abs(cross) > 0.01f) out.add(b)
        }
        return if (out.size >= 3) out else pts
    }

    private fun simplifyClosed(pts: List<FlowPoint>, eps: Float): List<FlowPoint> {
        if (pts.size <= 3) return pts
        val firstIdx = pts.indices.minByOrNull { pts[it].x + pts[it].y } ?: return pts
        val first = pts[firstIdx]
        val farIdx = pts.indices.maxByOrNull { i ->
            val p = pts[i]; (p.x - first.x) * (p.x - first.x) + (p.y - first.y) * (p.y - first.y)
        } ?: return pts
        if (farIdx == firstIdx) return pts
        fun rdp(part: List<FlowPoint>, out: MutableList<FlowPoint>) {
            if (part.isEmpty()) return
            if (part.size <= 2) { out.add(part[0]); if (part.size == 2) out.add(part[1]); return }
            val a = part.first(); val b = part.last()
            var maxD = 0f; var idx = 0
            val dx = b.x - a.x; val dy = b.y - a.y
            val len = hypot(dx, dy).coerceAtLeast(1e-5f)
            for (i in 1 until part.size - 1) {
                val p = part[i]
                val d = abs(dy * p.x - dx * p.y + b.x * a.y - b.y * a.x) / len
                if (d > maxD) { maxD = d; idx = i }
            }
            if (maxD > eps) {
                rdp(part.subList(0, idx + 1), out)
                val right = ArrayList<FlowPoint>()
                rdp(part.subList(idx, part.size), right)
                out.addAll(right.drop(1))
            } else { out.add(a); out.add(b) }
        }
        val rotated = ArrayList<FlowPoint>()
        for (i in pts.indices) rotated.add(pts[(firstIdx + i) % pts.size])
        // 找到最远点相对旋转下标
        var farRot = 1; var best = -1f
        for (i in 1 until rotated.size) {
            val p = rotated[i]
            val d = (p.x - first.x) * (p.x - first.x) + (p.y - first.y) * (p.y - first.y)
            if (d > best) { best = d; farRot = i }
        }
        val a = ArrayList<FlowPoint>(); rdp(rotated.subList(0, farRot + 1), a)
        val b = ArrayList<FlowPoint>(); val tail = ArrayList<FlowPoint>()
        tail.addAll(rotated.subList(farRot, rotated.size)); tail.add(rotated[0])
        rdp(tail, b)
        val out = ArrayList<FlowPoint>()
        out.addAll(a.dropLast(1)); out.addAll(b.dropLast(1))
        return if (out.size >= 3) out else pts
    }

    private fun segmentIntersectsRect(
        a: FlowPoint, b: FlowPoint, l: Float, t: Float, r: Float, bt: Float
    ): Boolean {
        // 只把“穿过格子内部”的线段算作经过；沿网格线边界不向两侧各多涂一排
        val eps = 0.001f
        val ll = l + eps; val rr = r - eps; val tt = t + eps; val bb = bt - eps
        if (rr <= ll || bb <= tt) return false
        if (a.x in ll..rr && a.y in tt..bb) return true
        if (b.x in ll..rr && b.y in tt..bb) return true
        // Liang-Barsky 裁剪
        var t0 = 0f; var t1 = 1f
        val dx = b.x - a.x; val dy = b.y - a.y
        fun clip(p: Float, q: Float): Boolean {
            if (abs(p) < 1e-8f) return q > 0f
            val v = q / p
            if (p < 0f) { if (v > t1) return false; if (v > t0) t0 = v }
            else { if (v < t0) return false; if (v < t1) t1 = v }
            return true
        }
        return clip(-dx, a.x - ll) && clip(dx, rr - a.x) &&
            clip(-dy, a.y - tt) && clip(dy, bb - a.y) && t0 <= t1
    }

    private fun pointInPolygon(p: FlowPoint, ring: List<FlowPoint>): Boolean {
        var inside = false
        var j = ring.size - 1
        for (i in ring.indices) {
            val a = ring[i]; val b = ring[j]
            if ((a.y > p.y) != (b.y > p.y)) {
                val denom = (b.y - a.y).let { if (abs(it) < 1e-6f) 1e-6f else it }
                val x = (b.x - a.x) * (p.y - a.y) / denom + a.x
                if (p.x < x) inside = !inside
            }
            j = i
        }
        return inside
    }
}
