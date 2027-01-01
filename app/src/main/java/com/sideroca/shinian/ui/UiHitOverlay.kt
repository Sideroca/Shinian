package com.sideroca.shinian.ui

import android.content.Context
import android.graphics.Matrix
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import com.sideroca.shinian.core.ui.ClickGestureRules
import com.sideroca.shinian.core.ui.UiActionRegistry
import com.sideroca.shinian.core.ui.UiControlHitTest
import com.sideroca.shinian.core.ui.UiControlRegistry
import com.sideroca.shinian.core.ui.UiHitKind
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/**
 * 2D 阶段的命中旁路层（视觉上透明、**不再消费真实 View 树触摸**）。
 *
 * 命中真相统一到 core：`UiControlHitTest`（控件本地坐标 + effectiveHit）。
 * 真实点击由窗口级 `UiHitOverlay.dispatchTouch`（ClickSoundRuntime 的 Window.Callback / ClickSoundFrameLayout 调用）路由：
 * - ACTION_DOWN 只记录候选、不吞事件 → 下层 ScrollView / 列表能正常滑动；
 * - 位移超过 slop / 多指 / 长按 → 视为滑动/长按，不执行覆盖动作，事件原样放行；
 * - 有效点击（UP）才向原触摸目标发 CANCEL 并执行覆盖动作，原按钮不会同时触发；
 * - 无命中覆盖或空白处完全走原路径。
 *
 * 每触摸不再全树查找/每次排序：按 pack/catalog 文件时间戳缓存 registry、候选优先级和 controlId→View 索引，
 * 布局变化或重新 apply 后索引按需重建。`onTouchEvent` 保留给直接单测/旧调用方。
 */
class UiHitOverlay(
    private val host: ViewGroup,
    val page: String,
    val actions: UiActionRegistry
) : View(host.context) {
    private var activeControlId: String? = null
    private var downRawX = 0f
    private var downRawY = 0f
    private val slop = ViewConfiguration.get(context).scaledTouchSlop

    private var cachedStamp = ""
    private var cachedRegistry: UiControlRegistry? = null
    private var cachedOrder: List<String> = emptyList()
    private var indexDirty = true
    private val viewIndex = HashMap<String, MutableList<View>>()
    private val matrixValues = FloatArray(9)

    init {
        isClickable = false
        isFocusable = false
        isLongClickable = false
        setWillNotDraw(true)
        host.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> indexDirty = true }
    }

    /** 旁路层自身不参与 ViewGroup 分发触摸：让下层 View（ScrollView/按钮）先正常收到完整手势。 */
    override fun dispatchTouchEvent(event: MotionEvent): Boolean = false

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val hit = findHit(event.rawX, event.rawY) ?: return false
                activeControlId = hit
                downRawX = event.rawX
                downRawY = event.rawY
                return true
            }
            MotionEvent.ACTION_MOVE -> return activeControlId != null
            MotionEvent.ACTION_UP -> {
                val id = activeControlId ?: return false
                activeControlId = null
                val dx = event.rawX - downRawX
                val dy = event.rawY - downRawY
                if (dx * dx + dy * dy <= (slop * 2f) * (slop * 2f)) performHitAction(id)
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

    private fun packStamp(): String {
        return try {
            val p = UiControlRuntime.packFile(context)
            val c = java.io.File(context.filesDir, "ui_catalog.json")
            "${p.lastModified()}:${p.length()}:${c.lastModified()}:${c.length()}"
        } catch (_: Throwable) {
            "0"
        }
    }

    fun registryNow(): UiControlRegistry {
        val stamp = packStamp()
        if (stamp != cachedStamp || cachedRegistry == null) {
            cachedStamp = stamp
            cachedRegistry = try { UiControlRuntime.registry(context, page) } catch (_: Throwable) { null }
            cachedOrder = cachedRegistry?.let { UiControlHitTest.orderedHitIds(it) }.orEmpty()
            indexDirty = true
        }
        return cachedRegistry ?: UiControlRegistry()
    }

    private fun ensureIndex() {
        if (!indexDirty && viewIndex.isNotEmpty()) return
        viewIndex.clear()
        fun walk(v: View) {
            if (v === this) return
            val id = UiControlTags.idOf(v)
            if (!id.isNullOrBlank()) viewIndex.getOrPut(id) { ArrayList() }.add(v)
            if (v is ViewGroup) {
                for (i in 0 until v.childCount) walk(v.getChildAt(i))
            }
        }
        walk(host)
        indexDirty = false
    }

    fun findView(controlId: String): View? {
        ensureIndex()
        val list = viewIndex[controlId] ?: return null
        return list.lastOrNull { it.isAttachedToWindow && it.isShown } ?: list.lastOrNull()
    }

    fun findHit(rawX: Float, rawY: Float): String? {
        val reg = registryNow()
        ensureIndex()
        for (id in cachedOrder) {
            val ov = reg.overrides[id] ?: continue
            if (!interceptsTouch(ov)) continue
            val views = viewIndex[id] ?: continue
            val hitDef = reg.hit(id) ?: continue
            // 同一 controlId 可能对应多张动态卡片：后者（更上层）先判
            for (i in views.indices.reversed()) {
                val view = views[i]
                if (!view.isShown) continue
                val local = localPoint(view, rawX, rawY) ?: continue
                if (UiControlHitTest.containsLocal(hitDef, view.width.toFloat(), view.height.toFloat(), local.first, local.second)) {
                    return id
                }
            }
        }
        return null
    }

    /** 屏幕坐标 → 控件本地坐标（逆变换外观 scale/rotation 矩阵，和 core 本地坐标语义一致）。 */
    private fun localPoint(view: View, rawX: Float, rawY: Float): Pair<Float, Float>? {
        val vl = IntArray(2)
        view.getLocationOnScreen(vl)
        var lx = rawX - vl[0]
        var ly = rawY - vl[1]
        try {
            view.matrix.getValues(matrixValues)
            val a = matrixValues[Matrix.MSCALE_X]
            val b = matrixValues[Matrix.MSKEW_X]
            val c = matrixValues[Matrix.MSKEW_Y]
            val d = matrixValues[Matrix.MSCALE_Y]
            val det = a * d - b * c
            if (kotlin.math.abs(det) > 1e-5f) {
                val tx = lx
                val ty = ly
                lx = (d * tx - b * ty) / det
                ly = (-c * tx + a * ty) / det
            }
        } catch (_: Throwable) {
        }
        return lx to ly
    }

    private fun performHitAction(id: String) {
        val reg = registryNow()
        val actionId = reg.actionId(id) ?: ""
        if (actionId.isNotBlank() && actions.has(actionId)) {
            actions.execute(actionId)
            findView(id)?.let { v -> v.isSelected = actions.state(actionId)?.selected == true }
        } else {
            findView(id)?.performClick()
        }
    }

    companion object {
        private val slopCache = WeakHashMap<View, Float>()
        private val gestureByRoot = WeakHashMap<View, HitGesture>()
        private val overlayByRoot = WeakHashMap<View, WeakReference<UiHitOverlay>>()

        private data class HitGesture(
            val overlay: UiHitOverlay,
            val controlId: String,
            val downX: Float,
            val downY: Float,
            val downTime: Long,
            var maxPointers: Int,
            var canceled: Boolean
        )

        /**
         * 只有“改了动作绑定”或“改了独立命中区”的 override 才需要旁路层截触摸；
         * 纯换图/改颜色/改文字样式（hit 仍为空增量补丁、actionId 为空）必须把触摸留给原 View，
         * 否则整个页面都没有控件能滚动了（B178）。
         */
        internal fun interceptsTouch(ov: com.sideroca.shinian.core.ui.UiControlOverride): Boolean =
            ov.actionId != null || !ov.hit.isPatchEmpty()

        fun install(root: ViewGroup, page: String, actions: UiActionRegistry): UiHitOverlay {
            val existing = (0 until root.childCount)
                .map { root.getChildAt(it) }
                .firstOrNull { it is UiHitOverlay } as? UiHitOverlay
            if (existing != null) root.removeView(existing)
            val overlay = UiHitOverlay(root, page, actions)
            // 旁路层只作命中测试锚点，不消费触摸；触摸路由走窗口级 dispatchTouch
            root.addView(overlay, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            ))
            overlayByRoot.clear()
            return overlay
        }

        private fun findOverlayIn(root: View): UiHitOverlay? {
            if (root is UiHitOverlay) return root
            if (root is ViewGroup) {
                for (i in root.childCount - 1 downTo 0) {
                    val c = root.getChildAt(i)
                    if (c is UiHitOverlay) return c
                    findOverlayIn(c)?.let { return it }
                }
            }
            return null
        }

        private fun overlayFor(root: View): UiHitOverlay? {
            overlayByRoot[root]?.get()?.let { if (it.parent != null) return it }
            val found = findOverlayIn(root)
            overlayByRoot[root] = found?.let { WeakReference(it) } ?: return null
            return found
        }

        private fun slopOf(root: View): Float =
            slopCache.getOrPut(root) {
                ViewConfiguration.get(root.context).scaledTouchSlop.toFloat()
            }

        /**
         * 窗口级命中路由（在任何触摸分发前调用）：
         * @return true 表示本次 UP 已被覆盖动作消费（调用方不要再分发给原 View）；滑动手势始终 false。
         */
        fun dispatchTouch(root: View, event: MotionEvent): Boolean {
            val action = event.actionMasked
            if (action == MotionEvent.ACTION_DOWN) {
                val overlay = overlayFor(root) ?: return false
                if (!overlay.isShown) return false
                val id = try { overlay.findHit(event.rawX, event.rawY) } catch (_: Throwable) { null }
                if (id == null) {
                    gestureByRoot.remove(root)
                    return false
                }
                gestureByRoot[root] = HitGesture(
                    overlay = overlay,
                    controlId = id,
                    downX = event.rawX,
                    downY = event.rawY,
                    downTime = event.eventTime,
                    maxPointers = event.pointerCount,
                    canceled = event.pointerCount > 1
                )
                return false
            }
            val g = gestureByRoot[root]
            when (action) {
                MotionEvent.ACTION_POINTER_DOWN -> {
                    if (g != null) {
                        g.maxPointers = maxOf(g.maxPointers, event.pointerCount)
                        if (event.pointerCount > 1) g.canceled = true
                    }
                    return false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (g != null) {
                        if (event.pointerCount > 1) {
                            g.maxPointers = maxOf(g.maxPointers, event.pointerCount)
                            g.canceled = true
                        }
                        val dx = event.rawX - g.downX
                        val dy = event.rawY - g.downY
                        val slop = slopOf(root)
                        if (dx * dx + dy * dy > slop * slop) g.canceled = true
                    }
                    return false
                }
                MotionEvent.ACTION_UP -> {
                    if (g == null) return false
                    gestureByRoot.remove(root)
                    if (g.canceled) return false
                    val dx = event.rawX - g.downX
                    val dy = event.rawY - g.downY
                    val slop = slopOf(root)
                    val isClick = ClickGestureRules.isClick(
                        startX = g.downX, startY = g.downY,
                        endX = event.rawX, endY = event.rawY,
                        durationMs = event.eventTime - g.downTime,
                        touchSlopPx = slop, maxPointerCount = g.maxPointers
                    )
                    if (!isClick) return false
                    val upId = try { g.overlay.findHit(event.rawX, event.rawY) } catch (_: Throwable) { null }
                    if (upId != g.controlId) return false
                    // 先给原触摸目标发 CANCEL，避免原按钮 click 和覆盖动作同时触发
                    val cancel = MotionEvent.obtain(
                        event.downTime, event.eventTime, MotionEvent.ACTION_CANCEL,
                        event.x, event.y, event.metaState
                    )
                    try { root.dispatchTouchEvent(cancel) } catch (_: Throwable) {}
                    cancel.recycle()
                    g.overlay.performHitAction(g.controlId)
                    return true
                }
                MotionEvent.ACTION_CANCEL -> {
                    gestureByRoot.remove(root)
                    return false
                }
            }
            return false
        }
    }
}
