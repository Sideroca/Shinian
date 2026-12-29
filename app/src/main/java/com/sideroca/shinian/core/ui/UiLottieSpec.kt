package com.sideroca.shinian.core.ui

import org.json.JSONObject

/** Lottie 动画皮肤：本地 JSON（不含远程 URL/脚本）。 */
data class UiLottieSpec(
    val path: String = "",
    val loop: Boolean = true,
    val autoPlay: Boolean = true,
    val speed: Float = 1f
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("path", path)
        put("loop", loop)
        put("autoPlay", autoPlay)
        put("speed", speed.toDouble())
    }

    companion object {
        fun fromJson(o: JSONObject?): UiLottieSpec? {
            if (o == null) return null
            val p = o.optString("path", "")
            if (p.isBlank()) return null
            return UiLottieSpec(
                path = p,
                loop = o.optBoolean("loop", true),
                autoPlay = o.optBoolean("autoPlay", true),
                speed = o.optDouble("speed", 1.0).toFloat().coerceIn(0.1f, 4f)
            )
        }
    }
}
