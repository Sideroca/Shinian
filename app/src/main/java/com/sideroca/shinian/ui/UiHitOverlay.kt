package com.sideroca.shinian.ui

import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import com.sideroca.shinian.core.ui.UiActionRegistry
import com.sideroca.shinian.core.ui.UiHitKind

/**
 * 2D 阶段的轻量命中旁路层：盖在页面根布局上，只拦截有 UiControlOverride 的控件。
 * 没有命中时返回 false，让触摸照常落到原 Android View 树；命中时按 controlId 执行动作。
 */
class UiHitOverlay(
    private val host: ViewGroup,
    private val page: String,
    private val actions: UiActionRegistry
) : View(host.context) {
    private var activeControlId: String? = null
    private var downRawX = 0f
    private var downRawY = 0f
    private val slop = android.view.ViewConfiguration.get(context).scaledTouchSlop

    init {
        isClickable = false
        isFocusable = false
        isLongClickable = false
        setWillNotDraw(true)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val hit = findHit(event.rawX, event.rawY) ?: return false
                activeControlId = hit
                downRawX = event.rawX
                downRawY = event.rawY
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (activeControlId == null) return false
                return true
            }
            MotionEvent.ACTION_UP -> {
                val id = activeControlId ?: return false
                activeControlId = null
                val dx = event.rawX - downRawX
                val dy = event.rawY - downRawY
                if (dx * dx + dy * dy <= (slop * 2f) * (slop * 2f)) {
                    val reg = UiControlRuntime.registry(context, page)
                    val actionId = reg.actionId(id) ?: ""
                    if (actionId.isNotBlank() && actions.has(actionId)) {
                        actions.execute(actionId)
                        findView(host, id)?.let { v ->
                            v.isSelected = actions.state(actionId)?.selected == true
                        }
                    } else {
                        findView(host, id)?.performClick()
                    }
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                activeControlId = null
                return true
            }
        }
        return false
    }

    /** 全局点击音分发用：当前屏幕坐标命中的覆盖控件与页面（未命中返回 null）。 */
    fun hitAt(rawX: Float, rawY: Float): Pair<String, String>? {
        if (!isShown) return null
        val id = try { findHit(rawX, rawY) } catch (_: Throwable) { null } ?: return null
        return id to page
    }

    private fun findHit(rawX: Float, rawY: Float): String? {
        val reg = UiControlRuntime.registry(context, page)
        val loc = IntArray(2)
        getLocationOnScreen(loc)
        val candidates = reg.overrides.values.asSequence()
            .filter {
                !it.removed && !it.hidden &&
                    reg.descriptor(it.controlId)?.kind != com.sideroca.shinian.core.ui.UiControlKind.SURFACE &&
                    interceptsTouch(it)
            }
            .sortedByDescending { it.zIndex }
        for (ov in candidates) {
            val view = findView(host, ov.controlId) ?: continue
            if (!view.isShown) continue
            val vl = IntArray(2)
            view.getLocationOnScreen(vl)
            var lx = rawX - vl[0]
            var ly = rawY - vl[1]
            // 外观 scale/rotation 后，屏幕点要逆变换回控件本地坐标，命中区才不会跟视觉错位
            try {
                val vals = FloatArray(9)
                view.matrix.getValues(vals)
                val a = vals[android.graphics.Matrix.MSCALE_X]
                val b = vals[android.graphics.Matrix.MSKEW_X]
                val c = vals[android.graphics.Matrix.MSKEW_Y]
                val d = vals[android.graphics.Matrix.MSCALE_Y]
                val det = a * d - b * c
                if (kotlin.math.abs(det) > 1e-5f) {
                    val tx = lx; val ty = ly
                    lx = (d * tx - b * ty) / det
                    ly = (-c * tx + a * ty) / det
                }
            } catch (_: Throwable) {}
            val hit = if (ov.hit.width > 0f && ov.hit.height > 0f) {
                ov.hit
            } else {
                // 没有单独命中区时默认沿用原控件矩形
                ov.hit.copy(x = 0f, y = 0f, width = view.width.toFloat(), height = view.height.toFloat())
            }
            if (hit.enabled && hit.kind != UiHitKind.NONE && hit.contains(lx, ly)) return ov.controlId
        }
        return null
    }

    private fun findView(root: View, controlId: String): View? {
        if (root !== this && UiControlTags.idOf(root) == controlId) return root
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                // overlay 自己加在最后，不能递归回自身
                val child = root.getChildAt(i)
                if (child === this) continue
                findView(child, controlId)?.let { return it }
            }
        }
        return null
    }

    companion object {
        /**
         * 只有“改了动作绑定”或“改了独立命中区”的 override 才需要旁路层截触摸；
         * 纯换图/改颜色/改文字样式（hit 仍为默认 RECT 0×0、actionId 为空）必须把触摸留给原 View，
         * 否则整个页面都没有控件能滚动了（B178：AI 给所有控件写视觉覆盖后设置页卡死的原因）。
         */
        internal fun interceptsTouch(ov: com.sideroca.shinian.core.ui.UiControlOverride): Boolean =
            ov.actionId != null || ov.hit != com.sideroca.shinian.core.ui.UiHitRegion()

        fun install(root: ViewGroup, page: String, actions: UiActionRegistry): UiHitOverlay {
            val existing = (0 until root.childCount)
                .map { root.getChildAt(it) }
                .firstOrNull { it is UiHitOverlay } as? UiHitOverlay
            if (existing != null) {
                root.removeView(existing)
            }
            val overlay = UiHitOverlay(root, page, actions)
            root.addView(overlay, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            ))
            return overlay
        }
    }
}
