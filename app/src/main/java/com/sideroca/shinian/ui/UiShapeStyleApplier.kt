package com.sideroca.shinian.ui

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.View
import com.sideroca.shinian.core.ui.UiShapeStyle

/** UiShapeStyle → Android GradientDrawable/View 属性的共用映射。 */
object UiShapeStyleApplier {
    fun buildBackground(style: UiShapeStyle?, density: Float, fillOverride: Int? = null): GradientDrawable? {
        if (style == null) return null
        val hasBg = style.fillColor != null || fillOverride != null ||
            (style.gradientStartColor != null && style.gradientEndColor != null) ||
            style.cornerRadiusDp != null || style.cornerRadiiDp != null ||
            style.strokeColor != null || (style.strokeWidthDp ?: 0f) > 0f
        if (!hasBg) return null
        val d = GradientDrawable()
        val gs = style.gradientStartColor
        val ge = style.gradientEndColor
        if (gs != null && ge != null) {
            d.orientation = gradientOrientation(style.gradientAngleDeg)
            d.colors = intArrayOf(gs, ge)
        } else {
            d.setColor(fillOverride ?: style.fillColor ?: Color.TRANSPARENT)
        }
        val radii = style.cornerRadiiDp
        if (radii != null && radii.size == 4) {
            val r = radii.map { it * density }
            d.cornerRadii = floatArrayOf(r[0], r[0], r[1], r[1], r[2], r[2], r[3], r[3])
        } else {
            style.cornerRadiusDp?.let { d.cornerRadius = it * density }
        }
        style.strokeWidthDp?.let { sw -> d.setStroke((sw * density).toInt().coerceAtLeast(1), style.strokeColor ?: Color.TRANSPARENT) }
            ?: style.strokeColor?.let { sc -> d.setStroke((density).toInt().coerceAtLeast(1), sc) }
        return d
    }

    fun apply(view: View, style: UiShapeStyle?, applyPadding: Boolean = true) {
        if (style == null) return
        style.visible?.let { view.visibility = if (it) View.VISIBLE else View.GONE }
        style.alpha?.let { view.alpha = it.coerceIn(0f, 1f) }
        val density = view.resources.displayMetrics.density
        var imageApplied = false
        if (style.imagePath.isNotBlank()) {
            try {
                val f = java.io.File(style.imagePath).let {
                    if (it.isAbsolute) it else java.io.File(view.context.filesDir, style.imagePath)
                }
                if (f.exists() && f.length() > 0) {
                    val ext = f.extension.lowercase()
                    if (ext == "gif" || ext == "webp" || ext == "apng") {
                        UiMediaSkin.decode(f, view)?.let { view.background = it; imageApplied = true }
                    } else {
                        android.graphics.BitmapFactory.decodeFile(f.absolutePath)?.let {
                            view.background = UiAssetDrawable(it, style.imageFit)
                            imageApplied = true
                        }
                    }
                }
            } catch (_: Throwable) {}
        }
        if (!imageApplied) buildBackground(style, density)?.let { view.background = it }
        style.elevationDp?.let { view.elevation = it * density }
        if (applyPadding) {
            val h = style.paddingHorizontalDp ?: style.paddingDp
            val v = style.paddingVerticalDp ?: style.paddingDp
            if (h != null || v != null) {
                view.setPadding(
                    ((h ?: 0f) * density).toInt(), ((v ?: 0f) * density).toInt(),
                    ((h ?: 0f) * density).toInt(), ((v ?: 0f) * density).toInt()
                )
            }
        }
    }

    private fun gradientOrientation(deg: Float): GradientDrawable.Orientation {
        val a = ((deg % 360f) + 360f) % 360f
        return when {
            a < 22.5f || a >= 337.5f -> GradientDrawable.Orientation.TOP_BOTTOM
            a < 67.5f -> GradientDrawable.Orientation.TL_BR
            a < 112.5f -> GradientDrawable.Orientation.LEFT_RIGHT
            a < 157.5f -> GradientDrawable.Orientation.BL_TR
            a < 202.5f -> GradientDrawable.Orientation.BOTTOM_TOP
            a < 247.5f -> GradientDrawable.Orientation.BR_TL
            a < 292.5f -> GradientDrawable.Orientation.RIGHT_LEFT
            else -> GradientDrawable.Orientation.TR_BL
        }
    }
}
