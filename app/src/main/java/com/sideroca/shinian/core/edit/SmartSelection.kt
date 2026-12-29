package com.sideroca.shinian.core.edit

/**
 * 设备端分词器接口（Android 用 ICU 词典；纯 JVM 测试可传假实现）。
 * 返回 offset 所在词的 [start,end)；找不到返回 null。
 */
fun interface WordSegmenter {
    fun wordAt(text: String, offset: Int): Pair<Int, Int>?
}

/**
 * 长按智能选区（纯 JVM）：
 * 优先级：URL / 邮箱 / 手机号 > 分词器给出的词 > 旧 WordSelection 回退。
 * 另提供句/段范围与“词→句→段→全块”的逐级扩选。
 */
object SmartSelection {
    data class Selection(val start: Int, val end: Int, val kind: String)

    private val emailRegex = Regex("""[A-Za-z0-9._%+\-]+@[A-Za-z0-9.\-]+\.[A-Za-z]{2,}""")
    private val urlRegex = Regex("""(?i)(?:https?://|www\.)[^\s<>"'，。；：！？、）】》]+""")
    private val bareDomainRegex = Regex(
        """(?i)(?:[A-Za-z0-9](?:[A-Za-z0-9\-]{0,61}[A-Za-z0-9])?\.)+""" +
            """(?:com|cn|net|org|io|app|dev|me|cc|tv|edu|gov|xyz|top|info|biz|site|online|ai|co|jp|hk|tw|uk|us|de|fr|ru|in)""" +
            """(?::\d+)?(?:/[^\s<>"'，。；：！？、）】》]+)?"""
    )
    private val phoneRegex = Regex("""(?<!\d)(?:\+?86[-\s]?)?1[3-9]\d{9}(?!\d)""")
    private const val TRAILING_PUNCT = ".,;:!?)]}，。；：！？）】》…"
    private const val CLOSERS = "”’」』）】》\"'"

    /** 长按位置 → 选中范围。offset 允许等于文本长度（取最后一个字符所在位置）。 */
    fun rangeAt(text: String, offset: Int, wordSegmenter: WordSegmenter? = null): Selection? {
        if (text.isEmpty()) return Selection(0, 0, "word")
        val at = offset.coerceIn(0, text.length)
        val probe = if (at >= text.length) text.length - 1 else at

        matchEntity(text, probe)?.let { return it }

        if (wordSegmenter != null) {
            val w = try { wordSegmenter.wordAt(text, probe) } catch (_: Throwable) { null }
            if (w != null && w.second > w.first && w.first >= 0 && w.second <= text.length) {
                return Selection(w.first, w.second, "word")
            }
        }
        // 回退旧逻辑：英文/数字连续串按词，CJK/标点单字。
        val block = com.sideroca.shinian.core.model.TextBlock(
            com.sideroca.shinian.core.model.BlockId("__smart_select_probe"), text
        )
        val (s, e) = WordSelection.rangeAt(block, probe)
        return Selection(s, e, "word")
    }

    private fun matchEntity(text: String, offset: Int): Selection? {
        val candidates = ArrayList<Selection>()

        fun addMatches(regex: Regex, kind: String, trim: Boolean) {
            for (m in regex.findAll(text)) {
                var s = m.range.first
                var e = m.range.last + 1
                if (trim) {
                    while (e > s && text[e - 1] in TRAILING_PUNCT) e--
                }
                if (s < e && offset >= s && offset < e) {
                    candidates.add(Selection(s, e, kind))
                }
            }
        }
        addMatches(emailRegex, "email", true)
        addMatches(urlRegex, "url", true)
        addMatches(bareDomainRegex, "url", true)
        addMatches(phoneRegex, "phone", false)
        return candidates.maxByOrNull { it.end - it.start }
    }

    /** 句子范围：中英终止符（。！？!?……；换行）为界，吞入收尾引号/括号。 */
    fun sentenceRange(text: String, offset: Int): Pair<Int, Int> {
        if (text.isEmpty()) return 0 to 0
        val at = offset.coerceIn(0, text.length - 1)
        var s = at
        while (s > 0) {
            val c = text[s - 1]
            if (c == '\n' || c == '。' || c == '！' || c == '？' || c == '!' || c == '?' || c == '…') break
            s--
        }
        while (s < text.length && text[s].isWhitespace() && text[s] != '\n') s++
        var e = at.coerceAtLeast(s)
        while (e < text.length) {
            val c = text[e]
            if (c == '\n') break
            e++
            if (c == '。' || c == '！' || c == '？' || c == '!' || c == '?') break
            if (c == '…') {
                while (e < text.length && text[e] == '…') e++
                break
            }
            if (c == '.' && (e >= text.length || text[e].isWhitespace())) break
        }
        while (e < text.length && text[e] in CLOSERS) e++
        if (e <= s) e = (at + 1).coerceAtMost(text.length)
        return s to e
    }

    /** 段落范围：以换行（Enter 段落）为界；不含换行本身。 */
    fun paragraphRange(text: String, offset: Int): Pair<Int, Int> {
        if (text.isEmpty()) return 0 to 0
        val at = offset.coerceIn(0, text.length - 1)
        var s = at
        while (s > 0 && text[s - 1] != '\n') s--
        var e = at
        while (e < text.length && text[e] != '\n') e++
        return s to e
    }

    /**
     * 逐级扩选：当前选区 → 所在句 → 所在段 → 整个文字块。
     * 返回严格大于当前选区的范围；已经最大则返回 null。
     */
    fun expand(text: String, start: Int, end: Int, wordSegmenter: WordSegmenter? = null): Pair<Int, Int>? {
        if (text.isEmpty()) return null
        val s = start.coerceIn(0, text.length)
        val e = end.coerceIn(s, text.length)
        val sentence = sentenceRange(text, if (s < text.length) s else (text.length - 1))
        if (sentence.first < s || sentence.second > e) return sentence
        val para = paragraphRange(text, if (s < text.length) s else (text.length - 1))
        if (para.first < s || para.second > e) return para
        if (s > 0 || e < text.length) return 0 to text.length
        return null
    }
}
