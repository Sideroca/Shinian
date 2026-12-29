package com.sideroca.shinian.core.ui

import org.json.JSONObject

/**
 * 声明式文字样式子集：字体、字号、字重、斜体/倾斜角、颜色、字距、行距、对齐。
 * 纯 JVM 数据，Android 渲染层映射到 TextView 原生属性；不依赖 App 的字体表。
 */
data class UiTextStyle(
    val fontFamily: String = "",
    val fontSizeSp: Float? = null,
    val fontWeight: Int? = null, // 100..900（粗略映射 bold / normal）
    val italic: Boolean? = null,
    /** 向右倾斜角（度）；0=不倾斜，正值像斜体 */
    val skewXDeg: Float? = null,
    val textColor: Int? = null,
    val letterSpacing: Float? = null, // em
    val lineSpacingMult: Float? = null,
    val lineSpacingAddDp: Float? = null,
    val gravity: String? = null, // left / center / right
    val maxLines: Int? = null,
    val ellipsize: String? = null // end / start / middle / marquee
) {
    fun toJson(): JSONObject = JSONObject().apply {
        if (fontFamily.isNotBlank()) put("fontFamily", fontFamily)
        fontSizeSp?.let { put("fontSizeSp", it.toDouble()) }
        fontWeight?.let { put("fontWeight", it) }
        italic?.let { put("italic", it) }
        skewXDeg?.let { put("skewXDeg", it.toDouble()) }
        textColor?.let { put("textColor", String.format("#%08X", it)) }
        letterSpacing?.let { put("letterSpacing", it.toDouble()) }
        lineSpacingMult?.let { put("lineSpacingMult", it.toDouble()) }
        lineSpacingAddDp?.let { put("lineSpacingAddDp", it.toDouble()) }
        gravity?.let { put("gravity", it) }
        maxLines?.let { put("maxLines", it) }
        ellipsize?.let { put("ellipsize", it) }
    }

    companion object {
        fun fromJson(o: JSONObject?): UiTextStyle? {
            if (o == null) return null
            fun optFloat(key: String): Float? = if (o.has(key) && !o.isNull(key)) o.optDouble(key, 0.0).toFloat() else null
            fun optInt(key: String): Int? = if (o.has(key) && !o.isNull(key)) o.optInt(key, 0) else null
            val color = o.optString("textColor", "").takeIf { it.isNotBlank() }?.let { UiPaletteCodec.parseColor(it) }
            return UiTextStyle(
                fontFamily = o.optString("fontFamily", ""),
                fontSizeSp = optFloat("fontSizeSp"),
                fontWeight = optInt("fontWeight"),
                italic = if (o.has("italic")) o.optBoolean("italic", false) else null,
                skewXDeg = optFloat("skewXDeg"),
                textColor = color,
                letterSpacing = optFloat("letterSpacing"),
                lineSpacingMult = optFloat("lineSpacingMult"),
                lineSpacingAddDp = optFloat("lineSpacingAddDp"),
                gravity = if (o.has("gravity")) o.optString("gravity", "") else null,
                maxLines = optInt("maxLines"),
                ellipsize = if (o.has("ellipsize")) o.optString("ellipsize", "") else null
            )
        }
    }
}
