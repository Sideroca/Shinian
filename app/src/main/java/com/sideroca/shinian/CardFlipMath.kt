package com.sideroca.shinian

import kotlin.math.abs

/**
 * 首页笔记卡片 3D 翻转的纯数学部分（不依赖 Android View，方便单测）。
 *
 * 约定：
 *  - X 轴 = 绕水平轴旋转（手指上下滑，rotationX）；Y 轴 = 绕垂直轴旋转（手指左右滑，rotationY）。
 *  - progress 是 -1..1 的“翻面进度”：0 = 当前面；±1 = 另一面。角度 = progress × 180°。
 *  - 只有拖到超过阈值（默认 0.5）松手才吸附到另一面；没有速度触发，所以轻扫不会瞬翻。
 *  - 方向符号保留：竖向滑/横向滑可以往左右任一方向翻，由手控制角度，松手回弹或吸附。
 */
object CardFlipMath {

    const val MAX_ANGLE = 180f
    const val SNAP_THRESHOLD = 0.5f
    private const val FACE_SWITCH_PROGRESS = 0.5f

    enum class Axis {
        NONE,
        /** 上下拖：绕水平 X 轴旋转（rotationX） */
        X,
        /** 左右拖：绕垂直 Y 轴旋转（rotationY） */
        Y
    }

    /**
     * 根据手指位移判断本次翻面轴。
     * 位移未超过 touchSlop 时返回 null（还不算开始拖拽）。
     * 横纵差不多时优先用横向（左右旋转）——保持手势稳定，避免斜线时来回跳轴。
     */
    fun axisForDrag(dx: Float, dy: Float, slopPx: Float): Axis? {
        if (abs(dx) < slopPx && abs(dy) < slopPx) return null
        return if (abs(dx) >= abs(dy)) Axis.Y else Axis.X
    }

    fun signedDistance(dx: Float, dy: Float, axis: Axis): Float = when (axis) {
        Axis.X -> dy
        Axis.Y -> dx
        Axis.NONE -> 0f
    }

    /**
     * 完整翻到另一面所需的单轴拖拽距离（屏幕 px）。
     * 按卡片在屏幕上的短边缩放，并夹在 72~150dp，避免大卡片要拖很远、小卡片轻轻一碰就翻。
     */
    fun flipSpanPx(cardMinSideOnScreenPx: Float, density: Float): Float {
        val minPx = 72f * density
        val maxPx = 150f * density
        return (cardMinSideOnScreenPx * 0.9f).coerceIn(minPx, maxPx)
    }

    /** 把拖拽距离换算成相对增量（-1..1）；span <= 0 时返回 0。 */
    fun progressForDelta(deltaPx: Float, spanPx: Float): Float {
        if (spanPx <= 0f) return 0f
        return (deltaPx / spanPx).coerceIn(-1f, 1f)
    }

    /** 进度 -> 旋转角度（-180..180）。 */
    fun angleForProgress(progress: Float): Float = progress.coerceIn(-1f, 1f) * MAX_ANGLE

    /**
     * 松手吸附目标：超过阈值去另一面（±1），否则回当前面（0）。
     * 不接受速度参数，确保不会因为快速轻扫而瞬翻。
     */
    fun snapTarget(progress: Float, threshold: Float = SNAP_THRESHOLD): Float = when {
        progress >= threshold -> 1f
        progress <= -threshold -> -1f
        else -> 0f
    }

    /** 拖拽中何时切换显示另一面（超过 90° 的等价进度）。 */
    fun shouldShowOppositeFace(progress: Float): Boolean =
        abs(progress.coerceIn(-1f, 1f)) >= FACE_SWITCH_PROGRESS

    /** 3D 透视的相机距离（px）：卡片越大放得越远，透视感保持轻量不夸张。 */
    fun cameraDistancePx(widthPx: Int, heightPx: Int): Float {
        val maxSide = maxOf(widthPx, heightPx).coerceAtLeast(1)
        return 8f * maxSide
    }

    /** 吸附动画时长（ms）：离目标越远越久，但整体保持轻快。 */
    fun settleDurationMs(distanceToTarget: Float): Long {
        val d = abs(distanceToTarget).coerceIn(0f, 1f)
        return (130f + 110f * d).toLong()
    }
}
