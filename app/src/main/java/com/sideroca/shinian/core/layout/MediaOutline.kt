package com.sideroca.shinian.core.layout

import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.MediaBox
import com.sideroca.shinian.core.model.MediaGeometry
import com.sideroca.shinian.core.model.MediaPlacement
import com.sideroca.shinian.core.model.MediaShape
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

data class Point2(val x: Float, val y: Float)
data class PolyRing(val points: List<Point2>)

/**
 * 媒体布局轮廓（页内坐标，已按占位框定位并旋转）。
 * rings[0] 为外轮廓，rings[1..] 为洞（even-odd 规则）。
 */
data class MediaOutline(
    val blockId: BlockId,
    val rings: List<PolyRing>,
    val bounds: RegionBounds,
    val source: String = "customPolygon"
) {
    /** 单扫描线媒体占据的 x 区间（even-odd，未加文字 gap）。 */
    fun scanlineSpans(y: Float): List<XSpan> {
        val xs = ArrayList<Float>()
        for (ring in rings) {
            val pts = ring.points
            if (pts.size < 3) continue
            var j = pts.size - 1
            for (i in pts.indices) {
                val a = pts[j]
                val b = pts[i]
                val ay = a.y
                val by = b.y
                if ((ay <= y && by > y) || (by <= y && ay > y)) {
                    val t = (y - ay) / (by - ay)
                    xs.add(a.x + t * (b.x - a.x))
                }
                j = i
            }
        }
        if (xs.size < 2) return emptyList()
        xs.sort()
        val out = ArrayList<XSpan>(xs.size / 2)
        var i = 0
        while (i + 1 < xs.size) {
            val l = xs[i]
            val r = xs[i + 1]
            if (r > l + 0.01f) out.add(XSpan(l, r))
            i += 2
        }
        return out
    }

    fun criticalYs(): List<Float> {
        val ys = ArrayList<Float>()
        for (ring in rings) for (p in ring.points) ys.add(p.y)
        return ys
    }
}

object MediaOutlines {
    private const val MAX_POINTS = 4096

    /** 把旧矩形媒体（旋转后 AABB）转成 4 点多边形，供新几何统一走障碍查询。 */
    fun fromRect(blockId: BlockId, rect: MediaRect): MediaOutline {
        val pts = listOf(
            Point2(rect.x0, rect.y0),
            Point2(rect.x1, rect.y0),
            Point2(rect.x1, rect.y1),
            Point2(rect.x0, rect.y1)
        )
        return MediaOutline(
            blockId = blockId,
            rings = listOf(PolyRing(pts)),
            bounds = RegionBounds(rect.x0, rect.x1, rect.y0, rect.y1),
            source = "rect"
        )
    }

    /**
     * 从 MediaPlacement 的显示形状生成布局轮廓（纯 JVM）。
     * - 轮廓以占位框为边界：形状按显示框归一化后映射到占位框；
     * - 旋转只作用于视觉（在占位框内缩放/裁切），布局轮廓不再旋转扩出原占位框；
     * - 只有 customShapePath、没有 customPolygonPoints 时返回 null（安全回退占位矩形）；
     * - 非法/退化轮廓返回 null。
     */
    fun fromPlacement(pl: MediaPlacement, contentWidth: Float = Float.MAX_VALUE): MediaOutline? {
        val occ: MediaBox = MediaGeometry.occupancyBox(pl)
        val disp: MediaBox = MediaGeometry.displayBox(pl)
        if (!occ.width.isFinite() || !occ.height.isFinite() || occ.width <= 0.01f || occ.height <= 0.01f) return null
        if (!disp.width.isFinite() || !disp.height.isFinite() || disp.width <= 0.01f || disp.height <= 0.01f) return null

        val unit: List<Point2> = when (pl.shape) {
            MediaShape.RECT -> listOf(
                Point2(0f, 0f), Point2(1f, 0f), Point2(1f, 1f), Point2(0f, 1f)
            )
            MediaShape.CIRCLE, MediaShape.OVAL -> ellipseUnit(48)
            MediaShape.ROUND, MediaShape.CAPSULE -> {
                val r = MediaGeometry.effectiveCornerRadius(pl, disp)
                val rx = (r / disp.width).coerceIn(0f, 0.5f)
                val ry = (r / disp.height).coerceIn(0f, 0.5f)
                roundedRectUnit(rx, ry, 8)
            }
            MediaShape.CUSTOM -> parsePolygonPointsUnit(pl.customPolygonPoints, disp.width, disp.height)
        } ?: return null
        if (unit.size < 3 || unit.size > MAX_POINTS) return null

        // 归一化形状映射到占位框；轮廓与视觉同变换：绕占位框中心旋转，
        // 再按 visualRotationScale 在占位框内等比缩放（不会向上/向外撑大布局框）。
        val mapped = unit.map { p ->
            Point2(
                occ.left + p.x.coerceIn(0f, 1f) * occ.width,
                occ.top + p.y.coerceIn(0f, 1f) * occ.height
            )
        }
        val rotated = rotatePoints(mapped, occ.centerX, occ.centerY, pl.rotationDeg)
        val fit = MediaGeometry.visualRotationScale(pl)
        val finalPts = if (kotlin.math.abs(fit - 1f) > 0.001f) {
            rotated.map { p ->
                Point2(
                    occ.centerX + (p.x - occ.centerX) * fit,
                    occ.centerY + (p.y - occ.centerY) * fit
                )
            }
        } else rotated
        val bounds = boundsOf(finalPts) ?: return null
        if (!isUsablePolygon(finalPts)) return null
        return MediaOutline(
            blockId = BlockId(""), // 调用方按需要可 copy 成真实 media blockId（仅诊断/查询用）
            rings = listOf(PolyRing(finalPts)),
            bounds = bounds,
            source = pl.shape.name.lowercase()
        )
    }

    internal fun parsePolygonPointsUnit(raw: String, boxWidth: Float, boxHeight: Float): List<Point2>? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        val pairs = text.split(';', '\n', '|')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .mapNotNull { seg ->
                val nums = seg.replace(',', ' ').trim().split(Regex("\\s+"))
                if (nums.size < 2) null else {
                    val x = nums[0].toFloatOrNull() ?: return@mapNotNull null
                    val y = nums[1].toFloatOrNull() ?: return@mapNotNull null
                    if (!x.isFinite() || !y.isFinite()) return@mapNotNull null
                    x to y
                }
            }
        if (pairs.size < 3 || pairs.size > MAX_POINTS) return null
        val normalized = pairs.all { (x, y) -> x in 0f..1f && y in 0f..1f }
        if (boxWidth <= 0.01f || boxHeight <= 0.01f) return null
        return pairs.map { (x, y) ->
            if (normalized) Point2(x, y)
            else Point2((x / boxWidth).coerceIn(0f, 1f), (y / boxHeight).coerceIn(0f, 1f))
        }
    }

    internal fun rotatePoints(points: List<Point2>, cx: Float, cy: Float, deg: Float): List<Point2> {
        if (abs(deg) < 0.001f) return points
        val rad = Math.toRadians(deg.toDouble())
        val c = cos(rad).toFloat()
        val s = sin(rad).toFloat()
        return points.map { p ->
            val dx = p.x - cx
            val dy = p.y - cy
            Point2(cx + dx * c - dy * s, cy + dx * s + dy * c)
        }
    }

    internal fun boundsOf(points: List<Point2>): RegionBounds? {
        if (points.isEmpty()) return null
        var x0 = Float.MAX_VALUE
        var y0 = Float.MAX_VALUE
        var x1 = -Float.MAX_VALUE
        var y1 = -Float.MAX_VALUE
        for (p in points) {
            if (!p.x.isFinite() || !p.y.isFinite()) return null
            if (p.x < x0) x0 = p.x
            if (p.x > x1) x1 = p.x
            if (p.y < y0) y0 = p.y
            if (p.y > y1) y1 = p.y
        }
        return RegionBounds(x0, x1, y0, y1)
    }

    private fun isUsablePolygon(points: List<Point2>): Boolean {
        if (points.size < 3 || points.size > MAX_POINTS) return false
        var area2 = 0.0
        for (i in points.indices) {
            val a = points[i]
            val b = points[(i + 1) % points.size]
            if (!a.x.isFinite() || !a.y.isFinite() || !b.x.isFinite() || !b.y.isFinite()) return false
            area2 += a.x.toDouble() * b.y - b.x.toDouble() * a.y
        }
        if (abs(area2) < 1e-4) return false
        // 退化重复点：全点距离极小也视为无效。
        var minX = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE
        var minY = Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
        for (p in points) {
            minX = min(minX, p.x); maxX = max(maxX, p.x)
            minY = min(minY, p.y); maxY = max(maxY, p.y)
        }
        return (maxX - minX) > 0.01f && (maxY - minY) > 0.01f
    }

    private fun ellipseUnit(segments: Int): List<Point2> {
        val out = ArrayList<Point2>(segments)
        val n = segments.coerceAtLeast(12)
        for (i in 0 until n) {
            val a = (2.0 * Math.PI * i / n)
            out.add(Point2(0.5f + 0.5f * cos(a).toFloat(), 0.5f + 0.5f * sin(a).toFloat()))
        }
        return out
    }

    private fun roundedRectUnit(rx: Float, ry: Float, arcSteps: Int): List<Point2> {
        val steps = arcSteps.coerceAtLeast(2)
        val out = ArrayList<Point2>()
        // 稳妥的“四角圆弧”顺时针一圈（避免自交）。
        fun corner(cx: Float, cy: Float, startDeg: Double, endDeg: Double) {
            for (i in 0..steps) {
                val a = Math.toRadians(startDeg + (endDeg - startDeg) * i / steps)
                out.add(Point2(
                    (cx + cos(a).toFloat() * rx).coerceIn(0f, 1f),
                    (cy + sin(a).toFloat() * ry).coerceIn(0f, 1f)
                ))
            }
        }
        // 以单位框四角为圆心内缩 rx/ry，顺时针走一圈。
        corner(1f - rx, ry, -90.0, 0.0)
        corner(1f - rx, 1f - ry, 0.0, 90.0)
        corner(rx, 1f - ry, 90.0, 180.0)
        corner(rx, ry, 180.0, 270.0)
        return out
    }
}

/**
 * 所有媒体轮廓 + 水平 gap 的障碍查询（纯 JVM）。
 * freeSpans(yTop,yBottom) 返回整条行带都不压媒体的公共可用 x 区间。
 */
class MediaObstacles(
    val outlines: List<MediaOutline>,
    val gap: Float,
    val contentWidth: Float,
    /** 额外保留列/矩形（simpleFlow 其它文字流的固定列），同样按 gap 外扩。 */
    val extraRects: List<MediaRect> = emptyList()
) {
    private val cw = contentWidth.coerceAtLeast(1f)
    private val safeGap = gap.coerceAtLeast(0f)
    val criticalYs: List<Float> = (
        outlines.flatMap { it.criticalYs() } +
            extraRects.flatMap { listOf(it.y0, it.y1) }
        ).filter { it.isFinite() && it < 1e8f }.sorted()

    fun occupiedAt(y: Float): List<XSpan> {
        val raw = ArrayList<XSpan>()
        for (o in outlines) {
            for (s in o.scanlineSpans(y)) {
                val l = (s.x0 - safeGap).coerceIn(0f, cw)
                val r = (s.x1 + safeGap).coerceIn(0f, cw)
                if (r > l + 0.01f) raw.add(XSpan(l, r))
            }
        }
        for (r in extraRects) {
            if (y < r.y0 - 0.001f || y >= r.y1 + 0.001f) continue
            val l = (r.x0 - safeGap).coerceIn(0f, cw)
            val rr = (r.x1 + safeGap).coerceIn(0f, cw)
            if (rr > l + 0.01f) raw.add(XSpan(l, rr))
        }
        if (raw.isEmpty()) return emptyList()
        raw.sortBy { it.x0 }
        val merged = ArrayList<XSpan>()
        for (s in raw) {
            val last = merged.lastOrNull()
            if (last != null && s.x0 <= last.x1 + 0.01f) {
                merged[merged.size - 1] = XSpan(last.x0, max(last.x1, s.x1))
            } else merged.add(s)
        }
        return merged
    }

    private fun sampleYs(yTop: Float, yBottom: Float): List<Float> {
        if (yBottom <= yTop + 0.001f) return listOf((yTop + yBottom) / 2f)
        // 行带只算开区间内部：媒体顶边正好贴在本排底边时不能影响这一排；
        // 媒体底边正好贴在下排顶边时也不能影响下一排。
        val eps = 0.001f
        val lo = yTop + eps
        val hi = yBottom - eps
        if (hi <= lo) return listOf((yTop + yBottom) / 2f)
        val ys = sortedSetOf(lo, hi)
        for (y in criticalYs) {
            if (y > lo + eps && y < hi - eps) ys.add(y)
        }
        val base = ys.toList()
        val out = ArrayList<Float>(base.size * 2)
        out.addAll(base)
        for (i in 0 until base.size - 1) out.add((base[i] + base[i + 1]) / 2f)
        out.sort()
        return out
    }

    fun freeSpans(yTop: Float, yBottom: Float): List<XSpan> {
        val occupied = ArrayList<XSpan>()
        for (sy in sampleYs(yTop, yBottom)) occupied.addAll(occupiedAt(sy))
        if (occupied.isEmpty()) return listOf(XSpan(0f, cw))
        return XSpans.complement(occupied, 0f, cw)
    }

    fun freeSpansAt(y: Float): List<XSpan> {
        val occupied = occupiedAt(y)
        if (occupied.isEmpty()) return listOf(XSpan(0f, cw))
        return XSpans.complement(occupied, 0f, cw)
    }
}
