package com.sideroca.shinian.core.ui

import org.json.JSONArray
import org.json.JSONObject

/**
 * 声明式外形样式子集：背景/渐变、圆角、边框、阴影、内边距、透明度。
 * 纯 JVM 数据，Android 渲染层映射到 GradientDrawable / View.elevation / padding。
 */
data class UiShapeStyle(
    val fillColor: Int? = null,
    /** 背景图片（相对 filesDir 或绝对路径；支持静态 PNG/JPG/WebP 与动态 GIF/WebP） */
    val imagePath: String = "",
    val imageFit: UiImageFit = UiImageFit.FIT_CENTER,
    val gradientStartColor: Int? = null,
    val gradientEndColor: Int? = null,
    /** 0=上→下，90=左→右，180=下→上，270=右→左；对角按最近方向映射 */
    val gradientAngleDeg: Float = 0f,
    val cornerRadiusDp: Float? = null,
    /** 四角 [左上,右上,右下,左下]；存在时优先于 cornerRadiusDp */
    val cornerRadiiDp: List<Float>? = null,
    val strokeColor: Int? = null,
    val strokeWidthDp: Float? = null,
    val elevationDp: Float? = null,
    val paddingDp: Float? = null,
    val paddingHorizontalDp: Float? = null,
    val paddingVerticalDp: Float? = null,
    val alpha: Float? = null,
    val visible: Boolean? = null
) {
    /** 作为增量补丁叠加到 base 外形样式：非空字段覆盖，空字段跟随 base。 */
    fun mergePatchOnto(base: UiShapeStyle?): UiShapeStyle {
        val b = base
        return UiShapeStyle(
            fillColor = fillColor ?: b?.fillColor,
            imagePath = imagePath.ifBlank { b?.imagePath.orEmpty() },
            imageFit = if (imagePath.isNotBlank() || imageFit != UiImageFit.FIT_CENTER) imageFit
                else (b?.imageFit ?: UiImageFit.FIT_CENTER),
            gradientStartColor = gradientStartColor ?: b?.gradientStartColor,
            gradientEndColor = gradientEndColor ?: b?.gradientEndColor,
            gradientAngleDeg = if (gradientStartColor != null || gradientEndColor != null) gradientAngleDeg
                else (b?.gradientAngleDeg ?: 0f),
            cornerRadiusDp = cornerRadiusDp ?: b?.cornerRadiusDp,
            cornerRadiiDp = cornerRadiiDp ?: b?.cornerRadiiDp,
            strokeColor = strokeColor ?: b?.strokeColor,
            strokeWidthDp = strokeWidthDp ?: b?.strokeWidthDp,
            elevationDp = elevationDp ?: b?.elevationDp,
            paddingDp = paddingDp ?: b?.paddingDp,
            paddingHorizontalDp = paddingHorizontalDp ?: b?.paddingHorizontalDp,
            paddingVerticalDp = paddingVerticalDp ?: b?.paddingVerticalDp,
            alpha = alpha ?: b?.alpha,
            visible = visible ?: b?.visible
        )
    }

    fun toJson(): JSONObject = JSONObject().apply {
        fillColor?.let { put("fillColor", String.format("#%08X", it)) }
        if (imagePath.isNotBlank()) {
            put("imagePath", imagePath)
            put("imageFit", imageFit.name)
        }
        gradientStartColor?.let { put("gradientStartColor", String.format("#%08X", it)) }
        gradientEndColor?.let { put("gradientEndColor", String.format("#%08X", it)) }
        if (gradientStartColor != null || gradientEndColor != null) UiJsonNumbers.put(this, "gradientAngleDeg", gradientAngleDeg, 0f)
        UiJsonNumbers.putOpt(this, "cornerRadiusDp", cornerRadiusDp)
        cornerRadiiDp?.let { arr -> put("cornerRadiiDp", JSONArray().apply { for (v in arr) put(UiJsonNumbers.finite(v, 0f).toDouble()) }) }
        strokeColor?.let { put("strokeColor", String.format("#%08X", it)) }
        UiJsonNumbers.putOpt(this, "strokeWidthDp", strokeWidthDp)
        UiJsonNumbers.putOpt(this, "elevationDp", elevationDp)
        UiJsonNumbers.putOpt(this, "paddingDp", paddingDp)
        UiJsonNumbers.putOpt(this, "paddingHorizontalDp", paddingHorizontalDp)
        UiJsonNumbers.putOpt(this, "paddingVerticalDp", paddingVerticalDp)
        UiJsonNumbers.putOpt(this, "alpha", alpha)
        visible?.let { put("visible", it) }
    }

    companion object {
        fun fromJson(o: JSONObject?): UiShapeStyle? {
            if (o == null) return null
            fun optFloat(key: String): Float? = if (o.has(key) && !o.isNull(key)) o.optDouble(key, 0.0).toFloat() else null
            fun parseColor(key: String): Int? = o.optString(key, "").takeIf { it.isNotBlank() }?.let { UiPaletteCodec.parseColor(it) }
            val radii = o.optJSONArray("cornerRadiiDp")?.let { arr ->
                val out = ArrayList<Float>()
                for (i in 0 until arr.length()) out.add(arr.optDouble(i, 0.0).toFloat())
                if (out.size == 4) out else null
            }
            return UiShapeStyle(
                fillColor = parseColor("fillColor"),
                imagePath = o.optString("imagePath", ""),
                imageFit = runCatching { UiImageFit.valueOf(o.optString("imageFit", "FIT_CENTER")) }.getOrDefault(UiImageFit.FIT_CENTER),
                gradientStartColor = parseColor("gradientStartColor"),
                gradientEndColor = parseColor("gradientEndColor"),
                gradientAngleDeg = o.optDouble("gradientAngleDeg", 0.0).toFloat(),
                cornerRadiusDp = optFloat("cornerRadiusDp"),
                cornerRadiiDp = radii,
                strokeColor = parseColor("strokeColor"),
                strokeWidthDp = optFloat("strokeWidthDp"),
                elevationDp = optFloat("elevationDp"),
                paddingDp = optFloat("paddingDp"),
                paddingHorizontalDp = optFloat("paddingHorizontalDp"),
                paddingVerticalDp = optFloat("paddingVerticalDp"),
                alpha = optFloat("alpha"),
                visible = if (o.has("visible")) o.optBoolean("visible", true) else null
            )
        }
    }
}
