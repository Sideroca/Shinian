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

    override fun onTouchEvent(e: MotionEvent): Boolean {
        // 多指交给 Activity 的 ScaleGestureDetector；这里绝不参与平移
        if (e.pointerCount > 1) {
            panId = -1
            moved = true
            return false
        }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                panId = e.getPointerId(0)
                panLX = rawXOf(e, 0)
                panLY = rawYOf(e, 0)
                downX = panLX
                downY = panLY
                moved = false
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (panId < 0) return false
                val i = idxOf(e, panId)
                if (i < 0) return false
                val x = rawXOf(e, i)
                val y = rawYOf(e, i)
                if (abs(x - downX) > slop || abs(y - downY) > slop) moved = true
                state = state.copy(tx = state.tx + (x - panLX), ty = state.ty + (y - panLY))
                panLX = x
                panLY = y
                applyTransform()
                onTransformChanged?.invoke()
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (!moved) {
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
