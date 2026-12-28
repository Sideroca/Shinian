package com.sideroca.shinian

import android.graphics.Color
import org.json.JSONObject

/**
 * 首页声音按钮「按住拖到卡片」连线的可调参数。
 * 默认是精致银白细线；支持 JSON 覆盖线宽/透明度/光晕/颜色，以及导入图片作为连线纹理。
 */
data class HomeAudioLinkParams(
    val widthDp: Float = 1.6f,
    val alphaPct: Int = 100,
    val glowPct: Int = 45,
    val coreColor: Int = 0xFFFFFFFF.toInt(),
    val outerColor: Int = 0xCCE6EDF7.toInt(),
    val glowColor: Int = 0x55DDE6F2.toInt(),
    val imageMode: String = "tile",
    val imageScalePct: Int = 100
) {
    fun clamped(): HomeAudioLinkParams = copy(
        widthDp = widthDp.coerceIn(0.6f, 6f),
        alphaPct = alphaPct.coerceIn(10, 100),
        glowPct = glowPct.coerceIn(0, 100),
        imageMode = if (imageMode.equals("stretch", true)) "stretch" else "tile",
        imageScalePct = imageScalePct.coerceIn(40, 300)
    )

    fun toJson(): String = JSONObject()
        .put("widthDp", widthDp.toDouble())
        .put("alphaPct", alphaPct)
        .put("glowPct", glowPct)
        .put("coreColor", colorHex(coreColor))
        .put("outerColor", colorHex(outerColor))
        .put("glowColor", colorHex(glowColor))
        .put("imageMode", imageMode)
        .put("imageScalePct", imageScalePct)
        .toString()

    companion object {
        fun defaultJson(): String = HomeAudioLinkParams().toJson()

        private fun colorHex(c: Int): String = String.format("#%08X", c)

        private fun parseColor(v: Any?, fallback: Int): Int {
            return try {
                when (v) {
                    is Number -> v.toInt()
                    is String -> {
                        val s = v.trim()
                        if (s.startsWith("#")) Color.parseColor(if (s.length == 7) "#FF" + s.substring(1) else s)
                        else s.toLong(16).toInt()
                    }
                    else -> fallback
                }
            } catch (_: Throwable) {
                fallback
            }
        }

        /** 解析失败返回 null（用于「应用 JSON」提示错误）；空字符串返回默认值。 */
        fun parseOrNull(raw: String?): HomeAudioLinkParams? {
            val s = raw?.trim().orEmpty()
            if (s.isEmpty()) return HomeAudioLinkParams()
            return try {
                val o = JSONObject(s)
                val d = HomeAudioLinkParams()
                HomeAudioLinkParams(
                    widthDp = o.optDouble("widthDp", d.widthDp.toDouble()).toFloat(),
                    alphaPct = o.optInt("alphaPct", d.alphaPct),
                    glowPct = o.optInt("glowPct", d.glowPct),
                    coreColor = parseColor(o.opt("coreColor"), d.coreColor),
                    outerColor = parseColor(o.opt("outerColor"), d.outerColor),
                    glowColor = parseColor(o.opt("glowColor"), d.glowColor),
                    imageMode = o.optString("imageMode", d.imageMode),
                    imageScalePct = o.optInt("imageScalePct", d.imageScalePct)
                ).clamped()
            } catch (_: Throwable) {
                null
            }
        }

        fun fromJson(raw: String?): HomeAudioLinkParams = parseOrNull(raw) ?: HomeAudioLinkParams()
    }
}
