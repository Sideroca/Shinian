package com.sideroca.shinian.core.model

/**
 * 新输入文字的“默认状态机”（持久化在设置里，由 EditorSession 插入文字时叠加）。
 * null = 不覆盖该字段（仍可继承光标处的样式）；非 null = 新输入文字一律按这个值。
 */
data class TextDefaults(
    val fontScale: Float? = null,
    val alpha: Int? = null
) {
    fun applyTo(st: TextStyle): TextStyle = st.copy(
        fontScale = fontScale?.coerceIn(0.5f, 3f) ?: st.fontScale,
        alpha = alpha?.coerceIn(0, 255) ?: st.alpha
    )
}
