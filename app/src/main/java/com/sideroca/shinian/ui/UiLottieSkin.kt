package com.sideroca.shinian.ui

import android.animation.ValueAnimator
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.View
import com.airbnb.lottie.LottieCompositionFactory
import com.airbnb.lottie.LottieDrawable
import com.sideroca.shinian.core.ui.UiLottieSpec
import java.io.File

/** Lottie 本地 JSON 皮肤播放：只读本地文件，不联网、不执行脚本。 */
object UiLottieSkin {
    fun apply(view: View, spec: UiLottieSpec?): Boolean {
        if (spec == null || spec.path.isBlank()) return false
        try {
            val ctx = view.context
            val f = File(spec.path).let { if (it.isAbsolute) it else File(ctx.filesDir, spec.path) }
            if (!f.exists() || f.length() <= 0L) return false
            val result = LottieCompositionFactory.fromJsonInputStream(f.inputStream(), f.absolutePath)
            val drawable = LottieDrawable()
            drawable.setRepeatCount(if (spec.loop) ValueAnimator.INFINITE else 0)
            drawable.setSpeed(spec.speed.coerceIn(0.1f, 4f))
            view.background = drawable
            val main = Handler(Looper.getMainLooper())
            result.addListener {
                main.post {
                    try {
                        val comp = result.value ?: return@post
                        drawable.setComposition(comp)
                        drawable.setBounds(0, 0, view.width.coerceAtLeast(1), view.height.coerceAtLeast(1))
                        if (spec.autoPlay) drawable.playAnimation()
                        view.invalidate()
                    } catch (_: Throwable) {}
                }
            }
            view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) {}
                override fun onViewDetachedFromWindow(v: View) {
                    try { drawable.cancelAnimation() } catch (_: Throwable) {}
                }
            })
            return true
        } catch (_: Throwable) {
            return false
        }
    }
}
