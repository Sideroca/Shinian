package com.sideroca.shinian.core.edit

/** 括号/引号自动配对规则（纯数据，跨输入法一致）。 */
object AutoPairRules {
    private val OPEN_TO_CLOSE: Map<Char, Char> = mapOf(
        '(' to ')', '（' to '）',
        '[' to ']', '［' to '］', '【' to '】', '〔' to '〕', '〖' to '〗',
        '{' to '}', '｛' to '｝',
        '《' to '》', '〈' to '〉', '「' to '」', '『' to '』',
        '“' to '”', '‘' to '’',
        '"' to '"', '\'' to '\'', '`' to '`',
        '<' to '>'
    )

    private val CLOSERS: Set<Char> = OPEN_TO_CLOSE.values.toSet()

    fun closingFor(open: Char): Char? = OPEN_TO_CLOSE[open]
    fun isClosing(ch: Char): Boolean = ch in CLOSERS
    fun isPair(open: Char, close: Char): Boolean = OPEN_TO_CLOSE[open] == close
}
