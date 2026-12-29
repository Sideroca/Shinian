package com.sideroca.shinian.core.layout

/**
 * 标点的纯数据规则（不依赖 Android / ICU，跨厂商一致）：
 * 闭合标点（句号/逗号/顿号/分号/冒号/问号/感叹号/省略号/破折号/闭括号/闭引号等）
 * 默认不允许落在行首；允许时把它们挂到上一行末尾（破格，原文 offset 不变）。
 */
object PunctuationRules {
    private val CLOSING: Set<Int> = setOf(
        '。'.code, '，'.code, '、'.code, '；'.code, '：'.code, '？'.code, '！'.code,
        '…'.code, '—'.code, '·'.code,
        '）'.code, '】'.code, '》'.code, '」'.code, '』'.code, '〕'.code, '〗'.code,
        '”'.code, '’'.code,
        ')'.code, ']'.code, '}'.code, '"'.code, '\''.code,
        '.'.code, ','.code, ';'.code, ':'.code, '!'.code, '?'.code
    )

    /** 是否是应避免落在行首、可回挂的闭合标点。 */
    fun isClosingPunctuation(codePoint: Int): Boolean = codePoint in CLOSING

    /** 当前版本里，闭合标点都允许悬挂；以后可按字符细分。 */
    fun isHangable(codePoint: Int): Boolean = isClosingPunctuation(codePoint)
}
