package com.sideroca.shinian.core.flow

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

enum class SketchPrimitive { RECT, TRIANGLE, ELLIPSE, POLYGON }

data class RegularizedSketch(
    val primitive: SketchPrimitive,
    val rings: List<FlowRing>,
    val markers: List<FlowMarker>,
    val confidence: Float,
    val changed: Boolean
)

/** 手绘歪矩形→矩形、歪三角→三角形、凹形/多边形保留、圆/椭圆预设；自交拒绝。 */
object SketchRegularizer {
    data class Options(
        val simplifyEpsilon: Float = 8f,
        val rectAngleToleranceDeg: Float = 18f,
        val triangleCollinearTolerance: Float = 0.08f,
        val ellipseTolerance: Float = 0.12f,
        val allowEllipse: Boolean = true
    )

    fun regularize(
        raw: List<FlowPoint>,
        markers: List<FlowMarker> = emptyList(),
        options: Options = Options()
    ): RegularizedSketch? {
        val pts = FlowRegionGeometry.dedupe(raw)
        if (pts.size < 3) return null
        if (abs(FlowRegionGeometry.signedArea(pts)) < 1f) return null
        if (FlowRegionGeometry.selfIntersects(pts, closed = true)) return null

        val simplified = simplifyClosed(pts, options.simplifyEpsilon.coerceAtLeast(0.5f))
        val work = if (simplified.size >= 3) simplified else pts
        if (FlowRegionGeometry.selfIntersects(work, closed = true)) return null

        val hull = convexHull(work)
        var result: Pair<SketchPrimitive, List<FlowPoint>>? = detectRect(hull, options)
            ?: detectTriangle(hull, options)
        if (result == null && options.allowEllipse) result = detectEllipse(work, options)
        if (result == null) {
            val simp = simplifyClosed(work, options.simplifyEpsilon * 0.5f)
            result = SketchPrimitive.POLYGON to (if (simp.size >= 3) simp else work)
        }

        val snapped = result.second
        if (snapped.size < 3 || FlowRegionGeometry.selfIntersects(snapped, true)) return null
        val mappedMarkers = mapMarkers(markers, raw, snapped)
        val finalResult = result
        val changed = finalResult.first != SketchPrimitive.POLYGON ||
            distanceSum(work, snapped) > 1f || work.size != snapped.size
        val conf = if (finalResult.first == SketchPrimitive.POLYGON) 1f else confidence(finalResult.first, work, snapped)
        return RegularizedSketch(finalResult.first, listOf(FlowRing(snapped)), mappedMarkers, conf, changed)
    }

    private fun convexHull(points: List<FlowPoint>): List<FlowPoint> {
        if (points.size <= 3) return points
        val sorted = points.sortedWith(compareBy<FlowPoint>({ it.x }, { it.y }))
        fun cross(o: FlowPoint, a: FlowPoint, b: FlowPoint) =
            (a.x - o.x) * (b.y - o.y) - (a.y - o.y) * (b.x - o.x)
        val lower = ArrayList<FlowPoint>()
        for (p in sorted) {
            while (lower.size >= 2 && cross(lower[lower.size - 2], lower[lower.size - 1], p) <= 0.01f) lower.removeAt(lower.size - 1)
            lower.add(p)
        }
        val upper = ArrayList<FlowPoint>()
        for (p in sorted.asReversed()) {
            while (upper.size >= 2 && cross(upper[upper.size - 2], upper[upper.size - 1], p) <= 0.01f) upper.removeAt(upper.size - 1)
            upper.add(p)
        }
        lower.removeAt(lower.size - 1); upper.removeAt(upper.size - 1)
        return lower + upper
    }

    private fun detectRect(pts: List<FlowPoint>, o: Options): Pair<SketchPrimitive, List<FlowPoint>>? {
        val p = if (pts.size == 5) removeNearlyCollinear(pts, 0.02f).let { if (it.size == 4) it else pts } else pts
        if (p.size != 4) return null
        // 四角应接近 90°（允许手绘歪一点）；否则可能是梯形/一般四边形
        val angles = p.indices.map { cornerAngle(p[(it + 3) % 4], p[it], p[(it + 1) % 4]) }
        if (angles.any { abs(it - 90f) > o.rectAngleToleranceDeg }) return null
        val l = p.minOf { it.x }; val r = p.maxOf { it.x }
        val t = p.minOf { it.y }; val b = p.maxOf { it.y }
        if (r - l < 2f || b - t < 2f) return null
        return SketchPrimitive.RECT to listOf(FlowPoint(l, t), FlowPoint(r, t), FlowPoint(r, b), FlowPoint(l, b))
    }

    private fun detectTriangle(pts: List<FlowPoint>, o: Options): Pair<SketchPrimitive, List<FlowPoint>>? {
        val p = if (pts.size == 3) pts else removeNearlyCollinear(pts, o.triangleCollinearTolerance)
        if (p.size != 3) return null
        if (abs(FlowRegionGeometry.signedArea(p)) < 1f) return null
        return SketchPrimitive.TRIANGLE to p
    }

    private fun detectEllipse(pts: List<FlowPoint>, o: Options): Pair<SketchPrimitive, List<FlowPoint>>? {
        if (pts.size < 6) return null
        val cx = pts.map { it.x }.average().toFloat()
        val cy = pts.map { it.y }.average().toFloat()
        val rx = max(1f, pts.maxOf { abs(it.x - cx) })
        val ry = max(1f, pts.maxOf { abs(it.y - cy) })
        var ok = true
        for (p in pts) {
            val v = ((p.x - cx) / rx) * ((p.x - cx) / rx) + ((p.y - cy) / ry) * ((p.y - cy) / ry)
            if (abs(v - 1f) > o.ellipseTolerance * 2f) { ok = false; break }
        }
        if (!ok) return null
        val n = 24
        val ring = (0 until n).map { i ->
            val a = Math.toRadians(360.0 * i / n)
            FlowPoint(cx + rx * kotlin.math.cos(a).toFloat(), cy + ry * kotlin.math.sin(a).toFloat())
        }
        return SketchPrimitive.ELLIPSE to ring
    }

    private fun removeNearlyCollinear(pts: List<FlowPoint>, tol: Float): List<FlowPoint> {
        val out = pts.toMutableList()
        var changed = true
        while (changed && out.size > 3) {
            changed = false
            for (i in out.indices) {
                val a = out[(i + out.size - 1) % out.size]
                val b = out[i]
                val c = out[(i + 1) % out.size]
                val area = abs((b.x - a.x) * (c.y - a.y) - (b.y - a.y) * (c.x - a.x)) / 2f
                val base = hypot(c.x - a.x, c.y - a.y).coerceAtLeast(1f)
                if (area / base <= tol * base.coerceAtLeast(10f) || cornerAngle(a, b, c) > 155f) {
                    out.removeAt(i); changed = true; break
                }
            }
        }
        return out
    }

    private fun cornerAngle(a: FlowPoint, b: FlowPoint, c: FlowPoint): Float {
        val v1x = a.x - b.x; val v1y = a.y - b.y
        val v2x = c.x - b.x; val v2y = c.y - b.y
        val dot = v1x * v2x + v1y * v2y
        val m = (hypot(v1x, v1y) * hypot(v2x, v2y)).coerceAtLeast(1e-5f)
        return Math.toDegrees(kotlin.math.acos((dot / m).coerceIn(-1f, 1f).toDouble())).toFloat()
    }

    private fun simplifyClosed(pts: List<FlowPoint>, eps: Float): List<FlowPoint> {
        if (pts.size <= 3) return pts
        // 闭环：从最左点和最远点分两段 RDP
        val first = pts.minByOrNull { it.x + it.y } ?: return pts
        val farIdx = pts.indices.maxByOrNull { i ->
            val p = pts[i]
            (p.x - first.x) * (p.x - first.x) + (p.y - first.y) * (p.y - first.y)
        } ?: return pts
        if (farIdx == 0) return pts
        val a = ArrayList<FlowPoint>()
        rdp(pts.subList(0, farIdx + 1), eps, a)
        val b = ArrayList<FlowPoint>()
        val tail = ArrayList<FlowPoint>()
        tail.addAll(pts.subList(farIdx, pts.size))
        tail.add(pts[0])
        rdp(tail, eps, b)
        val out = ArrayList<FlowPoint>()
        out.addAll(a.dropLast(1)); out.addAll(b.dropLast(1))
        return if (out.size >= 3) out else pts
    }

    private fun rdp(pts: List<FlowPoint>, eps: Float, out: MutableList<FlowPoint>) {
        if (pts.isEmpty()) return
        if (pts.size <= 2) { out.add(pts[0]); if (pts.size == 2) out.add(pts[1]); return }
        val a = pts.first(); val b = pts.last()
        var maxD = 0f; var idx = 0
        val dx = b.x - a.x; val dy = b.y - a.y
        val len = hypot(dx, dy).coerceAtLeast(1e-5f)
        for (i in 1 until pts.size - 1) {
            val p = pts[i]
            val d = abs(dy * p.x - dx * p.y + b.x * a.y - b.y * a.x) / len
            if (d > maxD) { maxD = d; idx = i }
        }
        if (maxD > eps) {
            rdp(pts.subList(0, idx + 1), eps, out)
            val right = ArrayList<FlowPoint>()
            rdp(pts.subList(idx, pts.size), eps, right)
            out.addAll(right.drop(1))
        } else {
            out.add(a); out.add(b)
        }
    }

    private fun mapMarkers(markers: List<FlowMarker>, raw: List<FlowPoint>, snapped: List<FlowPoint>): List<FlowMarker> {
        if (markers.isEmpty()) return markers
        return markers.map { m ->
            // 优先找 raw 中编号对应顶点 -> snapped 中最近点；否则直接就近吸附
            var best = -1; var bestD = Float.MAX_VALUE
            for (i in snapped.indices) {
                val d = (snapped[i].x - m.x) * (snapped[i].x - m.x) + (snapped[i].y - m.y) * (snapped[i].y - m.y)
                if (d < bestD) { bestD = d; best = i }
            }
            if (best >= 0 && bestD <= 160f * 160f) m.copy(x = snapped[best].x, y = snapped[best].y, vertexIndex = best) else m
        }
    }

    private fun distanceSum(a: List<FlowPoint>, b: List<FlowPoint>): Float {
        var s = 0f
        for (p in a) s += b.minOfOrNull { hypot(it.x - p.x, it.y - p.y) } ?: 0f
        return s
    }

    private fun confidence(kind: SketchPrimitive, raw: List<FlowPoint>, snapped: List<FlowPoint>): Float {
        if (raw.isEmpty()) return 0f
        val avgErr = distanceSum(raw, snapped) / raw.size
        return (1f / (1f + avgErr / 50f)).coerceIn(0f, 1f)
    }
}
