package com.sideroca.shinian

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * 无限画布视口与命中数学（纯 Kotlin，无 Android 依赖，可直接单测）。
 *
 * 坐标约定：
 *  · 世界坐标 = scale=1 时的屏幕像素（与编辑器观感一致）。
 *  · 屏幕坐标 = View 内像素（左上为原点）。
 *  · 映射：screen = viewCenter + R(rotationDeg) * ((world - center) * scale)
 *  · 不夹取纸边：center / scale 只受 [MIN_SCALE]..[MAX_SCALE] 限制。
 */

data class CanvasBounds(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f

    companion object {
        fun union(items: List<CanvasBounds>): CanvasBounds? {
            if (items.isEmpty()) return null
            var l = Float.POSITIVE_INFINITY
            var t = Float.POSITIVE_INFINITY
            var r = Float.NEGATIVE_INFINITY
            var b = Float.NEGATIVE_INFINITY
            for (it in items) {
                l = min(l, it.left)
                t = min(t, it.top)
                r = max(r, it.right)
                b = max(b, it.bottom)
            }
            if (!l.isFinite() || !t.isFinite() || !r.isFinite() || !b.isFinite()) return null
            return CanvasBounds(l, t, r, b)
        }
    }
}

/** 画布块的世界矩形（带预留 rotation 的命中）。 */
data class BlockRect(
    val id: Long,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val rotation: Float = 0f
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f

    fun contains(worldX: Float, worldY: Float): Boolean {
        if (width <= 0f || height <= 0f) return false
        if (rotation == 0f) {
            return worldX >= left && worldX <= right && worldY >= top && worldY <= bottom
        }
        val rad = Math.toRadians(-rotation.toDouble())
        val c = cos(rad).toFloat()
        val s = sin(rad).toFloat()
        val dx = worldX - centerX
        val dy = worldY - centerY
        val lx = dx * c - dy * s
        val ly = dx * s + dy * c
        return abs(lx) <= width / 2f && abs(ly) <= height / 2f
    }

    /** 旋转后的世界轴对齐包围盒（未旋转直接返回自身）。 */
    fun rotatedBounds(): CanvasBounds {
        if (rotation == 0f) return CanvasBounds(left, top, right, bottom)
        val rad = Math.toRadians(rotation.toDouble())
        val c = cos(rad).toFloat()
        val s = sin(rad).toFloat()
        val hw = width / 2f
        val hh = height / 2f
        val cx = centerX
        val cy = centerY
        val xs = floatArrayOf(-hw, hw, hw, -hw)
        val ys = floatArrayOf(-hh, -hh, hh, hh)
        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        for (i in 0 until 4) {
            val wx = cx + xs[i] * c - ys[i] * s
            val wy = cy + xs[i] * s + ys[i] * c
            minX = min(minX, wx); maxX = max(maxX, wx)
            minY = min(minY, wy); maxY = max(maxY, wy)
        }
        return CanvasBounds(minX, minY, maxX, maxY)
    }

    companion object {
        fun of(id: Long, x: Float, y: Float, width: Float, height: Float, rotation: Float = 0f): BlockRect =
            BlockRect(id, x, y, x + width, y + height, rotation)
    }
}

data class ViewportState(
    var centerX: Float = 0f,
    var centerY: Float = 0f,
    var scale: Float = 1f,
    /** 视口旋转（度）。2D MVP 默认 0；接口已就绪。 */
    var rotationDeg: Float = 0f
) {
    companion object {
        const val MIN_SCALE = 0.02f
        const val MAX_SCALE = 8f

        fun clampScale(s: Float): Float =
            if (!s.isFinite()) 1f else s.coerceIn(MIN_SCALE, MAX_SCALE)
    }

    private fun cosDeg(deg: Float): Float = cos(Math.toRadians(deg.toDouble())).toFloat()
    private fun sinDeg(deg: Float): Float = sin(Math.toRadians(deg.toDouble())).toFloat()

    /** 世界 → 屏幕。 */
    fun worldToScreen(worldX: Float, worldY: Float, viewW: Float, viewH: Float): FloatArray {
        val dx = (worldX - centerX) * scale
        val dy = (worldY - centerY) * scale
        val c = cosDeg(rotationDeg)
        val s = sinDeg(rotationDeg)
        return floatArrayOf(
            viewW / 2f + dx * c - dy * s,
            viewH / 2f + dx * s + dy * c
        )
    }

    /** 屏幕 → 世界。 */
    fun screenToWorld(screenX: Float, screenY: Float, viewW: Float, viewH: Float): FloatArray {
        val dx = screenX - viewW / 2f
        val dy = screenY - viewH / 2f
        val c = cosDeg(rotationDeg)
        val s = sinDeg(rotationDeg)
        val rx = dx * c + dy * s
        val ry = -dx * s + dy * c
        return floatArrayOf(
            centerX + rx / scale,
            centerY + ry / scale
        )
    }

    /** 单指拖动平移：内容跟随手指位移 (dxScreen, dyScreen)。 */
    fun panByScreen(dxScreen: Float, dyScreen: Float) {
        if (!dxScreen.isFinite() || !dyScreen.isFinite()) return
        val c = cosDeg(rotationDeg)
        val s = sinDeg(rotationDeg)
        val wdx = (c * dxScreen + s * dyScreen) / scale
        val wdy = (-s * dxScreen + c * dyScreen) / scale
        centerX -= wdx
        centerY -= wdy
    }

    /**
     * 以屏幕点 (screenX, screenY) 为不动点缩放 factor 倍。
     * 结果夹在 [MIN_SCALE]..[MAX_SCALE]；返回实际新 scale。
     */
    fun zoomAt(
        screenX: Float,
        screenY: Float,
        factor: Float,
        viewW: Float,
        viewH: Float,
        minScale: Float = MIN_SCALE,
        maxScale: Float = MAX_SCALE
    ): Float {
        if (!factor.isFinite() || factor <= 0f) return scale
        val before = screenToWorld(screenX, screenY, viewW, viewH)
        val newScale = (scale * factor).coerceIn(minScale, maxScale)
        if (newScale == scale) return scale
        scale = newScale
        // 令 before 重新落在 (screenX, screenY)：center = world - R^-1(screen - viewCenter) / scale
        val dx = screenX - viewW / 2f
        val dy = screenY - viewH / 2f
        val c = cosDeg(rotationDeg)
        val s = sinDeg(rotationDeg)
        val rx = c * dx + s * dy
        val ry = -s * dx + c * dy
        centerX = before[0] - rx / scale
        centerY = before[1] - ry / scale
        return scale
    }

    /** 设置绝对缩放（保持视口中心不动），返回实际 scale。 */
    fun setScale(newScale: Float): Float {
        scale = clampScale(newScale)
        return scale
    }

    /** 旋转视口（可选接口）：内容绕视口中心旋转。 */
    fun rotateBy(deltaDeg: Float) {
        if (deltaDeg.isFinite()) rotationDeg = ((rotationDeg + deltaDeg) % 360f + 360f) % 360f
    }

    /** Fit 全部：把世界包围盒放进视口（含旋转投影与 padding），并居中。 */
    fun fit(bounds: CanvasBounds, viewW: Float, viewH: Float, paddingPx: Float = 0f, resetRotation: Boolean = false): Boolean {
        if (viewW <= 0f || viewH <= 0f) return false
        if (resetRotation) rotationDeg = 0f
        val availW = (viewW - paddingPx * 2f).coerceAtLeast(1f)
        val availH = (viewH - paddingPx * 2f).coerceAtLeast(1f)
        val rad = Math.toRadians(rotationDeg.toDouble())
        val c = abs(cos(rad)).toFloat()
        val s = abs(sin(rad)).toFloat()
        val projW = bounds.width * c + bounds.height * s
        val projH = bounds.width * s + bounds.height * c
        val sx = if (projW > 0.0001f) availW / projW else MAX_SCALE
        val sy = if (projH > 0.0001f) availH / projH else MAX_SCALE
        scale = clampScale(min(sx, sy))
        centerX = bounds.centerX
        centerY = bounds.centerY
        return true
    }

    fun reset() {
        centerX = 0f
        centerY = 0f
        scale = 1f
        rotationDeg = 0f
    }

    /** 当前屏幕可视区域对应的世界轴对齐包围盒（含旋转），marginPx 为屏幕像素边距。 */
    fun visibleWorldBounds(viewW: Float, viewH: Float, marginPx: Float = 0f): CanvasBounds {
        val corners = arrayOf(
            screenToWorld(-marginPx, -marginPx, viewW, viewH),
            screenToWorld(viewW + marginPx, -marginPx, viewW, viewH),
            screenToWorld(viewW + marginPx, viewH + marginPx, viewW, viewH),
            screenToWorld(-marginPx, viewH + marginPx, viewW, viewH)
        )
        var l = corners[0][0]; var r = l
        var t = corners[0][1]; var b = t
        for (i in 1 until 4) {
            l = min(l, corners[i][0]); r = max(r, corners[i][0])
            t = min(t, corners[i][1]); b = max(b, corners[i][1])
        }
        return CanvasBounds(l, t, r, b)
    }
}

/** 命中测试：屏幕点 → 最上层块（后画的在上）。 */
object CanvasHitTest {
    fun hitWorld(rects: List<BlockRect>, worldX: Float, worldY: Float): BlockRect? {
        for (i in rects.indices.reversed()) {
            if (rects[i].contains(worldX, worldY)) return rects[i]
        }
        return null
    }

    fun hitScreen(
        viewport: ViewportState,
        viewW: Float,
        viewH: Float,
        rects: List<BlockRect>,
        screenX: Float,
        screenY: Float
    ): BlockRect? {
        val w = viewport.screenToWorld(screenX, screenY, viewW, viewH)
        return hitWorld(rects, w[0], w[1])
    }
}
