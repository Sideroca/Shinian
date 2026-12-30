package com.sideroca.shinian.core.model

/**
 * 新输入文字的持久化默认样式状态机：
 * - null 字段 = 不覆盖（继承光标处/原样式）；
 * - 非 null 字段 = 明确覆盖（字号/透明度沿用；新增 B/I/引用缩进/段距/删除线/阴影/下划线及下划线样式）。
 * underlineColor 约定：null=不覆盖；-1=强制跟随文字颜色；其它=具体颜色。
 */
data class TextDefaults(
    val fontScale: Float? = null,
    val alpha: Int? = null,
    val bold: Float? = null,
    val italicSkew: Float? = null,
    val underline: Boolean? = null,
    val underlineColor: Int? = null,
    val underlineOffsetEm: Float? = null,
    val underlineWidthEm: Float? = null,
    val strike: Boolean? = null,
    val shadow: Boolean? = null,
    val quoteIndent: Float? = null,
    val paragraphGapPx: Float? = null,
    val color: Int? = null
) {
    val isActive: Boolean
        get() = fontScale != null || alpha != null || bold != null || italicSkew != null ||
            underline != null || underlineColor != null || underlineOffsetEm != null ||
            underlineWidthEm != null || strike != null || shadow != null ||
            quoteIndent != null || paragraphGapPx != null || color != null

    private fun Float?.finite(): Float? = this?.takeIf { it.isFinite() }

    fun applyTo(st: TextStyle): TextStyle = st.copy(
        fontScale = fontScale.finite()?.coerceIn(0.5f, 3f) ?: st.fontScale,
        alpha = alpha?.coerceIn(0, 255) ?: st.alpha,
        bold = bold.finite()?.coerceIn(0f, 1.8f) ?: st.bold,
        italicSkew = italicSkew.finite()?.coerceIn(0f, 0.8f) ?: st.italicSkew,
        underline = underline ?: st.underline,
        underlineColor = if (underline == false) null else when {
            underlineColor == null -> st.underlineColor
            underlineColor == -1 -> null
            else -> underlineColor
        },
        underlineOffsetEm = if (underline == false) null else underlineOffsetEm.finite()?.coerceIn(0f, 0.8f) ?: st.underlineOffsetEm,
        underlineWidthEm = if (underline == false) null else underlineWidthEm.finite()?.coerceIn(0.01f, 0.3f) ?: st.underlineWidthEm,
        strike = strike ?: st.strike,
        shadow = shadow ?: st.shadow,
        quoteIndent = quoteIndent.finite()?.coerceIn(0f, 200f) ?: st.quoteIndent,
        paragraphGapPx = paragraphGapPx.finite()?.coerceIn(-60f, 120f) ?: st.paragraphGapPx,
        color = color ?: st.color
    )
}
