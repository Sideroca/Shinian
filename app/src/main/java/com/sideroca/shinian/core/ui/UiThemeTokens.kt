package com.sideroca.shinian.core.ui

/**
 * 渲染后端只认这几个语义色 token，不直接依赖拾念的 Themes / R.attr。
 * 宿主用适配器把自己的主题映射成 UiThemeTokens；别的软件复用 UI 引擎时只需提供自己的 token。
 */
data class UiThemeTokens(
    val ink: Int = 0xFF222222.toInt(),
    val sub: Int = 0xFF777777.toInt(),
    val accent: Int = 0xFF4D6BFE.toInt(),
    val line: Int = 0xFFCCCCCC.toInt(),
    val danger: Int = 0xFFB33A3A.toInt(),
    val surface: Int = 0xFFFFFFFF.toInt(),
    val card: Int = 0xFFF4F4F4.toInt()
)
