package com.sideroca.shinian

import kotlin.math.abs
import kotlin.math.round

/**
 * 首页笔记卡片 3D 翻转的纯数学部分（不依赖 Android View，方便单测）。
 *
 * 约定：
 *  - X 轴 = 绕水平轴旋转（手指上下滑，rotationX）；Y 轴 = 绕垂直轴旋转（手指左右滑，rotationY）。
 *  - progress 是 -1..1 的“当前拖拽进度”：0 = 当前面；±1 = 另一面。角度 = progress × 180°。
 *  - 慢拖/无速度：只有拖到超过阈值（默认 0.5）松手才吸附到另一面；
 *  - 猛地一甩：按松手速度换算角速度，沿当前轴继续转多圈后衰减，最终面由累计角度奇偶决定；
 *    速度低于阈值（或设置里关闭/强度=0）仍走旧 0.5 阈值，所以没有速度的轻扫不会瞬翻。
 *  - 方向符号保留：竖向滑/横向滑可以往左右任一方向翻，由手控制角度，松手回弹或吸附。
 */
object CardFlipMath {

    const val MAX_ANGLE = 180f
    const val SNAP_THRESHOLD = 0.5f
    private const val FACE_SWITCH_PROGRESS = 0.5f

    const val DEFAULT_INERTIA_STRENGTH = 50
    /** 松手角速度低于此值视为“没有甩动”，走旧的 0.5 阈值吸附（deg/s）。 */
    const val MIN_INERTIA_ANGULAR_VELOCITY = 180f
    /** 角速度上限，防止极端快速滑动转出太多圈（deg/s）。 */
    const val MAX_INERTIA_ANGULAR_VELOCITY = 2160f
    /** 惯性指数衰减的时间常数：总附加转角 ≈ 初始角速度 × 此值（秒）。 */
    const val INERTIA_TIME_CONSTANT_SEC = 0.50f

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

    // ───────────────────────── 甩动惯性 ─────────────────────────

    /** 从 VelocityTracker 的屏幕速度里取出当前翻转轴上的带符号速度（px/s）。 */
    fun axisVelocity(vx: Float, vy: Float, axis: Axis): Float = when (axis) {
        Axis.X -> vy
        Axis.Y -> vx
        Axis.NONE -> 0f
    }

    /**
     * 松手速度 → 初始角速度（deg/s）。
     *
     * @param axisVelocityPxPerSec 当前轴上的屏幕速度（px/s，带方向）
     * @param spanPx 完整翻面 180° 对应的拖拽距离（同 flipSpanPx）
     * @param strengthPercent 0..100；50 = 1×（默认中等），100 = 2×；<=0 或关闭时返回 0
     * @param enabled 设置开关；关闭时返回 0（旧行为）
     */
    fun inertiaAngularVelocityDegPerSec(
        axisVelocityPxPerSec: Float,
        spanPx: Float,
        strengthPercent: Int = DEFAULT_INERTIA_STRENGTH,
        enabled: Boolean = true
    ): Float {
        if (!enabled || strengthPercent <= 0 || spanPx <= 0f) return 0f
        val factor = strengthPercent.coerceIn(1, 100) / 50f
        val raw = (axisVelocityPxPerSec / spanPx) * MAX_ANGLE * factor
        return raw.coerceIn(-MAX_INERTIA_ANGULAR_VELOCITY, MAX_INERTIA_ANGULAR_VELOCITY)
    }

    /** 是否有足够速度进入惯性（没有速度的轻扫仍走旧阈值吸附）。 */
    fun shouldUseInertia(angularVelocityDegPerSec: Float): Boolean =
        abs(angularVelocityDegPerSec) >= MIN_INERTIA_ANGULAR_VELOCITY

    /** 惯性衰减模型（指数衰减）总附加角度：ω × τ。带符号。 */
    fun inertiaDeltaDeg(
        angularVelocityDegPerSec: Float,
        timeConstantSec: Float = INERTIA_TIME_CONSTANT_SEC
    ): Float = angularVelocityDegPerSec * timeConstantSec

    /** 把任意累计角度吸附到最近的 180° 整面（0/±180/±360…）。 */
    fun snapAngleToFace(totalAngleDeg: Float): Float =
        round(totalAngleDeg / MAX_ANGLE) * MAX_ANGLE

    /** 累计角度的“面奇偶”：180° 的奇数倍 = 背面，偶数倍 = 正面（支持负角度）。 */
    fun snappedFaceIsBack(totalAngleDeg: Float): Boolean {
        val turns = round(totalAngleDeg / MAX_ANGLE).toLong()
        return ((turns % 2L) + 2L) % 2L == 1L
    }

    /** 惯性最终停靠的累计角度（以当前累计角度为起点，按速度附加旋转后吸附到最近整面）。 */
    fun inertiaFinalTotalAngleDeg(
        startTotalAngleDeg: Float,
        angularVelocityDegPerSec: Float
    ): Float = snapAngleToFace(startTotalAngleDeg + inertiaDeltaDeg(angularVelocityDegPerSec))

    /** 惯性动画时长（ms）：按需要转过的总角度增加，多圈更久但不拖沓。 */
    fun inertiaDurationMs(totalRotationDeg: Float): Long {
        val turns = abs(totalRotationDeg) / MAX_ANGLE
        return (220f + 120f * turns).coerceIn(220f, 1200f).toLong()
    }
}
