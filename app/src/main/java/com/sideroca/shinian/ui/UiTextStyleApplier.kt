package com.sideroca.shinian.ui

import android.graphics.Typeface
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.widget.TextView
import com.sideroca.shinian.core.ui.UiTextStyle

/** 把声明式 UiTextStyle 映射到 Android TextView；支持快照/恢复，供 UiControlApplier 与 PageSpec 渲染器共用。 */
object UiTextStyleApplier {
    data class Snapshot(
        val typeface: Typeface?,
        val textSize: Float,
        val textColor: Int,
        val letterSpacing: Float,
        val textSkewX: Float,
        val lineSpacingMult: Float,
        val lineSpacingAdd: Float,
        val maxLines: Int,
        val ellipsize: TextUtils.TruncateAt?,
        val gravity: Int
    )

    fun snapshot(tv: TextView): Snapshot = Snapshot(
        typeface = tv.typeface,
        textSize = tv.textSize,
        textColor = tv.currentTextColor,
        letterSpacing = tv.letterSpacing,
        textSkewX = tv.paint.textSkewX,
        lineSpacingMult = tv.lineSpacingMultiplier,
        lineSpacingAdd = tv.lineSpacingExtra,
        maxLines = tv.maxLines,
        ellipsize = tv.ellipsize,
        gravity = tv.gravity
    )

    fun restore(tv: TextView, s: Snapshot) {
        try {
            tv.typeface = s.typeface
            tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, s.textSize)
            tv.setTextColor(s.textColor)
            tv.letterSpacing = s.letterSpacing
            tv.paint.textSkewX = s.textSkewX
            tv.setLineSpacing(s.lineSpacingAdd, s.lineSpacingMult)
            tv.maxLines = s.maxLines
            tv.ellipsize = s.ellipsize
            tv.gravity = s.gravity
        } catch (_: Throwable) {}
    }

    fun apply(tv: TextView, style: UiTextStyle?) {
        if (style == null) return
        try {
            val weight = (style.fontWeight ?: 400).coerceIn(100, 900)
            val italic = style.italic == true
            val wantStyle = when {
                italic && weight >= 600 -> Typeface.BOLD_ITALIC
                italic -> Typeface.ITALIC
                weight >= 600 -> Typeface.BOLD
                else -> Typeface.NORMAL
            }
            if (style.fontFamily.isNotBlank()) {
                tv.typeface = Typeface.create(style.fontFamily, wantStyle)
            } else if (style.italic != null || style.fontWeight != null) {
                tv.typeface = Typeface.create(tv.typeface ?: Typeface.DEFAULT, wantStyle)
            }
            style.fontSizeSp?.let { if (it > 0f) tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, it) }
            style.textColor?.let { tv.setTextColor(it) }
            style.letterSpacing?.let { tv.letterSpacing = it }
            if (style.lineSpacingMult != null || style.lineSpacingAddDp != null) {
                tv.setLineSpacing(
                    (style.lineSpacingAddDp ?: 0f) * tv.resources.displayMetrics.density,
                    (style.lineSpacingMult ?: 1f).coerceAtLeast(0.1f)
                )
            }
            style.gravity?.let { g ->
                tv.gravity = when (g.lowercase()) {
                    "center" -> Gravity.CENTER
                    "right" -> Gravity.END
                    else -> Gravity.START
                }
            }
            style.maxLines?.let { tv.maxLines = it.coerceAtLeast(1) }
            style.ellipsize?.let { e ->
                tv.ellipsize = when (e.lowercase()) {
                    "start" -> TextUtils.TruncateAt.START
                    "middle" -> TextUtils.TruncateAt.MIDDLE
                    "marquee" -> TextUtils.TruncateAt.MARQUEE
                    "end" -> TextUtils.TruncateAt.END
                    else -> null
                }
            }
            style.skewXDeg?.let { deg ->
                tv.paint.textSkewX = -kotlin.math.tan(Math.toRadians(deg.toDouble())).toFloat()
            }
        } catch (_: Throwable) {}
    }
}
