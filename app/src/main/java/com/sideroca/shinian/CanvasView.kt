package com.sideroca.shinian

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.FrameLayout
import kotlin.math.abs

/**
 * 首页画布的「壳」：只负责
 *  · 持有 CanvasMath.State（scale / tx / ty）
 *  · 把 state 应用到自身（pivot=0 的 scale + translation）
 *  · 空白处单指平移、空白处双击归位
 *
 * 双指缩放暂时仍由 MainActivity 的 ScaleGestureDetector 负责（黑洞/预览也共用那套多指逻辑）；
 * 但单指平移不再挂在 rowsBox + mainContent 两个 listener 上，也不会再出现
 * “局部坐标加进屏幕像素”的正反馈。
 */
class CanvasView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : FrameLayout(context, attrs) {

    var state = CanvasMath.State(1f, 0f, 0f)

    /** 平移/双击后通知宿主：夹边界、落盘、诊断 */
    var onTransformChanged: (() -> Unit)? = null
    var onDoubleTap: (() -> Unit)? = null
    /** 空白处轻点（未拖动、未长按）；首页用它把卡片声音静音但继续播放 */
    var onTapEmpty: (() -> Unit)? = null
    /** 空白处长按（原始屏幕坐标）；用于进入自定义模式 */
    var onLongPressAt: ((Float, Float) -> Unit)? = null

    private val longPressHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var longPressRunnable: Runnable? = null
    private var longPressed = false
    private val longPressTimeout = ViewConfiguration.getLongPressTimeout().toLong()

    private fun cancelLongPressCheck() {
        longPressRunnable?.let { longPressHandler.removeCallbacks(it) }
        longPressRunnable = null
    }

    /**
     * 宿主注入：双指缩放（ScaleGestureDetector）是否正在进行。
     *
     * ⚠️ 这不是可有可无的提示。Android 的 split-motion 会把「第一根手指」继续作为
     * 单指事件发给本 View：于是画布一边被 ScaleGestureDetector 缩放，一边被这根手指
     * 平移，两者抢同一个 tx/ty，表现就是「缩放时位置来回闪」。
     * v1.2.1 把平移搬进来时漏掉了旧版 `scaleDetector.isInProgress` 这道闸。
     */
    var isScaleInProgress: (() -> Boolean)? = null

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var panId = -1
    private var panLX = 0f
    private var panLY = 0f
    private var downX = 0f
    private var downY = 0f
    private var moved = false
    private var lastTapAt = 0L
    private var lastTapX = 0f
    private var lastTapY = 0f

    init {
        isClickable = true
        isFocusable = false
    }

    fun applyTransform() {
        pivotX = 0f
        pivotY = 0f
        scaleX = state.scale
        scaleY = state.scale
        translationX = state.tx
        translationY = state.ty
    }

    fun setState(s: CanvasMath.State, notify: Boolean = true) {
        state = s
        applyTransform()
        if (notify) onTransformChanged?.invoke()
    }

    private fun scaling(): Boolean = isScaleInProgress?.invoke() == true

    /**
     * 让平移起点跟着手指当前位置走。
     *
     * 缩放期间本 View 不消费位移，但手指仍在动；如果 panLX/panLY 停在缩放开始那一刻，
     * 缩放结束后第一帧会把「整段缩放期间的位移」一次性补进 tx/ty —— 那一下就是瞬跳。
     */
    private fun syncPanAnchor(e: MotionEvent) {
        if (panId < 0) return
        val i = idxOf(e, panId)
        if (i >= 0) {
            panLX = rawXOf(e, i)
            panLY = rawYOf(e, i)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val action = e.actionMasked

        // ★ POINTER_UP 自带 pointerCount > 1，必须在「多指直接放行」之前处理：
        //   抬起的是正在平移的手指时，把起点换成剩下那根，避免下一帧用旧起点算出巨大位移。
        if (action == MotionEvent.ACTION_POINTER_UP) {
            val lifted = e.getPointerId(e.actionIndex)
            if (lifted == panId) {
                panId = -1
                if (e.pointerCount > 1) {
                    val remain = if (e.actionIndex == 0) 1 else 0
                    if (remain < e.pointerCount) {
                        panId = e.getPointerId(remain)
                        panLX = rawXOf(e, remain)
                        panLY = rawYOf(e, remain)
                    }
                }
            } else {
                // 抬的不是平移那根：平移那根还在动，把起点对齐到它现在的位置
                syncPanAnchor(e)
            }
            return false
        }

        // 多指 / 双指缩放进行中：本 View 绝不参与平移。
        // 只同步起点，不消费位移 —— 否则会和 ScaleGestureDetector 抢 tx/ty，缩放时位置会闪。
        if (e.pointerCount > 1 || scaling()) {
            syncPanAnchor(e)
            moved = true
            cancelLongPressCheck()
            return false
        }

        when (action) {
            MotionEvent.ACTION_DOWN -> {
                panId = e.getPointerId(0)
                panLX = rawXOf(e, 0)
                panLY = rawYOf(e, 0)
                downX = panLX
                downY = panLY
                moved = false
                longPressed = false
                cancelLongPressCheck()
                val lx = panLX
                val ly = panLY
                val r = Runnable {
                    if (!moved && panId >= 0 && !longPressed && onLongPressAt != null) {
                        longPressed = true
                        onLongPressAt?.invoke(lx, ly)
                    }
                }
                longPressRunnable = r
                longPressHandler.postDelayed(r, longPressTimeout)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (longPressed) return true
                if (panId < 0) return false
                val i = idxOf(e, panId)
                if (i < 0) return false
                val x = rawXOf(e, i)
                val y = rawYOf(e, i)
                if (abs(x - downX) > slop || abs(y - downY) > slop) {
                    moved = true
                    cancelLongPressCheck()
                }
                state = state.copy(tx = state.tx + (x - panLX), ty = state.ty + (y - panLY))
                panLX = x
                panLY = y
                applyTransform()
                onTransformChanged?.invoke()
                return true
            }
            MotionEvent.ACTION_UP -> {
                cancelLongPressCheck()
                if (longPressed) {
                    longPressed = false
                    panId = -1
                    return true
                }
                if (!moved) {
                    onTapEmpty?.invoke()
                    val now = android.os.SystemClock.uptimeMillis()
                    if (now - lastTapAt in 1..320 &&
                        abs(e.rawX - lastTapX) < 28f * resources.displayMetrics.density &&
                        abs(e.rawY - lastTapY) < 28f * resources.displayMetrics.density
                    ) {
                        lastTapAt = 0L
                        onDoubleTap?.invoke()
                    } else {
                        lastTapAt = now
                        lastTapX = e.rawX
                        lastTapY = e.rawY
                    }
                }
                panId = -1
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                cancelLongPressCheck()
                longPressed = false
                panId = -1
                moved = false
                return true
            }
        }
        return false
    }

    private fun idxOf(e: MotionEvent, id: Int): Int {
        for (i in 0 until e.pointerCount) if (e.getPointerId(i) == id) return i
        return -1
    }

    private fun rawXOf(e: MotionEvent, i: Int): Float =
        if (android.os.Build.VERSION.SDK_INT >= 29) e.getRawX(i)
        else e.getX(i) + (e.rawX - e.getX(0))

    private fun rawYOf(e: MotionEvent, i: Int): Float =
        if (android.os.Build.VERSION.SDK_INT >= 29) e.getRawY(i)
        else e.getY(i) + (e.rawY - e.getY(0))
}
