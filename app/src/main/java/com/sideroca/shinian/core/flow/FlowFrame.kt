package com.sideroca.shinian.core.flow

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** 二维向量（页面坐标，y 向下）。 */
data class FlowVec(val x: Float, val y: Float) {
    val length: Float get() = hypot(x, y)
    fun normalized(): FlowVec {
        val l = length
        return if (l > 1e-6f) FlowVec(x / l, y / l) else FlowVec(1f, 0f)
    }
    operator fun plus(o: FlowVec) = FlowVec(x + o.x, y + o.y)
    operator fun minus(o: FlowVec) = FlowVec(x - o.x, y - o.y)
    operator fun times(s: Float) = FlowVec(x * s, y * s)
    fun dot(o: FlowVec): Float = x * o.x + y * o.y
    fun cross(o: FlowVec): Float = x * o.y - y * o.x
    /** 旋转角度（度，屏幕坐标正=视觉顺时针）。 */
    fun rotated(deg: Float): FlowVec {
        val r = Math.toRadians(deg.toDouble())
        val c = cos(r).toFloat(); val s = sin(r).toFloat()
        return FlowVec(x * c - y * s, x * s + y * c)
    }
}

/**
 * 二维流向坐标系：
 * - primary 是字前进/主线方向 (u)；
 * - secondary 是换行/换列方向 (v)，默认 primary 顺时针 90°；允许非正交剪切；
 * - origin 是 u/v=0 的页面原点。
 * 默认仍是横排左上→右下：primary=(1,0), secondary=(0,1)。
 */
data class FlowFrame(
    val origin: FlowPoint = FlowPoint(0f, 0f),
    val primary: FlowVec = FlowVec(1f, 0f),
    val secondary: FlowVec? = null
) {
    val uAxis: FlowVec get() = primary.normalized()
    val vAxis: FlowVec get() = secondary?.normalized() ?: uAxis.rotated(90f)
    val determinant: Float get() = uAxis.cross(vAxis)

    /** 页面坐标 → 流向坐标 (u,v)；非正交剪切也可逆。 */
    fun toFlow(page: FlowPoint): FlowPoint? {
        val det = determinant
        if (abs(det) < 1e-6f) return null
        val dx = page.x - origin.x; val dy = page.y - origin.y
        val u = (dx * vAxis.y - vAxis.x * dy) / det
        val v = (uAxis.x * dy - dx * uAxis.y) / det
        return FlowPoint(u, v)
    }

    /** 流向坐标 (u,v) → 页面坐标。 */
    fun toPage(u: Float, v: Float): FlowPoint = FlowPoint(
        origin.x + uAxis.x * u + vAxis.x * v,
        origin.y + uAxis.y * u + vAxis.y * v
    )

    /** 页面点沿当前 frame 的文本行起点/终点极值角（用于无锚点默认起止）。 */
    fun cornerExtremes(bounds: FlowBounds): Pair<FlowPoint, FlowPoint>? {
        val corners = listOf(
            FlowPoint(bounds.left, bounds.top), FlowPoint(bounds.right, bounds.top),
            FlowPoint(bounds.right, bounds.bottom), FlowPoint(bounds.left, bounds.bottom)
        )
        val mapped = corners.mapNotNull { page -> toFlow(page)?.let { page to it } }
            .ifEmpty { return null }
        val start = mapped.minWithOrNull(compareBy<Pair<FlowPoint, FlowPoint>>({ it.second.y }, { it.second.x }))?.first ?: return null
        val end = mapped.maxWithOrNull(compareBy<Pair<FlowPoint, FlowPoint>>({ it.second.y }, { it.second.x }))?.first ?: return null
        return start to end
    }

    companion object {
        val HORIZONTAL_LTR = FlowFrame(FlowPoint(0f, 0f), FlowVec(1f, 0f), FlowVec(0f, 1f))
        /** 竖排左起：每列上→下，列左→右（不是默认，仅显式预设）。 */
        fun verticalLtr(origin: FlowPoint = FlowPoint(0f, 0f)) =
            FlowFrame(origin, FlowVec(0f, 1f), FlowVec(1f, 0f))
        /** 古式竖排：每列上→下，列右→左（不是默认，仅显式预设）。 */
        fun verticalRtl(origin: FlowPoint = FlowPoint(0f, 0f)) =
            FlowFrame(origin, FlowVec(0f, 1f), FlowVec(-1f, 0f))
        /** 任意角度横排：primary 倾斜 angleDeg，secondary 默认垂直；shearDeg=非正交剪切。 */
        fun angled(origin: FlowPoint = FlowPoint(0f, 0f), angleDeg: Float, shearDeg: Float = 0f): FlowFrame {
            val u = FlowVec(1f, 0f).rotated(angleDeg)
            val v = FlowVec(0f, 1f).rotated(angleDeg + shearDeg)
            return FlowFrame(origin, u, v)
        }
    }
}

/** FlowRibbonPath 上的采样/投影结果：s=沿路径弧长，t=带法向偏移，page=还原页面点。 */
data class FlowPathPoint(
    val s: Float,
    val t: Float,
    val page: FlowPoint,
    val tangent: FlowVec,
    val normal: FlowVec,
    val distance: Float = 0f
)

/**
 * 弯曲/圆柱带状区域的中心线坐标 (s,t)：
 * - centerline 折线/近似曲线；s 为累计弧长，t 为沿法线偏移（px）；
 * - 支持倾斜圆柱连接屏幕左右边：给一条倾斜/弯曲中心线，宽度由调用方传；
 * - 区域实际几何仍由 FlowRegion rings 裁切，这里只做坐标映射/投影。
 */
class FlowRibbonPath(val centerline: List<FlowPoint>) {
    val segments: List<Segment> = buildList {
        for (i in 0 until centerline.size - 1) {
            val a = centerline[i]; val b = centerline[i + 1]
            val dx = b.x - a.x; val dy = b.y - a.y
            val len = hypot(dx, dy)
            if (len > 1e-5f) add(Segment(a, b, FlowVec(dx / len, dy / len), len))
        }
    }
    private val starts: FloatArray = FloatArray(segments.size).also { arr ->
        var s = 0f
        for (i in segments.indices) { arr[i] = s; s += segments[i].length }
    }
    val totalLength: Float = starts.lastOrNull()?.plus(segments.last().length) ?: 0f

    data class Segment(val a: FlowPoint, val b: FlowPoint, val dir: FlowVec, val length: Float) {
        val normal: FlowVec get() = FlowVec(-dir.y, dir.x)
    }

    /** 沿弧长 s 采样，t 为横向偏移（px，沿法线正方向）。 */
    fun sample(sIn: Float, t: Float): FlowPathPoint? {
        if (segments.isEmpty()) return null
        val s = sIn.coerceIn(0f, max(0f, totalLength))
        var idx = segments.lastIndex
        for (i in segments.indices) {
            if (s <= starts[i] + segments[i].length + 1e-4f) { idx = i; break }
        }
        val seg = segments[idx]
        val local = (s - starts[idx]).coerceIn(0f, seg.length)
        val bx = seg.a.x + seg.dir.x * local
        val by = seg.a.y + seg.dir.y * local
        val n = seg.normal
        return FlowPathPoint(s, t, FlowPoint(bx + n.x * t, by + n.y * t), seg.dir, n)
    }

    /** 页面点 → 最近中心线柱坐标 (s,t)，distance 为到中心线距离。 */
    fun project(point: FlowPoint): FlowPathPoint? {
        if (segments.isEmpty()) return null
        var best: FlowPathPoint? = null
        var bestD = Float.MAX_VALUE
        for (i in segments.indices) {
            val seg = segments[i]
            val dx = point.x - seg.a.x; val dy = point.y - seg.a.y
            val along = (dx * seg.dir.x + dy * seg.dir.y).coerceIn(0f, seg.length)
            val cx = seg.a.x + seg.dir.x * along
            val cy = seg.a.y + seg.dir.y * along
            val d = hypot((point.x - cx).toDouble(), (point.y - cy).toDouble()).toFloat()
            if (d < bestD) {
                bestD = d
                val n = seg.normal
                val t = (point.x - cx) * n.x + (point.y - cy) * n.y
                best = FlowPathPoint(starts[i] + along, t, FlowPoint(cx, cy), seg.dir, n, d)
            }
        }
        return best
    }

    fun contains(point: FlowPoint, width: Float): Boolean {
        val p = project(point) ?: return false
        return abs(p.t) <= width * 0.5f + 0.01f
    }

    /** 整段带状宽度内点生成外轮廓（用于粗略预览/测试；不是最终 FlowRegion 几何替换）。 */
    fun ribbonOutline(width: Float, samplesPerSegment: Int = 1): List<FlowPoint> {
        if (segments.isEmpty() || width <= 0f) return emptyList()
        val half = width * 0.5f
        val left = ArrayList<FlowPoint>()
        val right = ArrayList<FlowPoint>()
        val steps = max(1, samplesPerSegment)
        for (i in segments.indices) {
            val seg = segments[i]
            val mid = if (steps == 1) listOf(FlowPoint(seg.a.x, seg.a.y))
            else (0 until steps).map { k ->
                val u = k.toFloat() / steps
                FlowPoint(seg.a.x + (seg.b.x - seg.a.x) * u, seg.a.y + (seg.b.y - seg.a.y) * u)
            }
            for (p in mid) {
                left.add(FlowPoint(p.x + seg.normal.x * half, p.y + seg.normal.y * half))
                right.add(FlowPoint(p.x - seg.normal.x * half, p.y - seg.normal.y * half))
            }
        }
        val last = segments.last()
        left.add(FlowPoint(last.b.x + last.normal.x * half, last.b.y + last.normal.y * half))
        right.add(FlowPoint(last.b.x - last.normal.x * half, last.b.y - last.normal.y * half))
        return left + right.asReversed()
    }

    companion object {
        fun straight(a: FlowPoint, b: FlowPoint) = FlowRibbonPath(listOf(a, b))
    }
}
