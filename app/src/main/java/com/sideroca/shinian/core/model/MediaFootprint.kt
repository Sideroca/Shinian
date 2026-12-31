package com.sideroca.shinian.core.model

/** 媒体轮廓上的一个点：既用于归一化 0..1 轮廓，也用于页内坐标轮廓。 */
data class MediaPoint(val x: Float, val y: Float)

/** 一个闭合多边形环；rings[0] 是外轮廓，其余环是洞（even-odd 规则）。 */
data class MediaRing(val points: List<MediaPoint>)

/** 取景/裁切框，源图正向坐标归一化 0..1（left/top/right/bottom）。 */
data class MediaCropRect(
    val left: Float = 0f,
    val top: Float = 0f,
    val right: Float = 1f,
    val bottom: Float = 1f
) {
    val width: Float get() = (right - left).coerceAtLeast(0f)
    val height: Float get() = (bottom - top).coerceAtLeast(0f)

    fun sanitized(): MediaCropRect {
        val l = if (left.isFinite()) left.coerceIn(0f, 1f) else 0f
        val t = if (top.isFinite()) top.coerceIn(0f, 1f) else 0f
        val r = if (right.isFinite()) right.coerceIn(0f, 1f) else 1f
        val b = if (bottom.isFinite()) bottom.coerceIn(0f, 1f) else 1f
        if (r - l > 0.001f && b - t > 0.001f) return MediaCropRect(l, t, r, b)
        return MediaCropRect()
    }
}

enum class MediaFillRule { EVEN_ODD }

/**
 * 媒体最终可见轮廓的归一化源（不存页内坐标/旋转/宽高）：
 * rings 相对显示框 0..1；crop 相对正向源图 0..1；实际页内几何由 MediaGeometry.pageFootprint 统一变换得到。
 */
data class MediaFootprint(
    val rings: List<MediaRing>,
    val crop: MediaCropRect = MediaCropRect(),
    val fillRule: MediaFillRule = MediaFillRule.EVEN_ODD
) {
    /** 去除非法点/退化环并夹到 0..1；外轮廓非法返回 null。 */
    fun sanitized(): MediaFootprint? {
        if (rings.isEmpty()) return null
        val out = ArrayList<MediaRing>(rings.size)
        for ((index, ring) in rings.withIndex()) {
            if (ring.points.size < 3 || ring.points.size > MAX_RING_POINTS) continue
            val pts = ArrayList<MediaPoint>(ring.points.size)
            var ok = true
            for (p in ring.points) {
                if (!p.x.isFinite() || !p.y.isFinite()) { ok = false; break }
                pts.add(MediaPoint(p.x.coerceIn(0f, 1f), p.y.coerceIn(0f, 1f)))
            }
            if (!ok || !hasArea(pts)) continue
            if (index == 0 && out.isEmpty()) out.add(MediaRing(pts))
            else if (index > 0 && out.isNotEmpty()) out.add(MediaRing(pts))
            else break
        }
        if (out.isEmpty() || !hasArea(out[0].points)) return null
        for (ring in out) if (selfIntersects(ring.points)) return null
        val outer = out[0].points
        for (i in 1 until out.size) {
            val hole = out[i].points
            if (hole.any { !pointInRing(it, outer) }) return null
        }
        return MediaFootprint(out, crop.sanitized(), fillRule)
    }

    private fun pointInRing(p: MediaPoint, ring: List<MediaPoint>): Boolean {
        var inside = false
        var j = ring.size - 1
        for (i in ring.indices) {
            val a = ring[j]; val b = ring[i]
            if ((a.y > p.y) != (b.y > p.y)) {
                val x = a.x + (p.y - a.y) / (b.y - a.y) * (b.x - a.x)
                if (p.x < x) inside = !inside
            }
            j = i
        }
        return inside
    }

    private fun selfIntersects(pts: List<MediaPoint>): Boolean {
        val n = pts.size
        if (n < 4) return false
        fun orient(a: MediaPoint, b: MediaPoint, c: MediaPoint): Float =
            (b.x - a.x) * (c.y - a.y) - (b.y - a.y) * (c.x - a.x)
        fun segIntersect(a: MediaPoint, b: MediaPoint, c: MediaPoint, d: MediaPoint): Boolean {
            val o1 = orient(a, b, c); val o2 = orient(a, b, d)
            val o3 = orient(c, d, a); val o4 = orient(c, d, b)
            val eps = 1e-7f
            if (((o1 > eps && o2 < -eps) || (o1 < -eps && o2 > eps)) &&
                ((o3 > eps && o4 < -eps) || (o3 < -eps && o4 > eps))) return true
            return false
        }
        for (i in 0 until n) {
            val a = pts[i]; val b = pts[(i + 1) % n]
            for (j in i + 2 until n) {
                if (i == 0 && j == n - 1) continue // 相邻/首尾共享点
                val c = pts[j]; val d = pts[(j + 1) % n]
                if (segIntersect(a, b, c, d)) return true
            }
        }
        return false
    }

    private fun hasArea(points: List<MediaPoint>): Boolean {
        var area2 = 0.0
        var minX = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE
        var minY = Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
        for (i in points.indices) {
            val a = points[i]
            val b = points[(i + 1) % points.size]
            area2 += a.x.toDouble() * b.y - b.x.toDouble() * a.y
            if (a.x < minX) minX = a.x
            if (a.x > maxX) maxX = a.x
            if (a.y < minY) minY = a.y
            if (a.y > maxY) maxY = a.y
        }
        return kotlin.math.abs(area2) > 1e-5 && maxX - minX > 1e-4f && maxY - minY > 1e-4f
    }

    companion object {
        const val MAX_RING_POINTS = 4096
    }
}

/** 页内坐标的媒体可见轮廓（由 footprintOf + placement 变换得到，只作派生结果，不落盘）。 */
data class MediaPageFootprint(
    val rings: List<MediaRing>,
    val bounds: MediaBox
) {
    fun contains(x: Float, y: Float): Boolean {
        val eps = 0.01f
        if (x < bounds.left - eps || x > bounds.right + eps ||
            y < bounds.top - eps || y > bounds.bottom + eps) return false
        // 轮廓边界（含顶点/边）算媒体，命中边缘时不漏。
        for (ring in rings) {
            val pts = ring.points
            if (pts.size < 3) continue
            var j = pts.size - 1
            for (i in pts.indices) {
                val a = pts[j]; val b = pts[i]
                val dx = b.x - a.x; val dy = b.y - a.y
                val len2 = dx * dx + dy * dy
                if (len2 > 1e-8f) {
                    val t = (((x - a.x) * dx + (y - a.y) * dy) / len2).coerceIn(0f, 1f)
                    val px = a.x + t * dx; val py = a.y + t * dy
                    val ddx = x - px; val ddy = y - py
                    if (ddx * ddx + ddy * ddy <= eps * eps) return true
                }
                j = i
            }
        }
        var inside = false
        for (ring in rings) {
            val pts = ring.points
            if (pts.size < 3) continue
            var j = pts.size - 1
            for (i in pts.indices) {
                val a = pts[j]
                val b = pts[i]
                if ((a.y > y) != (b.y > y)) {
                    val crossX = a.x + (y - a.y) / (b.y - a.y) * (b.x - a.x)
                    if (x < crossX) inside = !inside
                }
                j = i
            }
        }
        return inside
    }
}
