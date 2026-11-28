package com.sideroca.shinian

import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator

/** 统一触感：按下缩一点、影子收拢；松手带过冲弹回来（回弹感） */
object Touch {

    fun press(view: View, scale: Float = 0.96f, onDown: (() -> Unit)? = null) {
        view.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    // 在按钮真正吃掉焦点/系统收掉选区之前，先把当前选区记下来
                    onDown?.invoke()
                    v.animate()
                        .scaleX(scale).scaleY(scale)
                        .setDuration(90)
                        .setInterpolator(DecelerateInterpolator())
                        .start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> v.animate()
                    .scaleX(1f).scaleY(1f)
                    .setDuration(230)
                    .setInterpolator(OvershootInterpolator(1.15f))
                    .start()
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
