package com.sideroca.shinian.ui

import android.view.View
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.Interpolator
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import android.view.animation.PathInterpolator
import com.sideroca.shinian.core.ui.UiEasing
import com.sideroca.shinian.core.ui.UiMotionSpec

/**
 * 通用 Android 2D 动效播放器：只解释声明式 UiMotionSpec，不执行代码。
 * 未来 2.5D/3D 镜头可复用同一份 UiMotionSpec/UiTransitionSpec，只换播放后端。
 */
object UiMotionPlayer {
    private fun interpolator(name: String): Interpolator = when (name) {
        "linear" -> LinearInterpolator()
        "easeInCubic" -> AccelerateInterpolator(1.8f)
        "easeInOutCubic" -> PathInterpolator(0.65f, 0f, 0.35f, 1f)
        "easeOutBack" -> OvershootInterpolator(1.2f)
        "spring" -> OvershootInterpolator(1.5f)
        else -> DecelerateInterpolator(1.8f)
    }

    fun reset(view: View) {
        view.animate().cancel()
        view.alpha = 1f
        view.scaleX = 1f
        view.scaleY = 1f
        view.translationX = 0f
        view.translationY = 0f
        view.rotation = 0f
    }

    fun playEnter(view: View, spec: UiMotionSpec?) {
        if (spec == null || spec.type == "none") {
            reset(view)
            return
        }
        val d = view.resources.displayMetrics.density
        val dist = 36f * d
        val type = spec.type
        val fromAlpha = spec.fromAlpha ?: when (type) {
            "fade", "fadeScale", "scale", "slideUp", "slideDown", "rotate", "spring" -> 0f
            else -> 1f
        }
        val fromScale = spec.fromScale ?: when (type) {
            "scale" -> 0.9f
            "fadeScale" -> 0.94f
            "spring" -> 0.92f
            else -> 1f
        }
        val fromX = spec.fromX ?: 0f
        val fromY = spec.fromY ?: when (type) {
            "slideUp" -> dist
            "slideDown" -> -dist
            else -> 0f
        }
        val fromRot = spec.fromRotation ?: when (type) {
            "rotate" -> -8f
            else -> 0f
        }
        view.animate().cancel()
        view.alpha = fromAlpha.coerceIn(0f, 1f)
        view.scaleX = fromScale
        view.scaleY = fromScale
        view.translationX = fromX
        view.translationY = fromY
        view.rotation = fromRot
        val toAlpha = (spec.toAlpha ?: 1f).coerceIn(0f, 1f)
        val toScale = spec.toScale ?: 1f
        val toX = spec.toX ?: 0f
        val toY = spec.toY ?: 0f
        val toRot = spec.toRotation ?: 0f
        view.animate()
            .alpha(toAlpha)
            .scaleX(toScale)
            .scaleY(toScale)
            .translationX(toX)
            .translationY(toY)
            .rotation(toRot)
            .setStartDelay(spec.delayMs.coerceAtLeast(0).toLong())
            .setDuration(spec.durationMs.coerceAtLeast(0).toLong())
            .setInterpolator(interpolator(spec.easing))
            .start()
    }

    fun playExit(view: View, spec: UiMotionSpec?, onEnd: (() -> Unit)? = null) {
        if (spec == null || spec.type == "none") {
            onEnd?.invoke()
            return
        }
        val d = view.resources.displayMetrics.density
        val dist = 24f * d
        val toAlpha = (spec.toAlpha ?: 0f).coerceIn(0f, 1f)
        view.animate().cancel()
        view.animate()
            .alpha(toAlpha)
            .translationY(spec.toY ?: if (spec.type == "slideDown") dist else 0f)
            .scaleX(spec.toScale ?: 1f)
            .scaleY(spec.toScale ?: 1f)
            .setStartDelay(spec.delayMs.coerceAtLeast(0).toLong())
            .setDuration(spec.durationMs.coerceAtLeast(0).toLong())
            .setInterpolator(interpolator(spec.easing))
            .withEndAction {
                reset(view)
                onEnd?.invoke()
            }
            .start()
    }

    fun easingValue(name: String, t: Float): Float = UiEasing.value(name, t)
}
