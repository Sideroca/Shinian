package com.sideroca.shinian.core.model

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/** 独立媒体形状预设（只管媒体表现/裁切，不是 FlowRegion）。 */
enum class MediaClipPreset { RECT, TRIANGLE, CIRCLE, ELLIPSE, POLYGON }

/**
 * MediaClipShape 工具层：与 MediaFootprint 共用同一份归一化 rings/crop 表示，不造第二套媒体轮廓。
 * 用户画的形状只决定媒体裁切/渲染/真实轮廓命中，不影响文字流动区域。
 */
object MediaClipShapeOps {
    /** 页面坐标手绘环 → 裁进占位框并归一化 0..1 → MediaFootprint（失败返回 null）。 */
    fun fromPageStroke(
        outerPage: List<MediaPoint>,
        box: MediaBox,
        holesPage: List<List<MediaPoint>> = emptyList(),
        crop: MediaCropRect = MediaCropRect()
    ): MediaFootprint? {
        if (box.width <= 0.01f || box.height <= 0.01f) return null
        val outer = clipRingToBox(outerPage, box)
        if (outer.size < 3) return null
        val rings = ArrayList<MediaRing>()
        rings.add(MediaRing(outer.map { normalize(it, box) }))
        for (h in holesPage) {
            val clipped = clipRingToBox(h, box)
            if (clipped.size >= 3) rings.add(MediaRing(clipped.map { normalize(it, box) }))
        }
        return MediaFootprint(rings, crop).sanitized()
    }

    fun fromNormalized(outer: List<MediaPoint>, holes: List<MediaRing> = emptyList(), crop: MediaCropRect = MediaCropRect()): MediaFootprint? {
        val rings = ArrayList<MediaRing>()
        rings.add(MediaRing(outer))
        rings.addAll(holes)
        return MediaFootprint(rings, crop).sanitized()
    }

    /** 预设归一化轮廓；只给形状，不决定媒体位置/面积。 */
    fun preset(preset: MediaClipPreset, crop: MediaCropRect = MediaCropRect()): MediaFootprint? {
        val outer: List<MediaPoint> = when (preset) {
            MediaClipPreset.RECT -> listOf(
                MediaPoint(0f, 0f), MediaPoint(1f, 0f), MediaPoint(1f, 1f), MediaPoint(0f, 1f)
            )
            MediaClipPreset.TRIANGLE -> listOf(
                MediaPoint(0.5f, 0f), MediaPoint(1f, 1f), MediaPoint(0f, 1f)
            )
            MediaClipPreset.CIRCLE, MediaClipPreset.ELLIPSE -> {
                val n = 48
                (0 until n).map { i ->
                    val a = 2.0 * PI * i / n
                    MediaPoint((0.5 + 0.5 * cos(a)).toFloat().coerceIn(0f, 1f),
                        (0.5 + 0.5 * sin(a)).toFloat().coerceIn(0f, 1f))
                }
            }
            MediaClipPreset.POLYGON -> return null
        }
        return MediaFootprint(listOf(MediaRing(outer)), crop).sanitized()
    }

    /** 归一化轮廓映射回页面盒（预览/画图覆盖层用）。 */
    fun toPageRings(fp: MediaFootprint, box: MediaBox): List<MediaRing> =
        fp.rings.map { ring ->
            MediaRing(ring.points.map { p ->
                MediaPoint(box.left + p.x.coerceIn(0f, 1f) * box.width,
                    box.top + p.y.coerceIn(0f, 1f) * box.height)
            })
        }

    /** 归一化面积（外环减洞，0..1）。 */
    fun normalizedArea(fp: MediaFootprint, fillRule: MediaFillRule = MediaFillRule.EVEN_ODD): Float {
        if (fp.rings.isEmpty()) return 0f
        fun area(points: List<MediaPoint>): Float {
            if (points.size < 3) return 0f
            var s = 0.0
            for (i in points.indices) {
                val a = points[i]; val b = points[(i + 1) % points.size]
                s += a.x.toDouble() * b.y - b.x.toDouble() * a.y
            }
            return (abs(s) / 2.0).toFloat()
        }
        var out = area(fp.rings.first().points)
        for (i in 1 until fp.rings.size) out -= area(fp.rings[i].points)
        return out.coerceIn(0f, 1f)
    }

    fun pageArea(fp: MediaFootprint, box: MediaBox): Float =
        normalizedArea(fp) * box.width.coerceAtLeast(0f) * box.height.coerceAtLeast(0f)

    /** 归一化 even-odd 包含（含边界附近）。 */
    fun containsNormalized(fp: MediaFootprint, x: Float, y: Float, eps: Float = 0.005f): Boolean {
        if (x < -eps || x > 1f + eps || y < -eps || y > 1f + eps) return false
        var inside = false
        for (ring in fp.rings) {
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
                    if ((x - px) * (x - px) + (y - py) * (y - py) <= eps * eps) return true
                }
                if ((a.y > y) != (b.y > y)) {
                    val cx = a.x + (y - a.y) / (b.y - a.y) * (b.x - a.x)
                    if (x < cx) inside = !inside
                }
                j = i
            }
        }
        return inside
    }

    private fun normalize(p: MediaPoint, box: MediaBox) =
        MediaPoint(((p.x - box.left) / box.width).coerceIn(0f, 1f), ((p.y - box.top) / box.height).coerceIn(0f, 1f))

    /**
     * 凸矩形裁剪（Sutherland–Hodgman）；凹多边形也能正确裁到框内。
     * 返回页面坐标的裁后环（不校验自交/退化；最终由 [MediaFootprint.sanitized] 统一拒绝）。
     */
    fun clipRingToBox(points: List<MediaPoint>, box: MediaBox): List<MediaPoint> {
        if (points.size < 3) return emptyList()
        var poly = points.filter { it.x.isFinite() && it.y.isFinite() }.map { MediaPoint(it.x, it.y) }
        if (poly.size < 3) return emptyList()
        fun clipEdge(inside: (MediaPoint) -> Boolean, intersect: (MediaPoint, MediaPoint) -> MediaPoint) {
            if (poly.isEmpty()) return
            val out = ArrayList<MediaPoint>()
            var prev = poly.last()
            var prevIn = inside(prev)
            for (cur in poly) {
                val curIn = inside(cur)
                if (curIn) {
                    if (!prevIn) out.add(intersect(prev, cur))
                    out.add(cur)
                } else if (prevIn) out.add(intersect(prev, cur))
                prev = cur; prevIn = curIn
            }
            poly = out
        }
        clipEdge({ it.x >= box.left }) { a, b -> lerpX(a, b, box.left) }
        clipEdge({ it.x <= box.right }) { a, b -> lerpX(a, b, box.right) }
        clipEdge({ it.y >= box.top }) { a, b -> lerpY(a, b, box.top) }
        clipEdge({ it.y <= box.bottom }) { a, b -> lerpY(a, b, box.bottom) }
        // 去连续重复点
        val out = ArrayList<MediaPoint>()
        for (p in poly) {
            val last = out.lastOrNull()
            if (last == null || abs(last.x - p.x) > 1e-4f || abs(last.y - p.y) > 1e-4f) out.add(p)
        }
        if (out.size > 2 && abs(out.first().x - out.last().x) < 1e-4f && abs(out.first().y - out.last().y) < 1e-4f) out.removeAt(out.size - 1)
        return out
    }

    private fun lerpX(a: MediaPoint, b: MediaPoint, x: Float): MediaPoint {
        val dx = b.x - a.x
        if (abs(dx) < 1e-7f) return MediaPoint(x, a.y)
        val t = ((x - a.x) / dx).coerceIn(0f, 1f)
        return MediaPoint(x, a.y + (b.y - a.y) * t)
    }

    private fun lerpY(a: MediaPoint, b: MediaPoint, y: Float): MediaPoint {
        val dy = b.y - a.y
        if (abs(dy) < 1e-7f) return MediaPoint(a.x, y)
        val t = ((y - a.y) / dy).coerceIn(0f, 1f)
        return MediaPoint(a.x + (b.x - a.x) * t, y)
    }
}
