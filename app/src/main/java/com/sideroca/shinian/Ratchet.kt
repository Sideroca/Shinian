package com.sideroca.shinian

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ObjectAnimator
import android.graphics.drawable.GradientDrawable
import android.view.HapticFeedbackConstants
import android.widget.SeekBar
import androidx.core.content.ContextCompat

/**
 * B13 · 滑条棘轮卡位 + 阻尼。
 *
 *  · 拖动中吸附到 step 的整数倍，每过一档给一次 CLOCK_TICK 轻震；
 *  · 松手用 140ms 动画吸到最近档，结束后再刷一次值 + 轻震；
 *  · 值一旦对齐就立刻刷新，不写 `if (!fromUser) return`；
 *  · thumb 用自绘实心圆，比系统默认小约 15%。
 */
object Ratchet {

    fun attach(
        sb: SeekBar,
        step: Int,
        onChanged: () -> Unit,
        onFinished: () -> Unit = {}
    ) {
        val s = step.coerceAtLeast(1)
        val d = sb.resources.displayMetrics.density
        val thumb = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(ContextCompat.getColor(sb.context, R.color.ink))
            setStroke((d).toInt().coerceAtLeast(1), 0x22000000)
            setSize((14f * d).toInt().coerceAtLeast(1), (14f * d).toInt().coerceAtLeast(1))
        }
        sb.thumb = thumb
        sb.splitTrack = false

        sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                val snapped = ((progress + s / 2) / s) * s
                if (fromUser && snapped != progress) {
                    // 吸附会递归回调一次（fromUser=false），由那次刷新 UI
                    bar.progress = snapped
                    return
                }
                // ★ 值对齐就刷新，不区分 fromUser —— 否则吸附那次会把数字卡在旧值
                if (fromUser) {
                    bar.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                }
                onChanged()
            }

            override fun onStartTrackingTouch(bar: SeekBar) {}

            override fun onStopTrackingTouch(bar: SeekBar) {
                val snapped = ((bar.progress + s / 2) / s) * s
                if (snapped != bar.progress) {
                    val a = ObjectAnimator.ofInt(bar, "progress", snapped).setDuration(140)
                    a.addListener(object : AnimatorListenerAdapter() {
                        override fun onAnimationEnd(animation: Animator) {
                            onChanged()
                            onFinished()
                            bar.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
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
