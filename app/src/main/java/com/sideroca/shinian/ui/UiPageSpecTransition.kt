package com.sideroca.shinian.ui

import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import com.sideroca.shinian.core.ui.UiTransitionPlan
import com.sideroca.shinian.core.ui.UiTransitionSpec

/**
 * PageSpec 页面转场的实际接入点：UiPageSpecRenderer.render 渲染完页面并 attach 后，
 * 若 page.transition 是 fade/zoom/sharedElement，就在 android.R.id.content 上播放覆盖层转场。
 * controlId 通过 UiControlTags 定位源/目标控件；找不到时由 planner 回退到视口/对端矩形。
 */
object UiPageSpecTransition {

    fun isSupported(spec: UiTransitionSpec?): Boolean {
        if (spec == null) return false
        return when (spec.type.trim().lowercase()) {
            "fade", "zoom", "sharedelement", "shared_element", "shared-element" -> true
            else -> false
        }
    }

    /** 等 root 完成 attach/布局后再播放，避免在渲染构造期取不到 host/尺寸。 */
    fun schedule(root: View, spec: UiTransitionSpec?) {
        if (!isSupported(spec) || spec == null) return
        val play = {
            root.post {
                val host = root.rootView?.findViewById<FrameLayout>(android.R.id.content) ?: return@post
                if (host.width <= 0 || host.height <= 0) return@post
                play(root, host, spec)
            }
        }
        if (root.isAttachedToWindow) {
            play()
        } else {
            root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) {
                    root.removeOnAttachStateChangeListener(this)
                    play()
                }
                override fun onViewDetachedFromWindow(v: View) {}
            })
        }
    }

    fun play(root: View, host: FrameLayout, spec: UiTransitionSpec): UiTransitionPlan {
        val src = findControl(root, spec.sourceControlId)
        val dst = findControl(root, spec.targetControlId)
        return UiTransitionPlayer.play(
            host = host,
            spec = spec,
            sourceView = src,
            targetView = dst
        )
    }

    private fun findControl(root: View, controlId: String): View? {
        if (controlId.isBlank()) return null
        if (UiControlTags.idOf(root) == controlId) return root
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                findControl(root.getChildAt(i), controlId)?.let { return it }
            }
        }
        return null
    }
}
