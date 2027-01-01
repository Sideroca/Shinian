package com.sideroca.shinian

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Outline
import android.util.AttributeSet
import android.view.View
import android.view.ViewOutlineProvider
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import kotlin.math.abs
import kotlin.math.round

/**
 * 首页笔记卡片的 3D 翻转容器。
 *
 * 结构：
 *   CardFlipView（外层，始终轴对齐；负责命中/长按/拖拽/视频宿主）
 *     └─ rotor（真正旋转的层，rotationX = 上下翻 / rotationY = 左右翻）
 *          ├─ front（正面：原有卡片内容）
 *          └─ back（背面：可读纸卡，在翻过侧面后显示）
 *
 * 角度模型（支持甩动惯性多圈）：
 *  - baseAngleDeg：上一次静止时的累计角度（逻辑上 0 = 正面，180 = 背面；可累计多圈，落定后按奇偶归一化到 0/180）
 *  - displayAngleDeg：当前手势/动画相对 base 的连续角度，静止时为 0；拖动时限制在 ±180°
 *  - totalAngleDeg = base + display：连续累计角度；最终停在哪个面由 totalAngle/180 的奇偶决定
 *  - progress = display / 180（兼容旧测试与旧跟手 0.5 阈值逻辑）
 *
 * 渲染：
 *  - rotor 旋转 displayAngleDeg；正面局部旋转 baseAngleDeg，背面局部旋转 baseAngleDeg + 180°
 *    → 任何角度下 front 世界角 = total，back 世界角 = total + 180；可见面由 total 的 90°~270° 区间决定
 *  - 这样静止时 rotor 总是 0（旧测试/旧行为），中途多圈时也能连续旋转而不镜像。
 *
 * 手势：由 MainActivity 的 attachNoteTouch 驱动：
 *  - 短距离滑动（未触发 380ms 长按）→ beginDrag/updateDrag 跟手；松手可带速度触发多圈惯性
 *  - 慢拖/无速度 → 旧 0.5 阈值吸附，不会轻扫瞬翻
 *  - 长按后移动 → 走原有拖动桌面卡片逻辑，不再翻转
 *  - 双指缩放 / ACTION_CANCEL → cancelDrag 或 abortInertia，中止惯性并回到整面
 *  - 惯性中再次触摸 → stopMotionForTouch() 冻结当前角度，可继续拖；点按则 settleToNearestFace()
 */
class CardFlipView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : FrameLayout(context, attrs) {

    val front: FrameLayout = FrameLayout(context)
    val back: FrameLayout = FrameLayout(context)
    private val rotor: FrameLayout = FrameLayout(context)

    /** 当前已停靠/归一化的面；true = 背面。惯性过程中会在最终落定时更新。 */
    var isShowingBack: Boolean = false
        private set

    /** 是否正在手指拖拽翻面（已超过 touchSlop，尚未松手）。 */
    var isFlipping: Boolean = false
        private set

    /** 兼容旧测试的进度：displayAngleDeg / 180（拖动时 -1..1；惯性动画中可能超过 ±1）。 */
    val progress: Float get() = displayAngleDeg / CardFlipMath.MAX_ANGLE

    /** 连续累计角度（base + display）；最终停靠面的奇偶由它决定。 */
    val totalAngleDeg: Float get() = baseAngleDeg + displayAngleDeg

    var axis: CardFlipMath.Axis = CardFlipMath.Axis.NONE
        private set

    /** 当前 rotor 的旋转角（供诊断/测试；实际绘制用 View.rotationX/Y）。 */
    val rotorRotationX: Float get() = rotor.rotationX
    val rotorRotationY: Float get() = rotor.rotationY

    /** 惯性甩动动画是否正在运行。 */
    val isInertiaRunning: Boolean get() = isInertiaActive && settleAnimator != null

    /** 是否有吸附/惯性动画在运行。 */
    val isAnimating: Boolean get() = settleAnimator != null

    /** 当前是否停在非整面的中间角度（惯性被触摸打断后可能为 true）。 */
    val hasUnsettledAngle: Boolean get() = abs(displayAngleDeg) > 0.001f

    /** 最近一次吸附落定时的逻辑累计角度（可能为 ±180/±360/±540…，用于验证多圈奇偶）。 */
    var lastSettledTotalAngleDeg: Float = 0f
        private set

    /** 吸附/惯性动画结束后回调（参数为最终是否背面）。 */
    var onFaceCommitted: ((Boolean) -> Unit)? = null

    /** 翻面进度变化回调（供宿主刷新视频可见性等）。 */
    var onProgressChanged: ((Float) -> Unit)? = null

    /** 上一次静止时的逻辑累计角度（归一化后只保留 0 / 180 的奇偶信息）。 */
    private var baseAngleDeg = 0f
    /** 当前相对 base 的连续角度：拖动 ±180，惯性可多圈。 */
    private var displayAngleDeg = 0f
    private var gestureBaseDisplayDeg = 0f
    private var settleAnimator: ValueAnimator? = null
    private var isInertiaActive = false

    init {
        clipChildren = false
        clipToPadding = false
        setWillNotDraw(true)
        // 外层不画背景（避免旋转时露出底板），但保留圆角 outline 让 translationZ 阴影仍然存在
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, 12f * resources.displayMetrics.density)
            }
        }
        rotor.clipChildren = false
        rotor.clipToPadding = false
        front.clipChildren = false
        front.clipToPadding = false
        back.clipChildren = false
        back.clipToPadding = false
        rotor.addView(front, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ))
        rotor.addView(back, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ))
        addView(rotor, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ))
        // 用 INVISIBLE 而不是 GONE：背面先参与测量/布局，翻到 90° 时立即有内容，不会闪空白
        back.visibility = View.INVISIBLE
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        rotor.pivotX = w / 2f
        rotor.pivotY = h / 2f
        front.pivotX = w / 2f
        front.pivotY = h / 2f
        back.pivotX = w / 2f
        back.pivotY = h / 2f
        // 给 3D 旋转一个合理的相机距离；太小会夸张透视，太大又像平面缩放。
        rotor.cameraDistance = CardFlipMath.cameraDistancePx(w, h)
    }

    /**
     * 开始一次翻面拖拽。[newAxis] 由 CardFlipMath.axisForDrag 决定。
     * 如果在吸附/惯性动画中途再次按住（调用方通常先 stopMotionForTouch），会从当前角度继续。
     */
    fun beginDrag(newAxis: CardFlipMath.Axis) {
        if (newAxis == CardFlipMath.Axis.NONE) return
        settleAnimator?.cancel()
        settleAnimator = null
        isInertiaActive = false
        if (axis != newAxis) {
            // 换轴时把当前累计角度落到最近整面，避免跨轴组合旋转
            val total = baseAngleDeg + displayAngleDeg
            val snapped = CardFlipMath.snapAngleToFace(total)
            val backFace = CardFlipMath.snappedFaceIsBack(snapped)
            baseAngleDeg = if (backFace) CardFlipMath.MAX_ANGLE else 0f
            displayAngleDeg = 0f
            isShowingBack = backFace
        }
        axis = newAxis
        gestureBaseDisplayDeg = displayAngleDeg
        isFlipping = true
        applyRotation()
    }

    /**
     * 手指移动时更新角度。[dxPx]/[dyPx] 从按下的位置累计；[spanPx] 见 CardFlipMath.flipSpanPx。
     * 拖动时限制在相对 base 的 ±180°（旧跟手行为）；松手后的惯性才可多圈。
     */
    fun updateDrag(dxPx: Float, dyPx: Float, spanPx: Float) {
        if (!isFlipping) return
        val delta = CardFlipMath.progressForDelta(
            CardFlipMath.signedDistance(dxPx, dyPx, axis), spanPx
        )
        displayAngleDeg = (gestureBaseDisplayDeg + delta * CardFlipMath.MAX_ANGLE)
            .coerceIn(-CardFlipMath.MAX_ANGLE, CardFlipMath.MAX_ANGLE)
        applyRotation()
        onProgressChanged?.invoke(progress)
    }

    /**
     * 松手：
     *  - [axisVelocityPxPerSec] 足够大且设置开启 → 沿当前轴按惯性继续旋转，可连续多圈，
     *    减速后吸附到最近整面（最终面由累计角度奇偶决定）；
     *  - 速度低于阈值 / 惯性关闭 / 强度为 0 → 旧逻辑：按 0.5 阈值吸附，不受速度影响。
     *
     * [animate] 仅测试/无障碍场景可关。
     */
    fun endDrag(
        axisVelocityPxPerSec: Float = 0f,
        spanPx: Float = 0f,
        animate: Boolean = true
    ) {
        if (!isFlipping) return
        isFlipping = false
        val enabled = try { Settings.cardFlipInertia() } catch (_: Throwable) { true }
        val strength = try { Settings.cardFlipInertiaStrength() } catch (_: Throwable) {
            CardFlipMath.DEFAULT_INERTIA_STRENGTH
        }
        val angularVelocity = CardFlipMath.inertiaAngularVelocityDegPerSec(
            axisVelocityPxPerSec, spanPx, strength, enabled
        )
        if (CardFlipMath.shouldUseInertia(angularVelocity)) {
            val targetTotal = CardFlipMath.inertiaFinalTotalAngleDeg(
                baseAngleDeg + displayAngleDeg, angularVelocity
            )
            val targetDisplay = targetTotal - baseAngleDeg
            val rotation = targetDisplay - displayAngleDeg
            if (abs(rotation) < 0.001f) {
                finishAtTotal(targetTotal)
                return
            }
            if (animate) {
                animateDisplayTo(
                    targetDisplay,
                    CardFlipMath.inertiaDurationMs(rotation),
                    inertia = true
                )
            } else {
                finishAtTotal(targetTotal)
            }
            return
        }
        // 慢拖 / 无速度 / 惯性关闭：保持旧行为 —— 只看 0.5 阈值
        val targetProgress = CardFlipMath.snapTarget(progress)
        val targetTotal = baseAngleDeg + targetProgress * CardFlipMath.MAX_ANGLE
        val targetDisplay = targetTotal - baseAngleDeg
        if (abs(targetDisplay - displayAngleDeg) < 0.0005f) {
            finishAtTotal(targetTotal)
            return
        }
        val distance = (targetDisplay - displayAngleDeg) / CardFlipMath.MAX_ANGLE
        if (animate) {
            animateDisplayTo(targetDisplay, CardFlipMath.settleDurationMs(distance), inertia = false)
        } else {
            finishAtTotal(targetTotal)
        }
    }

    /** 取消本次翻面（例如第二根手指落下进入双指缩放）：回弹到当前已停靠面。 */
    fun cancelDrag(animate: Boolean = true) {
        if (isInertiaActive) {
            abortInertia(animate)
            return
        }
        if (!isFlipping) {
            if (settleAnimator != null) {
                settleAnimator?.cancel()
                settleAnimator = null
                isInertiaActive = false
                val targetDisplay = 0f
                if (animate) {
                    animateDisplayTo(targetDisplay, CardFlipMath.settleDurationMs(progress), inertia = false)
                } else {
                    finishAtTotal(baseAngleDeg)
                }
            }
            return
        }
        isFlipping = false
        if (animate) {
            animateDisplayTo(0f, CardFlipMath.settleDurationMs(progress), inertia = false)
        } else {
            finishAtTotal(baseAngleDeg)
        }
    }

    /**
     * 中止惯性（双指缩放 / 外部打断）：取消动画，按当前累计角度吸附到最近整面。
     * 不会触发“继续按旧方向甩”的效果；返回是否确实中止了惯性。
     */
    fun abortInertia(animate: Boolean = true): Boolean {
        if (!isInertiaActive) return false
        settleAnimator?.cancel()
        settleAnimator = null
        isInertiaActive = false
        isFlipping = false
        val total = baseAngleDeg + displayAngleDeg
        val targetTotal = CardFlipMath.snapAngleToFace(total)
        val targetDisplay = targetTotal - baseAngleDeg
        val rotation = targetDisplay - displayAngleDeg
        if (abs(rotation) < 0.001f) {
            finishAtTotal(targetTotal)
        } else if (animate) {
            animateDisplayTo(
                targetDisplay,
                CardFlipMath.settleDurationMs(rotation / CardFlipMath.MAX_ANGLE),
                inertia = false
            )
        } else {
            finishAtTotal(targetTotal)
        }
        return true
    }

    /**
     * 惯性/吸附动画中再次触摸：立即冻结在当前角度（不立即跳面），
     * 让调用方可以继续拖动；若只是轻点，调用 settleToNearestFace() 吸附。
     * 返回 true 表示确实打断了一个动画。
     */
    fun stopMotionForTouch(): Boolean {
        if (settleAnimator == null) return false
        settleAnimator?.cancel()
        settleAnimator = null
        isInertiaActive = false
        isFlipping = false
        val total = baseAngleDeg + displayAngleDeg
        val nearest = CardFlipMath.snapAngleToFace(total)
        val backFace = CardFlipMath.snappedFaceIsBack(nearest)
        baseAngleDeg = if (backFace) CardFlipMath.MAX_ANGLE else 0f
        displayAngleDeg = total - nearest
        isShowingBack = backFace
        applyRotation()
        return true
    }

    /** 把当前非整面的中间角度吸附到最近的正面/背面（触摸打断惯性后轻点松手时用）。 */
    fun settleToNearestFace(animate: Boolean = true) {
        val total = baseAngleDeg + displayAngleDeg
        val targetTotal = CardFlipMath.snapAngleToFace(total)
        val targetDisplay = targetTotal - baseAngleDeg
        val rotation = targetDisplay - displayAngleDeg
        if (abs(rotation) < 0.0005f) {
            finishAtTotal(targetTotal)
            return
        }
        if (animate) {
            animateDisplayTo(
                targetDisplay,
                CardFlipMath.settleDurationMs(rotation / CardFlipMath.MAX_ANGLE),
                inertia = false
            )
        } else {
            finishAtTotal(targetTotal)
        }
    }

    /**
     * 立即设置正面/背面（不带动画）。用于重建列表/拖拽幽灵保持当前面。
     * [notify] false 时不触发 onFaceCommitted（避免重建时误触宿主刷新）。
     */
    fun setShowingBack(showingBack: Boolean, notify: Boolean = false) {
        settleAnimator?.cancel()
        settleAnimator = null
        isInertiaActive = false
        isFlipping = false
        isShowingBack = showingBack
        baseAngleDeg = if (showingBack) CardFlipMath.MAX_ANGLE else 0f
        displayAngleDeg = 0f
        lastSettledTotalAngleDeg = baseAngleDeg
        axis = CardFlipMath.Axis.NONE
        applyRotation()
        if (notify) onFaceCommitted?.invoke(isShowingBack)
    }

    /** 卡片背景（正面/背面）的透明度，对齐旧卡片背景 opacity 行为。 */
    fun setFaceAlpha(alpha: Int) {
        val a = alpha.coerceIn(0, 255)
        front.background?.mutate()?.alpha = a
        back.background?.mutate()?.alpha = a
    }

    /** 让一整张脸（正面/背面）按圆角裁切子视图，避免视频/图片越过 12dp 圆角。 */
    fun clipFaceToRoundRect(face: View, radiusPx: Float) {
        clipFaceToShape(face, "roundrect", radiusPx)
    }

    /** 按卡片实际形状（与取景框 ShapePaths 同一套路径）裁剪卡片正面/背面。 */
    fun clipFaceToShape(face: View, shape: String, radiusPx: Float) {
        face.clipToOutline = true
        face.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                val w = view.width
                val h = view.height
                if (w <= 0 || h <= 0) return
                try {
                    if (shape == "roundrect" || shape.isBlank()) {
                        outline.setRoundRect(0, 0, w, h, radiusPx)
                    } else {
                        val path = ShapePaths.path(shape, android.graphics.RectF(0f, 0f, w.toFloat(), h.toFloat()), radiusPx)
                        if (android.os.Build.VERSION.SDK_INT >= 30) outline.setPath(path)
                        else outline.setConvexPath(path)
                    }
                } catch (_: Throwable) {
                    outline.setRoundRect(0, 0, w, h, radiusPx)
                }
            }
        }
    }

    private fun animateDisplayTo(targetDisplayDeg: Float, durationMs: Long, inertia: Boolean) {
        settleAnimator?.cancel()
        settleAnimator = null
        val start = displayAngleDeg
        if (abs(targetDisplayDeg - start) < 0.0005f) {
            finishAtTotal(baseAngleDeg + targetDisplayDeg)
            return
        }
        val anim = ValueAnimator.ofFloat(start, targetDisplayDeg)
        anim.duration = durationMs.coerceAtLeast(60L)
        anim.interpolator = if (inertia) DecelerateInterpolator(1.6f) else DecelerateInterpolator()
        anim.addUpdateListener {
            displayAngleDeg = (it.animatedValue as Float)
            applyRotation()
            onProgressChanged?.invoke(progress)
        }
        anim.addListener(object : AnimatorListenerAdapter() {
            private var cancelled = false

            override fun onAnimationCancel(animation: Animator) {
                cancelled = true
            }

            override fun onAnimationEnd(animation: Animator) {
                if (settleAnimator === animation) settleAnimator = null
                if (!cancelled) finishAtTotal(baseAngleDeg + targetDisplayDeg)
            }
        })
        settleAnimator = anim
        isInertiaActive = inertia
        anim.start()
    }

    private fun finishAtTotal(totalDeg: Float) {
        settleAnimator = null
        isInertiaActive = false
        isFlipping = false
        lastSettledTotalAngleDeg = totalDeg
        val turns = round(totalDeg / CardFlipMath.MAX_ANGLE).toLong()
        val backFace = ((turns % 2L) + 2L) % 2L == 1L
        baseAngleDeg = if (backFace) CardFlipMath.MAX_ANGLE else 0f
        displayAngleDeg = 0f
        axis = CardFlipMath.Axis.NONE
        isShowingBack = backFace
        applyRotation()
        onFaceCommitted?.invoke(backFace)
    }

    /**
     * 把连续角度投影到 rotor/front/back：
     *  - rotor 旋转 displayAngleDeg；front 局部 baseAngleDeg，back 局部 baseAngleDeg + 180°；
     *  - 等价于 front 世界角 = totalAngleDeg、back 世界角 = totalAngleDeg + 180°；
     *  - total 归一化到 0..360 后落在 [90,270] 时显示背面（含 90/270 边界，和旧 ±0.5 进度一致）。
     */
    private fun applyRotation() {
        val total = baseAngleDeg + displayAngleDeg
        val norm = normalize360(total)
        val showBack = norm >= 90f && norm <= 270f
        front.visibility = if (showBack) View.INVISIBLE else View.VISIBLE
        back.visibility = if (showBack) View.VISIBLE else View.INVISIBLE

        val frontBase = normalize360(baseAngleDeg)
        val backBase = normalize360(baseAngleDeg + CardFlipMath.MAX_ANGLE)
        rotor.rotationX = if (axis == CardFlipMath.Axis.X) displayAngleDeg else 0f
        rotor.rotationY = if (axis == CardFlipMath.Axis.Y) displayAngleDeg else 0f
        front.rotationX = if (axis == CardFlipMath.Axis.X) frontBase else 0f
        front.rotationY = if (axis == CardFlipMath.Axis.Y) frontBase else 0f
        back.rotationX = if (axis == CardFlipMath.Axis.X) backBase else 0f
        back.rotationY = if (axis == CardFlipMath.Axis.Y) backBase else 0f
    }

    private fun normalize360(v: Float): Float {
        val r = v % 360f
        return if (r < 0f) r + 360f else r
    }

    override fun onDetachedFromWindow() {
        settleAnimator?.cancel()
        settleAnimator = null
        isInertiaActive = false
        super.onDetachedFromWindow()
    }
}
