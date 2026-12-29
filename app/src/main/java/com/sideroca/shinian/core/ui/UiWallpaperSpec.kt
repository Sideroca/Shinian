package com.sideroca.shinian.core.ui

import org.json.JSONArray
import org.json.JSONObject

/** 主题包里的壁纸描述：支持 fit 与显式裁剪区域，避免横图被硬塞进竖屏。 */
data class UiWallpaperSpec(
    val path: String = "",
    /** COVER / CONTAIN / STRETCH / TILE */
    val fit: String = "COVER",
    /** 归一化裁剪 [left, top, right, bottom]，0..1；存在时优先于 fit 自动裁剪 */
    val crop: List<Float>? = null,
    val focalX: Float = 0.5f,
    val focalY: Float = 0.5f
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("path", path)
        put("fit", fit)
        crop?.let { c ->
            put("crop", JSONArray().apply { for (v in c) put(v.toDouble()) })
        }
        put("focalX", focalX.toDouble())
        put("focalY", focalY.toDouble())
    }

    companion object {
        fun fromJson(o: JSONObject?): UiWallpaperSpec? {
            if (o == null) return null
            val cropArr = o.optJSONArray("crop")
            val crop = if (cropArr != null && cropArr.length() == 4) {
                val out = ArrayList<Float>()
                for (i in 0 until 4) out.add(cropArr.optDouble(i, 0.0).toFloat().coerceIn(0f, 1f))
                if (out[2] > out[0] && out[3] > out[1]) out else null
            } else null
            return UiWallpaperSpec(
                path = o.optString("path", ""),
                fit = o.optString("fit", "COVER").uppercase(),
                crop = crop,
                focalX = o.optDouble("focalX", 0.5).toFloat().coerceIn(0f, 1f),
                focalY = o.optDouble("focalY", 0.5).toFloat().coerceIn(0f, 1f)
            )
        }
    }
}
