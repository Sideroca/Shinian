package com.sideroca.shinian.core.ui

import org.json.JSONObject

/** 批量涂装规则：一张图片/颜色一次性应用到匹配的控件（显式 override 优先）。 */
data class UiBatchRule(
    val id: String = "",
    /** 逗号分隔：* | home.* | look.* | controlId 精确匹配 */
    val targets: String = "*",
    val exclude: String = "",
    val image: String = "",
    val fit: UiImageFit = UiImageFit.FIT_CENTER,
    val tintColor: Int? = null,
    val fillColor: Int? = null,
    val alpha: Float = 1f,
    /** true=图片只做背景纹理，保留文字/图标 */
    val backgroundOnly: Boolean = true
) {
    fun matches(controlId: String, page: String): Boolean {
        if (matchAny(controlId, page, exclude)) return false
        return matchAny(controlId, page, targets)
    }

    private fun matchAny(controlId: String, page: String, raw: String): Boolean {
        if (raw.isBlank()) return false
        for (part in raw.split(',')) {
            val s = part.trim()
            if (s.isEmpty()) continue
            if (s == "*") return true
            if (s.endsWith("*")) {
                val prefix = s.dropLast(1)
                if (controlId.startsWith(prefix) || page.startsWith(prefix)) return true
            } else if (s == controlId || s == page) return true
        }
        return false
    }

    fun toJson(): JSONObject = JSONObject().apply {
        if (id.isNotBlank()) put("id", id)
        put("targets", targets)
        if (exclude.isNotBlank()) put("exclude", exclude)
        if (image.isNotBlank()) put("image", image)
        put("fit", fit.name)
        tintColor?.let { put("tintColor", String.format("#%08X", it)) }
        fillColor?.let { put("fillColor", String.format("#%08X", it)) }
        put("alpha", alpha.toDouble())
        put("backgroundOnly", backgroundOnly)
    }

    companion object {
        fun fromJson(o: JSONObject): UiBatchRule = UiBatchRule(
            id = o.optString("id", ""),
            targets = o.optString("targets", "*"),
            exclude = o.optString("exclude", ""),
            image = o.optString("image", ""),
            fit = runCatching { UiImageFit.valueOf(o.optString("fit", "FIT_CENTER")) }.getOrDefault(UiImageFit.FIT_CENTER),
            tintColor = o.optString("tintColor", "").takeIf { it.isNotBlank() }?.let { UiPaletteCodec.parseColor(it) },
            fillColor = o.optString("fillColor", "").takeIf { it.isNotBlank() }?.let { UiPaletteCodec.parseColor(it) },
            alpha = o.optDouble("alpha", 1.0).toFloat(),
            backgroundOnly = o.optBoolean("backgroundOnly", true)
        )
    }
}
