package com.sideroca.shinian.core.model

/**
 * 文字装饰（删除线 / 阴影）的纯 JVM 几何与颜色计算，供 EditorPageRenderer 映射 Settings。
 * 单位约定：输入 dp / 百分比 / ARGB，输出 px / ARGB。
 */
object TextDecorationMath {
    /** 删除线粗细：Settings.strikeWidthDp（0.5..4dp）→ px，至少 1px 避免高分屏看不见。 */
    fun strikeWidthPx(widthDp: Float, density: Float): Float =
        (widthDp.coerceIn(0.5f, 4f) * density).coerceAtLeast(1f)

    /**
     * 删除线基线位置：
     * 中线按旧实现取 glyphBase - textSize * 0.30；posPct 为相对字号百分比（-30..30），正数下移、负数上移。
     */
    fun strikeY(glyphBase: Float, textSize: Float, posPct: Int): Float =
        glyphBase - textSize * 0.30f + textSize * (posPct.coerceIn(-30, 30) / 100f)

    /** 删除线颜色：overrideColor == 0 表示跟随文字颜色。 */
    fun strikeColor(textColor: Int, overrideColor: Int): Int =
        if (overrideColor == 0) textColor else overrideColor

    /** 阴影颜色：阴影色 + 0..100 浓度百分比 → 实际绘制 ARGB。 */
    fun shadowLayerColor(baseColor: Int, alphaPct: Int): Int {
        val pct = alphaPct.coerceIn(0, 100)
        val alpha = (pct * 255 / 100).coerceIn(0, 255)
        return (baseColor and 0x00FFFFFF) or (alpha shl 24)
    }

    /** 阴影偏移/模糊半径：dp → px。 */
    fun shadowPx(dp: Float, density: Float): Float = dp * density
}
