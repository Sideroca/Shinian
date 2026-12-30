package com.sideroca.shinian.core.ui

import org.json.JSONObject

/** 统一主题包里的配色/形状/质感层：可引用 64 套 palette，也可覆盖 11 槽和形状。 */
data class UiThemeSpec(
    val paletteId: String = "",
    val colors: Map<String, Int> = emptyMap(),
    val shapes: Map<String, Float> = emptyMap(),
    val effects: Map<String, Boolean> = emptyMap(),
    /** 主题细项：正文字体 id（拾念为 serif/sans/wenkai/xingshu/xiaowei/smiley/mono） */
    val fontFamily: String = "",
    val noteFontSizeSp: Float? = null,
    val bodyStrokePct: Int? = null,
    /** 音频条配色（底色/边框/播放钮/文字/进度）；默认跟随主题强调色/文字色，旧数据零变化。 */
    val audioBar: UiAudioBarSpec = UiAudioBarSpec()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        if (paletteId.isNotBlank()) put("paletteId", paletteId)
        if (fontFamily.isNotBlank()) put("fontFamily", fontFamily)
        noteFontSizeSp?.let { put("noteFontSizeSp", it.toDouble()) }
        bodyStrokePct?.let { put("bodyStrokePct", it) }
        if (colors.isNotEmpty()) put("colors", JSONObject().apply {
            for ((k, v) in colors) put(k, String.format("#%08X", v))
        })
        if (shapes.isNotEmpty()) put("shapes", JSONObject().apply {
            for ((k, v) in shapes) if (v.isFinite()) put(k, v.toDouble())
        })
        if (effects.isNotEmpty()) put("effects", JSONObject().apply {
            for ((k, v) in effects) put(k, v)
        })
        // 旧导出无音频条自定义时不写该字段，保持旧 JSON 形状。
        if (!audioBar.isDefault) put("audioBar", audioBar.toJson())
    }

    companion object {
        fun fromJson(o: JSONObject?): UiThemeSpec? {
            if (o == null) return null
            val colors = LinkedHashMap<String, Int>()
            o.optJSONObject("colors")?.let { c ->
                for (k in c.keys()) UiPaletteCodec.parseColor(c.optString(k))?.let { colors[k] = it }
            }
            val shapes = LinkedHashMap<String, Float>()
            o.optJSONObject("shapes")?.let { sh ->
                for (k in sh.keys()) shapes[k] = sh.optDouble(k, 0.0).toFloat()
            }
            val effects = LinkedHashMap<String, Boolean>()
            o.optJSONObject("effects")?.let { ef ->
                for (k in ef.keys()) effects[k] = ef.optBoolean(k, false)
            }
            val id = o.optString("paletteId", "")
            val font = o.optString("fontFamily", "")
            val size = if (o.has("noteFontSizeSp") && !o.isNull("noteFontSizeSp")) o.optDouble("noteFontSizeSp", 15.0).toFloat() else null
            val stroke = if (o.has("bodyStrokePct") && !o.isNull("bodyStrokePct")) o.optInt("bodyStrokePct", 0) else null
            val audioBar = UiAudioBarSpec.fromJson(o.optJSONObject("audioBar")) ?: UiAudioBarSpec.DEFAULT
            if (id.isBlank() && colors.isEmpty() && shapes.isEmpty() && effects.isEmpty() &&
                font.isBlank() && size == null && stroke == null && audioBar.isDefault
            ) return null
            return UiThemeSpec(id, colors, shapes, effects, font, size, stroke, audioBar)
        }
    }
}
