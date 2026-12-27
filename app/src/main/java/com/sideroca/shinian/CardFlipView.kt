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

/**
 * 首页笔记卡片的 3D 翻转容器。
 *
 * 结构：
 *   CardFlipView（外层，始终轴对齐；负责命中/长按/拖拽/视频宿主）
 *     └─ rotor（真正旋转的层，rotationX = 上下翻 / rotationY = 左右翻）
 *          ├─ front（正面：原有卡片内容）
 *          └─ back（背面：可读纸卡，预旋转 180° 后在翻过 90° 时显示）
 *
 * 手势：由 MainActivity 的 attachNoteTouch 驱动 beginDrag/updateDrag/endDrag：
 *  - 短距离滑动（未触发 380ms 长按）→ 手指跟手改 progress/角度，不触发点击；
 *  - 长按后移动 → 走原有拖动桌面卡片的逻辑，不再翻转；
 *  - 双指缩放 → cancelDrag 回到当前面，不干扰 CanvasView。
 *
 * 之所以不直接旋转外层 block：CanvasView 的命中/直接派发按外层屏幕矩形和缩放换算本地坐标，
 * 旋转外层会让命中框和坐标换算错位。外层保持不转，只转内部 rotor。
 */
class CardFlipView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : FrameLayout(context, attrs) {

    val front: FrameLayout = FrameLayout(context)
    val back: FrameLayout = FrameLayout(context)
    private val rotor: FrameLayout = FrameLayout(context)

    /** 当前已吸附的面；true = 背面。 */
    var isShowingBack: Boolean = false
        private set

    /** 是否正在手指拖拽翻面（已超过 touchSlop，尚未松手）。 */
    var isFlipping: Boolean = false
        private set

    /** 当前翻面进度（-1..1）；0 = 当前面，±1 = 另一面。只读给诊断/测试。 */
    var progress: Float = 0f
        private set

    var axis: CardFlipMath.Axis = CardFlipMath.Axis.NONE
        private set

    /** 当前 rotor 的旋转角（供诊断/测试；实际绘制用 View.rotationX/Y）。 */
    val rotorRotationX: Float get() = rotor.rotationX
    val rotorRotationY: Float get() = rotor.rotationY

    /** 吸附动画结束后回调（参数为最终是否背面）。 */
    var onFaceCommitted: ((Boolean) -> Unit)? = null

    /** 翻面进度变化回调（供宿主刷新视频可见性等）。 */
    var onProgressChanged: ((Float) -> Unit)? = null

    private var gestureBaseProgress = 0f
    private var settleAnimator: ValueAnimator? = null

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
     * 如果在吸附动画中途再次按住，会取消动画并从当前进度继续（同轴时）。
     */
    fun beginDrag(newAxis: CardFlipMath.Axis) {
        if (newAxis == CardFlipMath.Axis.NONE) return
        settleAnimator?.cancel()
        settleAnimator = null
        if (axis != newAxis) progress = 0f
        axis = newAxis
        gestureBaseProgress = progress
        isFlipping = true
        applyRotation()
    }

    /**
     * 手指移动时更新角度。[dxPx]/[dyPx] 从按下的位置累计；[spanPx] 见 CardFlipMath.flipSpanPx。
     * 会消费但不会自动结束；调用方在 ACTION_UP 调 endDrag，在 CANCEL/多指时调 cancelDrag。
     */
    fun updateDrag(dxPx: Float, dyPx: Float, spanPx: Float) {
        if (!isFlipping) return
        val delta = CardFlipMath.progressForDelta(
            CardFlipMath.signedDistance(dxPx, dyPx, axis), spanPx
        )
        progress = (gestureBaseProgress + delta).coerceIn(-1f, 1f)
        applyRotation()
        onProgressChanged?.invoke(progress)
    }

    /** 松手：按阈值平滑吸附当前面或另一面。[animate] 仅测试/无障碍场景可关。 */
    fun endDrag(animate: Boolean = true) {
        if (!isFlipping) return
        isFlipping = false
        val target = CardFlipMath.snapTarget(progress)
        if (animate) animateTo(target) else finishSettle(target)
    }

    /** 取消本次翻面（例如第二根手指落下进入双指缩放）：回弹到当前已吸附面。 */
    fun cancelDrag(animate: Boolean = true) {
        if (!isFlipping) {
            // 吸附动画中也允许取消回当前面
            if (settleAnimator != null) {
                if (animate) animateTo(0f) else finishSettle(0f)
            }
            return
        }
        isFlipping = false
        if (animate) animateTo(0f) else finishSettle(0f)
    }

    /**
     * 立即设置正面/背面（不带动画）。用于重建列表/拖拽幽灵保持当前面。
     * [notify] false 时不触发 onFaceCommitted（避免重建时误触宿主刷新）。
     */
    fun setShowingBack(showingBack: Boolean, notify: Boolean = false) {
        settleAnimator?.cancel()
        settleAnimator = null
        isFlipping = false
        isShowingBack = showingBack
        progress = 0f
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
        face.clipToOutline = true
        face.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, radiusPx)
            }
        }
    }

    private fun animateTo(target: Float) {
        settleAnimator?.cancel()
        val start = progress
        if (abs(target - start) < 0.0005f) {
            finishSettle(target)
            return
        }
        val anim = ValueAnimator.ofFloat(start, target)
        anim.duration = CardFlipMath.settleDurationMs(target - start)
        anim.interpolator = DecelerateInterpolator()
        anim.addUpdateListener {
            progress = (it.animatedValue as Float).coerceIn(-1f, 1f)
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
                if (!cancelled) finishSettle(target)
            }
        })
        settleAnimator = anim
        anim.start()
    }

    private fun finishSettle(target: Float) {
        settleAnimator = null
        if (target >= 0.999f || target <= -0.999f) {
            isShowingBack = !isShowingBack
        }
        progress = 0f
        axis = CardFlipMath.Axis.NONE
        isFlipping = false
        applyRotation()
        onFaceCommitted?.invoke(isShowingBack)
    }

    /**
     * 把 progress 投影到 rotor/front/back：
     *  - rotor 旋转 angle = progress × 180°；
     *  - 当前面局部旋转 0°；另一面预旋转 ±180°，这样翻过 90° 后它正好正对镜头且不是镜像；
     *  - |progress| < 0.5 显示当前面，越过 0.5 后显示另一面（避免两张图同时正面重叠）。
     */
    private fun applyRotation() {
        val p = progress.coerceIn(-1f, 1f)
        val angle = CardFlipMath.angleForProgress(p)
        val currentIsFront = !isShowingBack
        val showOpposite = CardFlipMath.shouldShowOppositeFace(p)
        val visibleIsFront = if (showOpposite) !currentIsFront else currentIsFront
        front.visibility = if (visibleIsFront) View.VISIBLE else View.INVISIBLE
        back.visibility = if (visibleIsFront) View.INVISIBLE else View.VISIBLE

        val sign = if (p >= 0f) 1f else -1f
        val oppositeBase = sign * 180f
        val frontBase = if (currentIsFront) 0f else oppositeBase
        val backBase = if (!currentIsFront) 0f else oppositeBase

        rotor.rotationX = if (axis == CardFlipMath.Axis.X) angle else 0f
        rotor.rotationY = if (axis == CardFlipMath.Axis.Y) angle else 0f
        front.rotationX = if (axis == CardFlipMath.Axis.X) frontBase else 0f
        front.rotationY = if (axis == CardFlipMath.Axis.Y) frontBase else 0f
        back.rotationX = if (axis == CardFlipMath.Axis.X) backBase else 0f
        back.rotationY = if (axis == CardFlipMath.Axis.Y) backBase else 0f
    }

    override fun onDetachedFromWindow() {
        settleAnimator?.cancel()
        settleAnimator = null
        super.onDetachedFromWindow()
    }
}
