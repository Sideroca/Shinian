package com.sideroca.shinian

/**
 * 「清理」用的纯规则层：只做字符串/正则替换，不碰 EditText、不碰 span。
 *
 * 这样：
 *  · 预览和真正执行可以用同一套规则；
 *  · 单元测试可以直接喂字符串，不需要真机；
 *  · 以后加新的 AI 客户端习惯（Gemini 的 >、Markdown、特殊空格）只改这里。
 */
data class CleanTextRule(val regex: Regex, val replacement: String)

object Cleanup {

    /** Gemini 诗歌：每行左边会带一个 `>`（客户端里看不见，复制出来才出现） */
    fun geminiQuote(): CleanTextRule =
        // 允许 >> / > > 这种嵌套引用块，一次清干净
        CleanTextRule(Regex("(?m)^[ \\t]*(?:>[ \\t]?)+"), "")

    /** 不换行空格 / 窄空格 / 全角空格等 → 普通空格 */
    fun specialSpaces(): CleanTextRule =
        CleanTextRule(Regex("[\\u00A0\\u2007\\u2009\\u200A\\u202F\\u205F\\u3000]"), " ")

    /** 所有零宽 / 不可见格式字符（\p{Cf}：200B-200F、2060-206F、FEFF、软连字符等）+ 组合字形连接符 → 删掉 */
    fun zeroWidth(): CleanTextRule =
        CleanTextRule(Regex("[\\p{Cf}\\u034F\\u180E]"), "")

    /** 每行行尾的空格/制表符 → 删掉 */
    fun trailingSpaces(): CleanTextRule =
        CleanTextRule(Regex("(?m)[ \\t]+$"), "")

    /** 连续两个以上的空格/制表符 → 一个空格（不碰换行） */
    fun doubleSpaces(): CleanTextRule =
        CleanTextRule(Regex("[ \\t]{2,}"), " ")

    /** 常见 Markdown 强调/代码/标题标记 */
    fun markdown(): List<CleanTextRule> = listOf(
        CleanTextRule(Regex("\\*\\*|__|~~"), ""),          // **粗** __粗__ ~~删~~
        CleanTextRule(Regex("`{1,3}"), ""),                // `code` / ```code```
        CleanTextRule(Regex("(?m)^#{1,6}[ \\t]+"), ""),   // # 标题
        geminiQuote()
    )

    /** 行首列表符号（- / * / +）。单独放，避免误伤正文里的负号 */
    fun listBullets(): CleanTextRule =
        CleanTextRule(Regex("(?m)^[ \\t]*[-*+][ \\t]+"), "")

    /** AI 粘贴一键清理：Gemini 的 >、特殊空格、零宽、行尾空格、连续空格 */
    fun aiPaste(): List<CleanTextRule> = listOf(
        geminiQuote(),
        specialSpaces(),
        zeroWidth(),
        trailingSpaces(),
        doubleSpaces()
    )

    fun spacesOnly(): List<CleanTextRule> = listOf(
        specialSpaces(),
        zeroWidth(),
        trailingSpaces(),
        doubleSpaces()
    )

    /** 只整理半角空格：去每行行尾空格 + 连续空格压成一个（不删正文里的单个正常空格） */
    fun tidySpaces(): List<CleanTextRule> = listOf(
        trailingSpaces(),
        doubleSpaces()
    )

    /** 按顺序把规则应用到一段纯文本（预览用） */
    fun applyToString(text: String, rules: List<CleanTextRule>): String {
        var s = text
        for (r in rules) {
            s = r.regex.replace(s, Regex.escapeReplacement(r.replacement))
        }
        return s
    }

    /** 按顺序数一共会改多少处（真正执行时也是逐条规则顺序执行） */
    fun count(text: String, rules: List<CleanTextRule>): Int {
        var s = text
        var n = 0
        for (r in rules) {
            n += r.regex.findAll(s).count()
            s = r.regex.replace(s, Regex.escapeReplacement(r.replacement))
        }
        return n
    }

    /** 自定义查找/替换；replacement 为空 = 删除 */
    fun custom(find: String, replacement: String, useRegex: Boolean): CleanTextRule? {
        if (find.isEmpty()) return null
        val re = try {
            if (useRegex) Regex(find) else Regex(Regex.escape(find))
        } catch (e: Exception) {
            return null
        }
        return CleanTextRule(re, replacement)
    }
}
