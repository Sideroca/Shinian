package com.sideroca.shinian.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.ColorDrawable
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import com.sideroca.shinian.core.ui.UiTransitionPlan
import com.sideroca.shinian.core.ui.UiTransitionPlanner
import com.sideroca.shinian.core.ui.UiTransitionRect
import com.sideroca.shinian.core.ui.UiTransitionSpec
import com.sideroca.shinian.core.ui.UiTransitionType

/**
 * Android 2D 转场覆盖层播放器：按 UiTransitionPlanner 的可测试 plan 用 View 动画播放
 * fade / zoom / sharedElement。只动画覆盖层，结束后移除并回收，不修改源/目标控件的属性。
 */
object UiTransitionPlayer {
    const val OVERLAY_TAG = "ui_transition_overlay"

    /**
     * 在 host（建议 android.R.id.content 的 FrameLayout）上播放转场。
     * sourceView/targetView 用于取相对 host 的矩形与源截图；为空时按视口/纯色 scrim 回退。
     */
    fun play(
        host: FrameLayout,
        spec: UiTransitionSpec,
        sourceView: View? = null,
        targetView: View? = null,
        fallbackColor: Int = 0x55000000,
        onEnd: (() -> Unit)? = null
    ): UiTransitionPlan {
        val vpW = if (host.width > 0) host.width.toFloat() else host.resources.displayMetrics.widthPixels.toFloat()
        val vpH = if (host.height > 0) host.height.toFloat() else host.resources.displayMetrics.heightPixels.toFloat()
        val viewport = UiTransitionRect.viewport(vpW, vpH)
        val sourceRect = sourceView?.let { rectInHost(it, host) }
        val targetRect = targetView?.let { rectInHost(it, host) }
        val plan = UiTransitionPlanner.plan(spec, sourceRect, targetRect, viewport)
        playPlan(host, plan, sourceView, fallbackColor, onEnd)
        return plan
    }

    /** 直接播放已生成的 plan（测试/自定义矩形入口）。 */
    fun playPlan(
        host: FrameLayout,
        plan: UiTransitionPlan,
        snapshotView: View? = null,
        fallbackColor: Int = 0x55000000,
        onEnd: (() -> Unit)? = null
    ): UiTransitionPlan {
        if (plan.type == UiTransitionType.NONE || plan.durationMs <= 0) {
            onEnd?.invoke()
            return plan
        }
        // 移除旧覆盖层，避免快速连续转场叠加
        for (i in host.childCount - 1 downTo 0) {
            val c = host.getChildAt(i)
            if (c.tag == OVERLAY_TAG) host.removeViewAt(i)
        }
        val start = plan.startRect
        val w0 = start.width.toInt().coerceAtLeast(1)
        val h0 = start.height.toInt().coerceAtLeast(1)
        val bmp = snapshot(snapshotView)
        val moving: View = if (bmp != null) {
            ImageView(host.context).apply {
                scaleType = ImageView.ScaleType.FIT_XY
                setImageBitmap(bmp)
            }
        } else {
            View(host.context).apply {
                background = ColorDrawable(fallbackColor)
            }
        }
        val container = FrameLayout(host.context).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            clipChildren = false
            isClickable = false
            isFocusable = false
            tag = OVERLAY_TAG
        }
        container.addView(moving, FrameLayout.LayoutParams(w0, h0))
        host.addView(container)
        moving.pivotX = 0f
        moving.pivotY = 0f
        moving.x = start.x
        moving.y = start.y
        moving.alpha = plan.frameAt(0f).alpha

        val animator = ValueAnimator.ofFloat(0f, 1f)
        animator.duration = plan.durationMs.toLong().coerceAtLeast(1L)
        animator.interpolator = LinearInterpolator()
        var cleaned = false
        fun cleanup() {
            if (cleaned) return
            cleaned = true
            try { host.removeView(container) } catch (_: Throwable) {}
            try { (moving as? ImageView)?.setImageBitmap(null) } catch (_: Throwable) {}
            try { bmp?.recycle() } catch (_: Throwable) {}
        }
        animator.addUpdateListener { a ->
            val t = (a.animatedValue as? Float) ?: 0f
            val frame = plan.frameAt(t)
            moving.x = frame.rect.x
            moving.y = frame.rect.y
            moving.scaleX = frame.rect.width / w0
            moving.scaleY = frame.rect.height / h0
            moving.alpha = frame.alpha
        }
        animator.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                cleanup()
                onEnd?.invoke()
            }
            override fun onAnimationCancel(animation: Animator) {
                cleanup()
            }
        })
        animator.start()
        return plan
    }

    private fun rectInHost(view: View, host: View): UiTransitionRect {
        val vl = IntArray(2)
        val hl = IntArray(2)
        view.getLocationOnScreen(vl)
        host.getLocationOnScreen(hl)
        return UiTransitionRect(
            x = (vl[0] - hl[0]).toFloat(),
            y = (vl[1] - hl[1]).toFloat(),
            width = view.width.toFloat(),
            height = view.height.toFloat()
        )
    }

    private fun snapshot(view: View?): Bitmap? {
        if (view == null) return null
        val w = view.width
        val h = view.height
        if (w <= 0 || h <= 0) return null
        return try {
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            view.draw(canvas)
            bmp
        } catch (_: Throwable) {
            null
        }
    }
}
