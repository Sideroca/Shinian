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
    val offsetYEm: Float = 0f,
    /** 手动指定：该字若是行首闭合标点，允许回挂到上一行末尾（true=强制；false=跟随全局状态）。 */
    val hangToPrevLine: Boolean = false,
    /** 立体朝向：绕字中心水平轴俯仰（度）；正=字面朝用户/屏幕外，负=朝屏幕内。带透视。 */
    val pitchDeg: Float = 0f,
    /** 左右旋转：绕字中心在屏幕平面内旋转（度，正=顺时针）。 */
    val rotationDeg: Float = 0f
) {
    val isDefault: Boolean
        get() = spaceBeforeEm == 0f && spaceAfterEm == 0f && offsetXEm == 0f &&
            offsetYEm == 0f && !hangToPrevLine && pitchDeg == 0f && rotationDeg == 0f

    fun normalized(): GlyphAdjust? = if (isDefault) null else this
}
