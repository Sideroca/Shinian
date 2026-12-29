package com.sideroca.shinian.core.ui

import org.json.JSONObject

/**
 * 声明式 UI 动效/转场参数（纯 JVM）。AI 只能选已注册类型/参数，不执行任意代码。
 * 2D Android 播放器、未来 2.5D/3D 镜头播放器共用这份数据。
 */
data class UiMotionSpec(
    val type: String = "fade", // fade / slideUp / slideDown / scale / fadeScale / rotate / spring / none
    val durationMs: Int = 260,
    val delayMs: Int = 0,
    val easing: String = "easeOutCubic",
    val fromAlpha: Float? = null,
    val toAlpha: Float? = null,
    val fromScale: Float? = null,
    val toScale: Float? = null,
    val fromX: Float? = null,
    val toX: Float? = null,
    val fromY: Float? = null,
    val toY: Float? = null,
    val fromRotation: Float? = null,
    val toRotation: Float? = null,
    val damping: Float = 0.75f,
    val stiffness: Float = 300f
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("type", type)
        put("durationMs", durationMs)
        put("delayMs", delayMs)
        put("easing", easing)
        fromAlpha?.let { put("fromAlpha", it.toDouble()) }
        toAlpha?.let { put("toAlpha", it.toDouble()) }
        fromScale?.let { put("fromScale", it.toDouble()) }
        toScale?.let { put("toScale", it.toDouble()) }
        fromX?.let { put("fromX", it.toDouble()) }
        toX?.let { put("toX", it.toDouble()) }
        fromY?.let { put("fromY", it.toDouble()) }
        toY?.let { put("toY", it.toDouble()) }
        fromRotation?.let { put("fromRotation", it.toDouble()) }
        toRotation?.let { put("toRotation", it.toDouble()) }
        put("damping", damping.toDouble())
        put("stiffness", stiffness.toDouble())
    }

    companion object {
        fun fromJson(o: JSONObject?): UiMotionSpec {
            if (o == null) return UiMotionSpec(type = "none")
            fun optF(key: String): Float? = if (o.has(key) && !o.isNull(key)) o.optDouble(key, 0.0).toFloat() else null
            return UiMotionSpec(
                type = o.optString("type", "fade"),
                durationMs = o.optInt("durationMs", 260),
                delayMs = o.optInt("delayMs", 0),
                easing = o.optString("easing", "easeOutCubic"),
                fromAlpha = optF("fromAlpha"), toAlpha = optF("toAlpha"),
                fromScale = optF("fromScale"), toScale = optF("toScale"),
                fromX = optF("fromX"), toX = optF("toX"),
                fromY = optF("fromY"), toY = optF("toY"),
                fromRotation = optF("fromRotation"), toRotation = optF("toRotation"),
                damping = o.optDouble("damping", 0.75).toFloat(),
                stiffness = o.optDouble("stiffness", 300.0).toFloat()
            )
        }
    }
}

/** 转场描述（2D 页面/共享元素/未来镜头传送门共用）。 */
data class UiTransitionSpec(
    val type: String = "none", // none/fade/zoom/sharedElement/camera
    val durationMs: Int = 300,
    val easing: String = "easeInOutCubic",
    val sourceControlId: String = "",
    val targetControlId: String = "",
    val motion: UiMotionSpec? = null
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("type", type)
        put("durationMs", durationMs)
        put("easing", easing)
        put("sourceControlId", sourceControlId)
        put("targetControlId", targetControlId)
        motion?.let { put("motion", it.toJson()) }
    }

    companion object {
        fun fromJson(o: JSONObject?): UiTransitionSpec {
            if (o == null) return UiTransitionSpec()
            return UiTransitionSpec(
                type = o.optString("type", "none"),
                durationMs = o.optInt("durationMs", 300),
                easing = o.optString("easing", "easeInOutCubic"),
                sourceControlId = o.optString("sourceControlId", ""),
                targetControlId = o.optString("targetControlId", ""),
                motion = o.optJSONObject("motion")?.let { UiMotionSpec.fromJson(it) }
            )
        }
    }
}

object UiEasing {
    private val names = setOf("linear", "easeInCubic", "easeOutCubic", "easeInOutCubic", "easeOutBack", "spring")
    fun isKnown(name: String): Boolean = name in names
    fun value(name: String, t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        return when (name) {
            "linear" -> x
            "easeInCubic" -> x * x * x
            "easeOutCubic" -> 1f - (1f - x) * (1f - x) * (1f - x)
            "easeInOutCubic" -> if (x < 0.5f) 4f * x * x * x else 1f - ((-2f * x + 2f).let { it * it * it }) / 2f
            "easeOutBack" -> 1f + 2.70158f * (x - 1f) * (x - 1f) * (x - 1f) + 1.70158f * (x - 1f) * (x - 1f)
            "spring" -> 1f - kotlin.math.exp(-6f * x) * kotlin.math.cos(10f * x)
            else -> 1f - (1f - x) * (1f - x) * (1f - x)
        }
    }
}
