package com.sideroca.shinian.core.ui

import kotlin.math.max

/** 2D 转场矩形（宿主坐标，像素或任意一致单位）。 */
data class UiTransitionRect(
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float
) {
    val centerX: Float get() = x + width * 0.5f
    val centerY: Float get() = y + height * 0.5f

    fun isFiniteValid(): Boolean =
        x.isFinite() && y.isFinite() && width.isFinite() && height.isFinite() &&
            width > 0f && height > 0f

    companion object {
        fun viewport(width: Float, height: Float): UiTransitionRect =
            UiTransitionRect(0f, 0f, max(1f, width), max(1f, height))
    }
}

enum class UiTransitionType { NONE, FADE, ZOOM, SHARED_ELEMENT }

/** 转场某一时刻的覆盖层状态：矩形 + 透明度。 */
data class UiTransitionFrame(
    val progress: Float,
    val rect: UiTransitionRect,
    val alpha: Float
)

/**
 * 可测试的 2D 转场计划：type/duration/easing/起止矩形，以及按缓动采样覆盖层帧。
 * 覆盖层动画：源矩形 → 目标矩形 + alpha 1→0（FADE/ZOOM/SHARED_ELEMENT 共用，仅矩形语义不同）。
 */
data class UiTransitionPlan(
    val type: UiTransitionType,
    val durationMs: Int,
    val easing: String,
    val startRect: UiTransitionRect,
    val endRect: UiTransitionRect,
    val fallbackApplied: Boolean,
    val sourceControlId: String = "",
    val targetControlId: String = ""
) {
    fun frameAt(progress: Float): UiTransitionFrame {
        val p = progress.coerceIn(0f, 1f)
        if (type == UiTransitionType.NONE) {
            return UiTransitionFrame(p, endRect, 0f)
        }
        val eased = UiEasing.value(easing, p).coerceIn(0f, 1f)
        val rect = UiTransitionRect(
            x = lerp(startRect.x, endRect.x, eased),
            y = lerp(startRect.y, endRect.y, eased),
            width = max(1f, lerp(startRect.width, endRect.width, eased)),
            height = max(1f, lerp(startRect.height, endRect.height, eased))
        )
        val alpha = (1f - eased).coerceIn(0f, 1f)
        return UiTransitionFrame(p, rect, alpha)
    }

    /** 固定 5 个采样帧（0/0.25/0.5/0.75/1），方便 AI/测试检查。 */
    val keyframes: List<UiTransitionFrame>
        get() = (0..4).map { frameAt(it / 4f) }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t
}

/**
 * 纯 JVM 转场编排器：把 UiTransitionSpec + 源/目标矩形/视口转成 UiTransitionPlan。
 * 规则：
 * - fade/zoom/sharedElement 为支持类型；none 保持 none；camera/未知类型回退 fade；
 * - durationMs 夹在 0..3000（负值→0 并回退标记）；未知 easing 回退 easeOutCubic；
 * - sharedElement 缺源或目标矩形时回退 fade；
 * - 非法矩形（NaN/Inf/宽高<=0）丢弃并按视口/对端回退，视口非法回退 1×1。
 */
object UiTransitionPlanner {
    const val MAX_DURATION_MS = 3000
    const val DEFAULT_DURATION_MS = 300
    const val FALLBACK_EASING = "easeOutCubic"

    fun plan(
        spec: UiTransitionSpec,
        sourceRect: UiTransitionRect?,
        targetRect: UiTransitionRect?,
        viewport: UiTransitionRect
    ): UiTransitionPlan {
        var fallback = false
        val rawType = spec.type.trim().lowercase()
        var type = when (rawType) {
            "none", "" -> UiTransitionType.NONE
            "fade" -> UiTransitionType.FADE
            "zoom" -> UiTransitionType.ZOOM
            "sharedelement", "shared_element", "shared-element" -> UiTransitionType.SHARED_ELEMENT
            else -> {
                fallback = true
                UiTransitionType.FADE
            }
        }

        val rawDuration = spec.durationMs
        val duration = when {
            rawDuration < 0 -> { fallback = true; 0 }
            rawDuration > MAX_DURATION_MS -> { fallback = true; MAX_DURATION_MS }
            else -> rawDuration
        }
        val easing = if (UiEasing.isKnown(spec.easing)) spec.easing else {
            fallback = true
            FALLBACK_EASING
        }

        val vp = if (viewport.isFiniteValid()) viewport else {
            fallback = true
            UiTransitionRect(0f, 0f, 1f, 1f)
        }
        val src = sourceRect?.takeIf { it.isFiniteValid() }
        val dst = targetRect?.takeIf { it.isFiniteValid() }
        if (sourceRect != null && src == null) fallback = true
        if (targetRect != null && dst == null) fallback = true

        var start: UiTransitionRect
        var end: UiTransitionRect
        when (type) {
            UiTransitionType.NONE -> {
                start = src ?: dst ?: vp
                end = dst ?: start
            }
            UiTransitionType.FADE -> {
                start = src ?: dst ?: vp
                end = dst ?: start
                if (type == UiTransitionType.FADE && rawType == "fade" && src == null && dst == null) {
                    // 页面级 fade：整视口淡出（覆盖层作为遮罩），不算非法参数
                }
            }
            UiTransitionType.ZOOM -> {
                end = dst ?: vp
                start = src ?: scaleAroundCenter(end, 0.9f)
            }
            UiTransitionType.SHARED_ELEMENT -> {
                if (src == null || dst == null) {
                    fallback = true
                    type = UiTransitionType.FADE
                    start = src ?: dst ?: vp
                    end = dst ?: start
                } else {
                    start = src
                    end = dst
                }
            }
        }

        return UiTransitionPlan(
            type = type,
            durationMs = duration,
            easing = easing,
            startRect = start,
            endRect = end,
            fallbackApplied = fallback,
            sourceControlId = spec.sourceControlId,
            targetControlId = spec.targetControlId
        )
    }

    private fun scaleAroundCenter(rect: UiTransitionRect, factor: Float): UiTransitionRect {
        val w = max(1f, rect.width * factor)
        val h = max(1f, rect.height * factor)
        return UiTransitionRect(
            x = rect.centerX - w * 0.5f,
            y = rect.centerY - h * 0.5f,
            width = w,
            height = h
        )
    }
}
