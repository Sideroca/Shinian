package com.sideroca.shinian.core.ui

/**
 * 渲染后端只认语义 token，不直接依赖任何 App 的 Themes / R.attr。
 * 前 7 个是渲染器当前用到的快捷色；完整 11 语义槽 + 形状/质感来自夕汀 64 套配色。
 */
data class UiThemeTokens(
    val ink: Int = 0xFF222222.toInt(),
    val sub: Int = 0xFF777777.toInt(),
    val accent: Int = 0xFF4D6BFE.toInt(),
    val line: Int = 0xFFCCCCCC.toInt(),
    val danger: Int = 0xFFB33A3A.toInt(),
    val surface: Int = 0xFFFFFFFF.toInt(),
    val card: Int = 0xFFF4F4F4.toInt(),
    val panelBg: Int = 0xFFF4F4F4.toInt(),
    val panelText: Int = 0xFF222222.toInt(),
    val panelSub: Int = 0xFF777777.toInt(),
    val barBg: Int = 0xFFF0C239.toInt(),
    val barText: Int = 0xFF1F2329.toInt(),
    val cardStroke: Int = 0xFFCCCCCC.toInt(),
    val cardRadius: Float = 12f,
    val btnRadius: Float = 12f,
    val elev: Float = 0f,
    val solidBtn: Boolean = true,
    val paletteId: String = ""
) {
    companion object {
        fun fromPalette(p: UiPalette, dangerColor: Int? = null): UiThemeTokens = UiThemeTokens(
            ink = p.color("text", 0xFF222222.toInt()),
            sub = p.color("subText", 0xFF777777.toInt()),
            accent = p.color("accent", 0xFF4D6BFE.toInt()),
            line = p.color("cardStroke", 0xFFCCCCCC.toInt()),
            danger = dangerColor ?: p.color("accent", 0xFFB33A3A.toInt()),
            surface = p.color("bg", 0xFFFFFFFF.toInt()),
            card = p.color("card", 0xFFF4F4F4.toInt()),
            panelBg = p.color("panelBg", p.color("card", 0xFFF4F4F4.toInt())),
            panelText = p.color("panelText", p.color("text", 0xFF222222.toInt())),
            panelSub = p.color("panelSub", p.color("subText", 0xFF777777.toInt())),
            barBg = p.color("barBg", 0xFFF0C239.toInt()),
            barText = p.color("barText", 0xFF1F2329.toInt()),
            cardStroke = p.color("cardStroke", 0xFFCCCCCC.toInt()),
            cardRadius = p.shape("cardRadius", 12f),
            btnRadius = p.shape("btnRadius", 12f),
            elev = p.shape("elev", 0f),
            solidBtn = p.effect("solidBtn", true),
            paletteId = p.id
        )
    }
}
