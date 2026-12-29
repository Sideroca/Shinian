package com.sideroca.shinian.ui

import android.content.Context
import android.graphics.Typeface
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.widget.TextView
import com.sideroca.shinian.core.ui.UiTextStyle

/** PageSpec 文字样式 Android 适配：纯 UiTextStyle 数据映射到 TextView 原生属性。 */
object UiPageSpecTextStyleApplier {
    fun apply(ctx: Context, tv: TextView, style: UiTextStyle?) {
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
                    (style.lineSpacingAddDp ?: 0f) * ctx.resources.displayMetrics.density,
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
                // Android Paint.textSkewX 负值向右倾斜（斜体方向）
                tv.paint.textSkewX = -kotlin.math.tan(Math.toRadians(deg.toDouble())).toFloat()
            }
        } catch (_: Throwable) {
        }
    }
}
