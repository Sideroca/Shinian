package com.sideroca.shinian.core.media

import com.sideroca.shinian.core.model.MediaGeometry
import com.sideroca.shinian.core.model.MediaPageFootprint
import com.sideroca.shinian.core.model.MediaPlacement
import com.sideroca.shinian.core.model.MediaPoint
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * 媒体移动/缩放统一碰撞（纯 JVM）：
 * - 用 MediaGeometry.pageFootprint 的真实轮廓，不用完整占位矩形；
 * - 与其他媒体保持至少 gap 安全距离（媒体↔媒体）；
 * - 拖动重叠时调用方停在上一合法位置；缩放由 EditorSession 二分夹到最大合法尺寸。
 */
object MediaCollisionSolver {

    fun collides(
        candidate: MediaPlacement,
        others: Collection<MediaPlacement>,
        pageIndex: Int,
        gap: Float
    ): Boolean {
        val a = MediaGeometry.pageFootprint(candidate)
        for (o in others) {
            if (o.pageIndex != pageIndex) continue
            val b = MediaGeometry.pageFootprint(o)
            if (tooClose(a, b, gap)) return true
        }
        return false
    }

    private fun tooClose(a: MediaPageFootprint, b: MediaPageFootprint, gap: Float): Boolean {
        val g = gap.coerceAtLeast(0f)
        // 快速 AABB（含 gap）分离
        if (a.bounds.right + g <= b.bounds.left + 0.01f ||
            b.bounds.right + g <= a.bounds.left + 0.01f ||
            a.bounds.bottom + g <= b.bounds.top + 0.01f ||
            b.bounds.bottom + g <= a.bounds.top + 0.01f) return false
        if (polygonsOverlap(a, b)) return true
        if (g <= 0.01f) return false
        return edgesWithinGap(a.rings, b.rings, g)
    }

    private fun polygonsOverlap(a: MediaPageFootprint, b: MediaPageFootprint): Boolean {
        // 边相交
        for (ra in a.rings) for (rb in b.rings) {
            val pa = ra.points; val pb = rb.points
            if (pa.size < 2 || pb.size < 2) continue
            for (i in pa.indices) {
                val a1 = pa[i]; val a2 = pa[(i + 1) % pa.size]
                for (j in pb.indices) {
                    if (segmentsIntersect(a1, a2, pb[j], pb[(j + 1) % pb.size])) return true
                }
            }
        }
        // 任一顶点落在对方实体轮廓内（洞内自然为 false）
        for (ra in a.rings) for (p in ra.points) if (b.contains(p.x, p.y)) return true
        for (rb in b.rings) for (p in rb.points) if (a.contains(p.x, p.y)) return true
        return false
    }

    private fun segmentsIntersect(a: MediaPoint, b: MediaPoint, c: MediaPoint, d: MediaPoint): Boolean {
        fun orient(p: MediaPoint, q: MediaPoint, r: MediaPoint): Float =
            (q.x - p.x) * (r.y - p.y) - (q.y - p.y) * (r.x - p.x)
        val eps = 1e-5f
        val o1 = orient(a, b, c); val o2 = orient(a, b, d)
        val o3 = orient(c, d, a); val o4 = orient(c, d, b)
        return ((o1 > eps && o2 < -eps) || (o1 < -eps && o2 > eps)) &&
            ((o3 > eps && o4 < -eps) || (o3 < -eps && o4 > eps))
    }

    private fun edgesWithinGap(ra: List<com.sideroca.shinian.core.model.MediaRing>, rb: List<com.sideroca.shinian.core.model.MediaRing>, gap: Float): Boolean {
        val eps2 = (gap + 0.01f) * (gap + 0.01f)
        fun pointSegDist2(p: MediaPoint, a: MediaPoint, b: MediaPoint): Float {
            val dx = b.x - a.x; val dy = b.y - a.y
            val len2 = dx * dx + dy * dy
            if (len2 <= 1e-8f) {
                val ex = p.x - a.x; val ey = p.y - a.y
                return ex * ex + ey * ey
            }
            val t = (((p.x - a.x) * dx + (p.y - a.y) * dy) / len2).coerceIn(0f, 1f)
            val x = a.x + t * dx; val y = a.y + t * dy
            val ex = p.x - x; val ey = p.y - y
            return ex * ex + ey * ey
        }
        for (ringA in ra) {
            val pa = ringA.points; if (pa.size < 2) continue
            for (ringB in rb) {
                val pb = ringB.points; if (pb.size < 2) continue
                for (i in pa.indices) {
                    val a1 = pa[i]; val a2 = pa[(i + 1) % pa.size]
                    for (j in pb.indices) {
                        val b1 = pb[j]; val b2 = pb[(j + 1) % pb.size]
                        if (pointSegDist2(a1, b1, b2) <= eps2 ||
                            pointSegDist2(a2, b1, b2) <= eps2 ||
                            pointSegDist2(b1, a1, a2) <= eps2 ||
                            pointSegDist2(b2, a1, a2) <= eps2) return true
                    }
                }
            }
        }
        return false
    }
}
