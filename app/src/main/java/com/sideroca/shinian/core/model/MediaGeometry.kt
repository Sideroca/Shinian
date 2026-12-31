package com.sideroca.shinian.core.model

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** 页内本地坐标的轴对齐矩形（left/top/right/bottom）。 */
data class MediaBox(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f

    fun contains(x: Float, y: Float, eps: Float = 0.01f): Boolean =
        x >= left - eps && x <= right + eps && y >= top - eps && y <= bottom + eps
}

/**
 * 媒体占位框/显示框的唯一纯 JVM 几何规则：
 * - 占位框：排版/命中/选择/插入避让/面积滑条；x/y 是占位框左上角；
 * - 显示框：与占位框同一矩形（形状只负责裁切）；旧数据未 unified 时保留兼容分支；
 * - 旋转：只作用于视觉，在固定占位矩形内缩放/裁切，不再用旋转 AABB 反向撑大占位框。
 */
object MediaGeometry {

    /**
     * 统一面积：把旧数据里“显示框/占位框”两套尺寸合并成一份，保持原比例。
     * - 只给单边 placeholder 覆盖时，用原显示宽高比补全另一边，避免比例失真；
     * - 清掉 placeholder* 覆盖/placeholderFixed/shapeAspectRatio（形状只裁切，不再缩显示框）；
     * - 形状参数/旋转/位置保留。旧笔记加载时调用，之后绘制/排版/命中/拖动同源。
     */
    fun unifiedArea(pl: MediaPlacement): MediaPlacement {
        val displayW = pl.width.takeIf { it.isFinite() && it > 0.01f } ?: 1f
        val displayH = pl.height.takeIf { it.isFinite() && it > 0.01f } ?: 1f
        val ratio = displayW / displayH
        val pw = pl.placeholderWidth?.takeIf { it.isFinite() && it > 0.01f }
        val ph = pl.placeholderHeight?.takeIf { it.isFinite() && it > 0.01f }
        val scale = pl.placeholderScale.takeIf { it.isFinite() && it > 0.01f } ?: 1f
        val w: Float
        val h: Float
        when {
            pw != null && ph != null -> {
                w = pw
                h = ph
            }
            pw != null -> {
                w = pw
                h = (pw / ratio).takeIf { it.isFinite() && it > 0.01f } ?: displayH
            }
            ph != null -> {
                h = ph
                w = (ph * ratio).takeIf { it.isFinite() && it > 0.01f } ?: displayW
            }
            else -> {
                w = (displayW * scale).takeIf { it.isFinite() && it > 0.01f } ?: displayW
                h = (displayH * scale).takeIf { it.isFinite() && it > 0.01f } ?: displayH
            }
        }
        if (!pl.hasPlaceholderOverride && !pl.placeholderFixed && pl.shapeAspectRatio <= 0f &&
            pl.width == w && pl.height == h
        ) return pl
        return pl.copy(
            width = w,
            height = h,
            placeholderWidth = null,
            placeholderHeight = null,
            placeholderScale = 1f,
            placeholderFixed = false,
            shapeAspectRatio = 0f
        )
    }

    fun occupancyBox(pl: MediaPlacement): MediaBox =
        MediaBox(pl.x, pl.y, pl.x + pl.occupancyWidth, pl.y + pl.occupancyHeight)

    /** 显示框：无占位覆盖/宽高比时与旧 placement 矩形逐值相等，保证旧笔记默认行为零变化。 */
    fun displayBox(pl: MediaPlacement): MediaBox {
        if (!pl.hasPlaceholderOverride && pl.shapeAspectRatio <= 0f) {
            return MediaBox(pl.x, pl.y, pl.x + pl.width, pl.y + pl.height)
        }
        val occ = occupancyBox(pl)
        var w = pl.width.coerceAtLeast(0f)
        var h = pl.height.coerceAtLeast(0f)
        val ratio = pl.shapeAspectRatio
        if (ratio > 0f && w > 0f && h > 0f) {
            val cur = w / h
            if (cur > ratio) w = h * ratio else h = w / ratio
        }
        return MediaBox(
            occ.centerX - w / 2f,
            occ.centerY - h / 2f,
            occ.centerX + w / 2f,
            occ.centerY + h / 2f
        )
    }

    /** 布局/避让用占位框：旋转只作用于视觉，不再用旋转 AABB 向上扩行高。 */
    fun rotatedOccupancyBounds(pl: MediaPlacement): MediaBox = occupancyBox(pl)

    /** 旋转后视觉矩形在原占位框内的等比缩放系数（<=1）；旋转不会撑大行高/占位框。 */
    fun visualRotationScale(pl: MediaPlacement): Float {
        val occ = occupancyBox(pl)
        if (occ.width <= 0.01f || occ.height <= 0.01f) return 1f
        val deg = ((pl.rotationDeg % 360f) + 360f) % 360f
        if (deg < 0.01f || kotlin.math.abs(deg - 360f) < 0.01f) return 1f
        val disp = displayBox(pl)
        val w = disp.width.coerceAtLeast(0.01f)
        val h = disp.height.coerceAtLeast(0.01f)
        val rad = Math.toRadians(deg.toDouble())
        val c = kotlin.math.abs(kotlin.math.cos(rad)).toFloat()
        val s = kotlin.math.abs(kotlin.math.sin(rad)).toFloat()
        val bw = c * w + s * h
        val bh = s * w + c * h
        if (bw <= 0.01f || bh <= 0.01f) return 1f
        return minOf(1f, occ.width / bw, occ.height / bh).coerceAtLeast(0.01f)
    }

    /** 点是否落在占位框内；命中按统一占位矩形，不按旋转 AABB/显示形状裁切。 */
    fun occupancyContains(pl: MediaPlacement, x: Float, y: Float, eps: Float = 0.01f): Boolean {
        val occ = occupancyBox(pl)
        if (occ.width <= 0f || occ.height <= 0f) return false
        return occ.contains(x, y, eps)
    }

    /** 归一化轮廓源：优先使用显式 footprint，否则由旧 shape/customPolygonPoints 派生；非法回退矩形。 */
    fun footprintOf(pl: MediaPlacement): MediaFootprint {
        val explicit = pl.footprint?.sanitized()
        if (explicit != null) return explicit
        val disp = displayBox(pl)
        val unit: List<MediaPoint> = when (pl.shape) {
            MediaShape.RECT -> rectUnit()
            // 旧 CIRCLE 规则：非正方形显示框里是居中正圆（半径=短边/2），不是铺满框的椭圆；
            // OVAL 才是铺满显示框的椭圆。
            MediaShape.CIRCLE -> circleUnitInBox(disp.width, disp.height, 48)
            MediaShape.OVAL -> ellipseUnit(48)
            MediaShape.ROUND, MediaShape.CAPSULE -> {
                val r = effectiveCornerRadius(pl, disp)
                val rx = if (disp.width > 0.01f) (r / disp.width).coerceIn(0f, 0.5f) else 0f
                val ry = if (disp.height > 0.01f) (r / disp.height).coerceIn(0f, 0.5f) else 0f
                roundedRectUnit(rx, ry, 8)
            }
            MediaShape.CUSTOM -> MediaPolygonGeometry.parse(pl.customPolygonPoints, disp.width, disp.height)
                .map { MediaPoint(it.x, it.y) }
                .takeIf { it.size >= 3 } ?: rectUnit()
        }
        return (MediaFootprint(listOf(MediaRing(unit))).sanitized()
            ?: MediaFootprint(listOf(MediaRing(rectUnit()))))
    }

    /** 页内最终可见轮廓：归一化 rings → 显示框 → 绕占位框中心旋转 → visualRotationScale → 裁进占位框。 */
    fun pageFootprint(pl: MediaPlacement): MediaPageFootprint {
        val fp = footprintOf(pl)
        val occ = occupancyBox(pl)
        val disp = displayBox(pl)
        val fit = visualRotationScale(pl)
        val rad = Math.toRadians(pl.rotationDeg.toDouble())
        val c = cos(rad).toFloat()
        val s = sin(rad).toFloat()
        fun mapPoint(p: MediaPoint): MediaPoint {
            var x = disp.left + p.x.coerceIn(0f, 1f) * disp.width
            var y = disp.top + p.y.coerceIn(0f, 1f) * disp.height
            val dx = x - occ.centerX
            val dy = y - occ.centerY
            val rx = occ.centerX + (dx * c - dy * s) * fit
            val ry = occ.centerY + (dx * s + dy * c) * fit
            x = rx
            y = ry
            return MediaPoint(x, y)
        }
        val rings = ArrayList<MediaRing>()
        for (ring in fp.rings) {
            val mapped = ring.points.map { mapPoint(it) }
            val clipped = clipRingToBox(mapped, occ)
            if (clipped.size >= 3) rings.add(MediaRing(clipped))
        }
        if (rings.isEmpty()) rings.add(MediaRing(rectUnit().map { p ->
            MediaPoint(occ.left + p.x * occ.width, occ.top + p.y * occ.height)
        }))
        var x0 = Float.MAX_VALUE; var y0 = Float.MAX_VALUE
        var x1 = -Float.MAX_VALUE; var y1 = -Float.MAX_VALUE
        for (ring in rings) for (p in ring.points) {
            if (p.x < x0) x0 = p.x
            if (p.x > x1) x1 = p.x
            if (p.y < y0) y0 = p.y
            if (p.y > y1) y1 = p.y
        }
        val bounds = if (x0 <= x1 && y0 <= y1) MediaBox(x0, y0, x1, y1)
        else MediaBox(occ.left, occ.top, occ.right, occ.bottom)
        return MediaPageFootprint(rings, bounds)
    }

    /** 视觉命中：按真实页内轮廓（even-odd），空角/凹口/洞不算媒体。 */
    fun footprintContains(pl: MediaPlacement, x: Float, y: Float): Boolean =
        pageFootprint(pl).contains(x, y)

    private fun rectUnit(): List<MediaPoint> = listOf(
        MediaPoint(0f, 0f), MediaPoint(1f, 0f), MediaPoint(1f, 1f), MediaPoint(0f, 1f)
    )

    private fun circleUnitInBox(boxW: Float, boxH: Float, segments: Int): List<MediaPoint> {
        val n = segments.coerceAtLeast(12)
        val w = boxW.coerceAtLeast(0.01f)
        val h = boxH.coerceAtLeast(0.01f)
        val short = min(w, h)
        val rx = (short / w) * 0.5f
        val ry = (short / h) * 0.5f
        val out = ArrayList<MediaPoint>(n)
        for (i in 0 until n) {
            val a = 2.0 * Math.PI * i / n
            out.add(MediaPoint(0.5f + cos(a).toFloat() * rx, 0.5f + sin(a).toFloat() * ry))
        }
        return out
    }

    private fun ellipseUnit(segments: Int): List<MediaPoint> {
        val n = segments.coerceAtLeast(12)
        val out = ArrayList<MediaPoint>(n)
        for (i in 0 until n) {
            val a = 2.0 * Math.PI * i / n
            out.add(MediaPoint(0.5f + 0.5f * cos(a).toFloat(), 0.5f + 0.5f * sin(a).toFloat()))
        }
        return out
    }

    private fun roundedRectUnit(rx: Float, ry: Float, arcSteps: Int): List<MediaPoint> {
        val steps = arcSteps.coerceAtLeast(2)
        val out = ArrayList<MediaPoint>()
        fun corner(cx: Float, cy: Float, startDeg: Double, endDeg: Double) {
            for (i in 0..steps) {
                val a = Math.toRadians(startDeg + (endDeg - startDeg) * i / steps)
                out.add(MediaPoint(
                    (cx + cos(a).toFloat() * rx).coerceIn(0f, 1f),
                    (cy + sin(a).toFloat() * ry).coerceIn(0f, 1f)
                ))
            }
        }
        corner(1f - rx, ry, -90.0, 0.0)
        corner(1f - rx, 1f - ry, 0.0, 90.0)
        corner(rx, 1f - ry, 90.0, 180.0)
        corner(rx, ry, 180.0, 270.0)
        return out
    }

    /** Sutherland–Hodgman：把点环裁进轴对齐占位框（display 溢出占位框时保证轮廓不越框）。 */
    private fun clipRingToBox(points: List<MediaPoint>, box: MediaBox): List<MediaPoint> {
        if (points.isEmpty()) return emptyList()
        // 统一面积后 display==occupancy 且 visualRotationScale 已保证在框内；不越框就不裁剪，
        // 避免对凹多边形做 Sutherland–Hodgman 产生退化桥边。
        if (points.all {
                it.x >= box.left - 0.01f && it.x <= box.right + 0.01f &&
                    it.y >= box.top - 0.01f && it.y <= box.bottom + 0.01f
            }) return points
        var cur = points
        fun clipEdge(inside: (MediaPoint) -> Boolean, intersect: (MediaPoint, MediaPoint) -> MediaPoint) {
            val next = ArrayList<MediaPoint>()
            var prev = cur.last()
            var prevInside = inside(prev)
            for (p in cur) {
                val pin = inside(p)
                if (pin) {
                    if (!prevInside) next.add(intersect(prev, p))
                    next.add(p)
                } else if (prevInside) {
                    next.add(intersect(prev, p))
                }
                prev = p; prevInside = pin
            }
            cur = next
        }
        clipEdge({ it.x >= box.left }, { a, b ->
            val t = if (abs(b.x - a.x) > 1e-6f) (box.left - a.x) / (b.x - a.x) else 0f
            MediaPoint(box.left, a.y + (b.y - a.y) * t)
        })
        clipEdge({ it.x <= box.right }, { a, b ->
            val t = if (abs(b.x - a.x) > 1e-6f) (box.right - a.x) / (b.x - a.x) else 0f
            MediaPoint(box.right, a.y + (b.y - a.y) * t)
        })
        clipEdge({ it.y >= box.top }, { a, b ->
            val t = if (abs(b.y - a.y) > 1e-6f) (box.top - a.y) / (b.y - a.y) else 0f
            MediaPoint(a.x + (b.x - a.x) * t, box.top)
        })
        clipEdge({ it.y <= box.bottom }, { a, b ->
            val t = if (abs(b.y - a.y) > 1e-6f) (box.bottom - a.y) / (b.y - a.y) else 0f
            MediaPoint(a.x + (b.x - a.x) * t, box.bottom)
        })
        return cur
    }

    /** 实际生效圆角（按显示框短边一半封顶；CAPSULE 固定半高/半宽）。 */
    fun effectiveCornerRadius(pl: MediaPlacement, box: MediaBox = displayBox(pl)): Float {
        val maxR = minOf(box.width, box.height).coerceAtLeast(0f) / 2f
        return if (pl.shape == MediaShape.CAPSULE) maxR
        else pl.cornerRadius.coerceAtLeast(0f).coerceAtMost(maxR)
    }
}
