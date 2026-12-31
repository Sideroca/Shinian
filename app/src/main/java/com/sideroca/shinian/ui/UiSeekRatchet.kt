package com.sideroca.shinian.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ObjectAnimator
import android.graphics.drawable.GradientDrawable
import android.view.HapticFeedbackConstants
import android.widget.SeekBar

/**
 * UI 引擎通用滑条棘轮卡位（纯 Android 视图工具，不依赖拾念主题/编辑器/Settings）。
 * 调用方传入 inkColor；可被 PageSpec 卡片/对话框以及其它组件复用。
 */
object UiSeekRatchet {

    /** 卡片滑条默认刻度：范围越小刻度越细（约 100–180 档），避免跨度过大时一格太粗。 */
    fun defaultStep(range: Int): Int {
        val r = range.coerceAtLeast(1)
        return when {
            r <= 60 -> 1
            r <= 120 -> 1
            r <= 300 -> 2
            r <= 600 -> 2
            r <= 1200 -> 5
            r <= 2000 -> 10
            else -> ((r / 160f).toInt().coerceAtLeast(10) + 4) / 5 * 5
        }
    }

    fun attach(
        sb: SeekBar,
        step: Int,
        inkColor: Int,
        onChanged: () -> Unit,
        onFinished: () -> Unit = {},
        onStartTracking: (() -> Unit)? = null,
        /** 仅由用户拖动/吸附触发（程序 setProgress 不触发）。 */
        onUserChanged: (() -> Unit)? = null
    ) {
        val s = step.coerceAtLeast(1)
        fun snap(v: Int): Int = (((v + s / 2) / s) * s).coerceIn(0, sb.max)
        var lastTickValue = Int.MIN_VALUE
        fun tick(value: Int, bar: SeekBar) {
            if (value == lastTickValue) return
            lastTickValue = value
            try { bar.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) } catch (_: Throwable) {}
        }
        val d = sb.resources.displayMetrics.density
        val thumb = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(inkColor)
            setStroke(d.toInt().coerceAtLeast(1), 0x22000000)
            setSize((14f * d).toInt().coerceAtLeast(1), (14f * d).toInt().coerceAtLeast(1))
        }
        sb.thumb = thumb
        sb.splitTrack = false
        sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                val snapped = snap(progress)
                if (fromUser && snapped != progress) {
                    bar.progress = snapped
                    tick(snapped, bar)
                    onUserChanged?.invoke()
                    return
                }
                if (fromUser) tick(snapped, bar)
                onChanged()
                if (fromUser) onUserChanged?.invoke()
            }

            override fun onStartTrackingTouch(bar: SeekBar) {
                onStartTracking?.invoke()
            }

            override fun onStopTrackingTouch(bar: SeekBar) {
                val snapped = snap(bar.progress)
                if (snapped != bar.progress) {
                    val a = ObjectAnimator.ofInt(bar, "progress", snapped).setDuration(140)
                    a.addListener(object : AnimatorListenerAdapter() {
                        override fun onAnimationEnd(animation: Animator) {
                            onChanged()
                            onFinished()
                            tick(snapped, bar)
                        }
                    })
                    a.start()
                } else {
                    onFinished()
                }
            }
        })
    }
}
