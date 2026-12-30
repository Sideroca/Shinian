package com.sideroca.shinian.core.model

import java.util.Locale
import kotlin.math.hypot

/** 归一化多边形顶点（0..1，相对媒体显示框；左上 0,0，右下 1,1）。 */
data class MediaPolygonPoint(val x: Float, val y: Float)

/** 最近边信息：edgeIndex 为起点索引，t 为边上参数（0..1），point 为投影点。 */
data class MediaPolygonEdge(
    val edgeIndex: Int,
    val t: Float,
    val distance: Float,
    val point: MediaPolygonPoint
)

data class MediaPolygonMoveResult(
    val points: List<MediaPolygonPoint>,
    val draggedIndex: Int,
    val merged: Boolean
)

/**
 * 自定义多边形形状的纯 JVM 几何/点操作（媒体卡片点编辑器与渲染共用同一套归一化数据）。
 * - 坐标统一归一化 0..1；旧数据里的显示框局部像素在 parse(displayWidth, displayHeight) 时换算成归一化；
 * - 至少 3 点；删除/吸附合并不会让点数低于 3；
 * - 支持凹多边形（只做点/边顺序操作，不限制凸性；当前排版/命中仍是矩形占位框）。
 */
object MediaPolygonGeometry {
    val DEFAULT_RECT: List<MediaPolygonPoint> = listOf(
        MediaPolygonPoint(0f, 0f),
        MediaPolygonPoint(1f, 0f),
        MediaPolygonPoint(1f, 1f),
        MediaPolygonPoint(0f, 1f)
    )

    fun defaultRect(): List<MediaPolygonPoint> = DEFAULT_RECT

    fun isValid(points: List<MediaPolygonPoint>): Boolean =
        points.size >= 3 && points.all { it.x.isFinite() && it.y.isFinite() }

    fun clamp(p: MediaPolygonPoint): MediaPolygonPoint =
        MediaPolygonPoint(p.x.coerceIn(0f, 1f), p.y.coerceIn(0f, 1f))

    /**
     * 解析 "x,y;x,y;..."（也接受换行/| 分隔）。
     * 所有坐标都在 0..1 时按归一化读；否则按显示框局部像素读（需要 displayWidth/Height > 0）并换算/夹到 0..1。
     * 不足 3 点或无法解析返回空列表。
     */
    fun parse(raw: String, displayWidth: Float = 0f, displayHeight: Float = 0f): List<MediaPolygonPoint> {
        val text = raw.trim()
        if (text.isEmpty()) return emptyList()
        val pairs = text.split(';', '\n', '|')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .mapNotNull { seg ->
                val nums = seg.split(Regex("[\\s,]+")).filter { it.isNotEmpty() }
                if (nums.size < 2) null else {
                    val x = nums[0].toFloatOrNull() ?: return@mapNotNull null
                    val y = nums[1].toFloatOrNull() ?: return@mapNotNull null
                    if (!x.isFinite() || !y.isFinite()) null else MediaPolygonPoint(x, y)
                }
            }
        if (pairs.size < 3) return emptyList()
        val normalized = pairs.all { it.x in 0f..1f && it.y in 0f..1f }
        if (normalized) return pairs
        if (displayWidth <= 0f || displayHeight <= 0f) return emptyList()
        return pairs.map {
            MediaPolygonPoint(
                (it.x / displayWidth).coerceIn(0f, 1f),
                (it.y / displayHeight).coerceIn(0f, 1f)
            )
        }
    }

    /** 解析失败/不足 3 点时回退四点矩形；结果始终是归一化 0..1。 */
    fun parseOrDefault(
        raw: String,
        displayWidth: Float = 0f,
        displayHeight: Float = 0f
    ): List<MediaPolygonPoint> =
        parse(raw, displayWidth, displayHeight).takeIf { it.size >= 3 } ?: defaultRect()

    /** 写回 customPolygonPoints 的归一化字符串（最多 4 位小数，去掉多余的 0）。 */
    fun serialize(points: List<MediaPolygonPoint>): String =
        points.joinToString(";") { "${fmt(it.x)},${fmt(it.y)}" }

    private fun fmt(v: Float): String {
        val s = String.format(Locale.US, "%.4f", v.coerceIn(0f, 1f)).trimEnd('0').trimEnd('.')
        return if (s.isEmpty() || s == "-0") "0" else s
    }

    fun distance(a: MediaPolygonPoint, b: MediaPolygonPoint): Float =
        hypot((a.x - b.x).toDouble(), (a.y - b.y).toDouble()).toFloat()

    /** 最近顶点（在 radius 内）；没有返回 null。 */
    fun findVertex(points: List<MediaPolygonPoint>, p: MediaPolygonPoint, radius: Float): Int? {
        var best: Int? = null
        var bestD = radius.coerceAtLeast(0f) + 1e-6f
        for (i in points.indices) {
            val d = distance(points[i], p)
            if (d <= bestD) {
                bestD = d
                best = i
            }
        }
        return best
    }

    /** 最近边（含最后一点→第一点）；不足 3 点返回 null。 */
    fun nearestEdge(points: List<MediaPolygonPoint>, p: MediaPolygonPoint): MediaPolygonEdge? {
        if (points.size < 3) return null
        var best: MediaPolygonEdge? = null
        for (i in points.indices) {
            val a = points[i]
            val b = points[(i + 1) % points.size]
            val dx = b.x - a.x
            val dy = b.y - a.y
            val len2 = dx * dx + dy * dy
            val t = if (len2 <= 1e-9f) 0f else (((p.x - a.x) * dx + (p.y - a.y) * dy) / len2).coerceIn(0f, 1f)
            val proj = MediaPolygonPoint(a.x + dx * t, a.y + dy * t)
            val d = distance(p, proj)
            if (best == null || d < best.distance) {
                best = MediaPolygonEdge(i, t, d, proj)
            }
        }
        return best
    }

    /** 在 edgeIndex 边上（起点到终点，t∈0..1）插入新点；点序保持。 */
    fun insertPointOnEdge(
        points: List<MediaPolygonPoint>,
        edgeIndex: Int,
        t: Float
    ): List<MediaPolygonPoint> {
        if (points.size < 3 || edgeIndex !in points.indices) return points
        val a = points[edgeIndex]
        val b = points[(edgeIndex + 1) % points.size]
        val tt = t.coerceIn(0f, 1f)
        val p = MediaPolygonPoint(a.x + (b.x - a.x) * tt, a.y + (b.y - a.y) * tt)
        val out = points.toMutableList()
        out.add(edgeIndex + 1, p)
        return out
    }

    /** 最长边索引（用于“＋边中点”按钮）；不足 3 点返回 -1。 */
    fun longestEdgeIndex(points: List<MediaPolygonPoint>): Int {
        if (points.size < 3) return -1
        var best = -1
        var bestLen = -1f
        for (i in points.indices) {
            val a = points[i]
            val b = points[(i + 1) % points.size]
            val len = distance(a, b)
            if (len > bestLen) {
                bestLen = len
                best = i
            }
        }
        return best
    }

    /** 删除指定点；少于等于 3 点时保持不变（至少 3 点）。 */
    fun deletePoint(points: List<MediaPolygonPoint>, index: Int): List<MediaPolygonPoint> {
        if (points.size <= 3 || index !in points.indices) return points
        return points.filterIndexed { i, _ -> i != index }
    }

    /**
     * 拖动第 index 个点到 newPoint（夹到 0..1）：
     * 若点数 >3 且与另一个顶点距离 <= snapRadius → 吸附合并（移除被拖点，保留目标点），merged=true。
     * 返回的新点列表可能为 3 点（如 4→3 三角形）。
     */
    fun movePoint(
        points: List<MediaPolygonPoint>,
        index: Int,
        newPoint: MediaPolygonPoint,
        snapRadius: Float
    ): MediaPolygonMoveResult {
        if (index !in points.indices) return MediaPolygonMoveResult(points, index, false)
        val p = clamp(newPoint)
        if (points.size > 3 && snapRadius > 0f) {
            var target = -1
            var bestD = snapRadius + 1e-6f
            for (i in points.indices) {
                if (i == index) continue
                val d = distance(p, points[i])
                if (d <= bestD) {
                    bestD = d
                    target = i
                }
            }
            if (target >= 0) {
                val out = points.toMutableList()
                out.removeAt(index)
                return MediaPolygonMoveResult(out, -1, true)
            }
        }
        val out = points.toMutableList()
        out[index] = p
        return MediaPolygonMoveResult(out, index, false)
    }

    /** 恢复四点矩形（四角顺序：左上、右上、右下、左下）。 */
    fun restoreRect(): List<MediaPolygonPoint> = defaultRect()

    /** 有向面积（只用于诊断/测试；凹多边形同样适用）。 */
    fun signedArea(points: List<MediaPolygonPoint>): Float {
        if (points.size < 3) return 0f
        var sum = 0f
        for (i in points.indices) {
            val a = points[i]
            val b = points[(i + 1) % points.size]
            sum += a.x * b.y - b.x * a.y
        }
        return sum / 2f
    }
}
