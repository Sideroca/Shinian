package com.sideroca.shinian.core.ui

import org.json.JSONObject

/**
 * 声明式控件特效（纯 JVM 数据，不执行代码）：
 * - alpha / elevationDp / textColor：B120 已有基础字段；
 * - textShadow*：TextView 文字阴影/发光；
 * - glowColor + glowRadiusDp：零偏移文字发光（与 textShadow 同时存在时 textShadow 优先）。
 */
data class UiEffectSpec(
    val alpha: Float = 1f,
    val elevationDp: Float? = null,
    val textColor: Int? = null,
    val textShadowColor: Int? = null,
    val textShadowRadiusDp: Float? = null,
    val textShadowDx: Float? = null,
    val textShadowDy: Float? = null,
    val glowColor: Int? = null,
    val glowRadiusDp: Float? = null
) {
    val hasTextShadow: Boolean
        get() = textShadowColor != null || glowColor != null

    fun toJson(): JSONObject = JSONObject().apply {
        put("alpha", alpha.toDouble())
        elevationDp?.let { put("elevationDp", it.toDouble()) }
        textColor?.let { put("textColor", String.format("#%08X", it)) }
        textShadowColor?.let { put("textShadowColor", String.format("#%08X", it)) }
        textShadowRadiusDp?.let { put("textShadowRadiusDp", it.toDouble()) }
        textShadowDx?.let { put("textShadowDx", it.toDouble()) }
        textShadowDy?.let { put("textShadowDy", it.toDouble()) }
        glowColor?.let { put("glowColor", String.format("#%08X", it)) }
        glowRadiusDp?.let { put("glowRadiusDp", it.toDouble()) }
    }

    companion object {
        fun parse(json: String?): UiEffectSpec? {
            if (json.isNullOrBlank()) return null
            return try {
                val o = JSONObject(json)
                fun optFloat(key: String): Float? {
                    if (!o.has(key) || o.isNull(key)) return null
                    val d = o.optDouble(key, Double.NaN)
                    return if (d.isNaN()) null else d.toFloat()
                }
                fun optColor(key: String): Int? =
                    o.optString(key, "").takeIf { it.isNotBlank() }?.let { UiPaletteCodec.parseColor(it) }
                UiEffectSpec(
                    alpha = o.optDouble("alpha", 1.0).toFloat().coerceIn(0f, 1f),
                    elevationDp = optFloat("elevationDp"),
                    textColor = optColor("textColor"),
                    textShadowColor = optColor("textShadowColor"),
                    textShadowRadiusDp = optFloat("textShadowRadiusDp"),
                    textShadowDx = optFloat("textShadowDx"),
                    textShadowDy = optFloat("textShadowDy"),
                    glowColor = optColor("glowColor"),
                    glowRadiusDp = optFloat("glowRadiusDp")
                )
            } catch (_: Throwable) {
                null
            }
        }
    }
}
