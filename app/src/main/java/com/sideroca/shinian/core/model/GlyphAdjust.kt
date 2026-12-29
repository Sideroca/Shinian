package com.sideroca.shinian.core.model

/**
 * 单个/批量字形的视觉微调（单位 em，随字号缩放，不存屏幕像素）：
 * - spaceBeforeEm / spaceAfterEm：字前/字后额外视觉间距，只挪视觉位置，不参与换行判定（换行只看字号/字形原始宽度）；
 * - offsetXEm / offsetYEm：整字左/右、上/下偏移，只改绘制与命中盒，不改行高/换行。
 *
 * 只通过 TextStyle.glyphAdjust 存在 span 上，随文字增删平移、进撤销、进 ArticleCodec v2。
 */
data class GlyphAdjust(
    val spaceBeforeEm: Float = 0f,
    val spaceAfterEm: Float = 0f,
    val offsetXEm: Float = 0f,
    val offsetYEm: Float = 0f
) {
    val isDefault: Boolean
        get() = spaceBeforeEm == 0f && spaceAfterEm == 0f && offsetXEm == 0f && offsetYEm == 0f

    fun normalized(): GlyphAdjust? = if (isDefault) null else this
}
