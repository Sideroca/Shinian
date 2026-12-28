package com.sideroca.shinian

import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator

/** 统一触感：按下缩一点、影子收拢；松手带过冲弹回来（回弹感） */
object Touch {

    /**
     * 通用按压手感；可选「按住 [holdMs] 毫秒触发 onHold」。
     *
     * 这里不直接用 View.setOnLongClickListener，因为系统长按是 ~500ms，
     * 而 B 按钮需要 1.5 秒；按住触发后，松手要吞掉这次 click，
     * 避免“长按调完力度又顺手切换了加粗”。
     */
    fun press(
        view: View,
        scale: Float = 0.96f,
        onDown: (() -> Unit)? = null,
        holdMs: Long = 0L,
        onDragStart: ((View, MotionEvent) -> Unit)? = null,
        onDrag: ((View, MotionEvent) -> Unit)? = null,
        onDragEnd: ((View, MotionEvent, Boolean) -> Unit)? = null,
        onHold: (() -> Unit)? = null
    ) {
        var holdRun: Runnable? = null
        var held = false
        var dragging = false
        var downX = 0f
        var downY = 0f
        // 允许 16dp 以内的手指抖动（低于抽屉上滑的 26dp 阈值），长按卡片更稳
        val slop = 16f * view.resources.displayMetrics.density

        view.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    held = false
                    dragging = false
                    downX = e.rawX
                    downY = e.rawY
                    // 在按钮真正吃掉焦点/系统收掉选区之前，先把当前选区记下来
                    onDown?.invoke()
                    v.animate()
                        .scaleX(scale).scaleY(scale)
                        .setDuration(90)
                        .setInterpolator(DecelerateInterpolator())
                        .start()
                    if ((onHold != null || onDragStart != null) && holdMs > 0L) {
                        // 只标记“够久了”；面板等手指抬起再弹。
                        // 否则 PopupWindow 会在按住期间抢焦点，手指一抬就被当成“点外面”收掉。
                        val r = Runnable {
                            held = true
                            v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        }
                        holdRun = r
                        v.postDelayed(r, holdMs)
                    }
                }
                MotionEvent.ACTION_MOVE -> {
                    val r = holdRun
                    val movedFar = kotlin.math.abs(e.rawX - downX) > slop ||
                        kotlin.math.abs(e.rawY - downY) > slop
                    if (!held && r != null && movedFar) {
                        v.removeCallbacks(r)
                        holdRun = null
                    }
                    if (held && onDragStart != null) {
                        if (!dragging && movedFar) {
                            dragging = true
                            onDragStart.invoke(v, e)
                        }
                        if (dragging) {
                            onDrag?.invoke(v, e)
                            return@setOnTouchListener true
                        }
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val wasCancel = e.actionMasked == MotionEvent.ACTION_CANCEL
                    holdRun?.let { v.removeCallbacks(it) }
                    holdRun = null
                    if (dragging) {
                        dragging = false
                        held = false
                        v.isPressed = false
                        onDragEnd?.invoke(v, e, wasCancel)
                        v.animate()
                            .translationX(0f).translationY(0f)
                            .scaleX(1f).scaleY(1f)
                            .setDuration(160)
                            .setInterpolator(DecelerateInterpolator())
                            .start()
                        return@setOnTouchListener true
                    }
                    v.animate()
                        .scaleX(1f).scaleY(1f)
                        .setDuration(230)
                        .setInterpolator(OvershootInterpolator(1.15f))
                        .start()
                    if (held) {
                        held = false
                        v.isPressed = false
                        // 只有手指正常抬起才弹卡片；被抽屉横滑/滚动拦截（ACTION_CANCEL）时绝不能误弹
                        if (!wasCancel) {
                            onHold?.invoke()
                            return@setOnTouchListener true   // 吞掉 click：长按只调力度
                        }
                        return@setOnTouchListener true
                    }
                }
            }
            false
        }
    }

    fun pressLift(view: View, scale: Float = 0.96f, liftDp: Float = 1.5f) {
        val density = view.resources.displayMetrics.density
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            view.outlineSpotShadowColor = 0x1823201A
            view.outlineAmbientShadowColor = 0x1223201A
        }
        view.translationZ = liftDp * density
        view.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> v.animate()
                    .scaleX(scale).scaleY(scale)
                    .translationZ(0f)
                    .setDuration(90)
                    .setInterpolator(DecelerateInterpolator())
                    .start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> v.animate()
                    .scaleX(1f).scaleY(1f)
                    .translationZ(liftDp * density)
                    .setDuration(230)
                    .setInterpolator(OvershootInterpolator(1.15f))
                    .start()
            }
            false
        }
    }
}
