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
 * 另提供句/段范围与“词→自然段→全块”的逐级扩选。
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

    /** 长按选区默认长度上限（UTF-16）；超过或跨多个视觉行就退化到当前视觉行内的一段。 */
    const val DEFAULT_LONG_PRESS_MAX_CHARS = 40

    private const val CJK_SURNAMES =
        "王李张刘陈杨黄赵吴周徐孙马朱胡郭何高林罗郑梁谢宋唐许韩冯邓曹彭曾肖田董袁潘于蒋蔡余杜叶程苏魏吕丁任沈姚卢姜崔钟谭陆汪范金石廖贾夏韦付方白邹孟熊秦邱江尹薛闫段雷侯龙史陶黎贺顾毛郝龚邵万钱严覃武戴莫孔向汤"
    private val compoundSurnames = listOf(
        "欧阳", "上官", "司马", "诸葛", "东方", "皇甫", "尉迟", "公孙", "慕容", "令狐",
        "宇文", "长孙", "司徒", "司空", "夏侯", "端木", "轩辕"
    )
    private val nameContextBefore = listOf(
        "叫", "名叫", "叫做", "称为", "是", "和", "与", "跟", "找", "问", "请", "给", "对", "向",
        "看见", "遇到", "认识", "提到", "感谢", "拜见", "由", "让", "把", "被", "像", "比"
    )
    private val nameTitleAfter = listOf(
        "先生", "女士", "小姐", "老师", "同学", "医生", "教授", "博士", "经理", "主任", "部长",
        "总统", "市长", "省长", "记者", "作者", "作家", "叔叔", "阿姨", "爷爷", "奶奶",
        "哥", "姐", "总"
    )
    private val nameVerbAfter = listOf("说", "道", "在", "的", "和", "与", "等")
    private val englishNameRegex = Regex("""\b[A-Z][a-z]+(?:\s+[A-Z][a-z]+)+\b""")

    /** 长按位置 → 选中范围。offset 允许等于文本长度（取最后一个字符所在位置）。 */
    fun rangeAt(text: String, offset: Int, wordSegmenter: WordSegmenter? = null): Selection? {
        if (text.isEmpty()) return Selection(0, 0, "word")
        val at = offset.coerceIn(0, text.length)
        val probe = if (at >= text.length) text.length - 1 else at

        matchEntity(text, probe)?.let { return it }
        matchPerson(text, probe)?.let { return it }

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

    /**
     * 长按位置 → 当前视觉行内、不超过 maxChars 的选中范围：
     * 分词/URL 结果若跨多行或超长（如无空格长 URL），只保留当前视觉行内、手指附近的一段，
     * 用户仍可拖选区手柄继续扩展。
     */
    fun rangeAtInLine(
        text: String,
        offset: Int,
        lineStart: Int,
        lineEnd: Int,
        wordSegmenter: WordSegmenter? = null,
        maxChars: Int = DEFAULT_LONG_PRESS_MAX_CHARS
    ): Selection? {
        val base = rangeAt(text, offset, wordSegmenter) ?: return null
        return clampToLine(text, base, offset, lineStart, lineEnd, wordSegmenter, maxChars)
    }

    /**
     * 把任意 SmartSelection 结果限制在 [lineStart,lineEnd) 视觉行内且长度不超过 maxChars。
     * 不跨行且不超长时原样返回（保持实体类型）；退化时优先取手指附近的分词，再退化为窗口。
     */
    fun clampToLine(
        text: String,
        selection: Selection,
        offset: Int,
        lineStart: Int,
        lineEnd: Int,
        wordSegmenter: WordSegmenter? = null,
        maxChars: Int = DEFAULT_LONG_PRESS_MAX_CHARS
    ): Selection {
        if (text.isEmpty()) return Selection(0, 0, selection.kind)
        val limit = maxChars.coerceAtLeast(1)
        val ls = lineStart.coerceIn(0, text.length)
        val le = lineEnd.coerceIn(ls, text.length)
        val at = offset.coerceIn(ls, le)
        val crosses = selection.start < ls || selection.end > le
        val tooLong = selection.end - selection.start > limit
        if (!crosses && !tooLong) return selection
        var s = maxOf(selection.start, ls)
        var e = minOf(selection.end, le)
        if (e <= s) {
            val w = wordNear(text, at, ls, le, wordSegmenter)
            if (w != null) {
                s = w.first; e = w.second
            } else if (le > ls) {
                s = at.coerceIn(ls, le - 1)
                e = minOf(le, s + 1)
            } else {
                return Selection(ls, ls, selection.kind)
            }
        }
        if (e - s > limit) {
            val w = wordNear(text, at, ls, le, wordSegmenter)
            if (w != null && w.second - w.first in 1..limit) {
                s = w.first; e = w.second
            } else {
                val maxStart = (e - limit).coerceAtLeast(s)
                s = (at - limit / 2).coerceIn(s, maxStart)
                e = minOf(e, s + limit)
            }
        }
        if (e <= s) return Selection(ls, ls, selection.kind)
        return Selection(s, e, selection.kind)
    }

    private fun wordNear(
        text: String,
        offset: Int,
        lineStart: Int,
        lineEnd: Int,
        wordSegmenter: WordSegmenter?
    ): Pair<Int, Int>? {
        if (lineEnd <= lineStart) return null
        val probe = (if (offset >= lineEnd) lineEnd - 1 else offset).coerceIn(lineStart, lineEnd - 1)
        if (wordSegmenter != null) {
            val w = try { wordSegmenter.wordAt(text, probe) } catch (_: Throwable) { null }
            if (w != null && w.second > w.first) {
                val s = maxOf(w.first, lineStart)
                val e = minOf(w.second, lineEnd)
                if (e > s) return s to e
            }
        }
        val block = com.sideroca.shinian.core.model.TextBlock(
            com.sideroca.shinian.core.model.BlockId("__smart_select_line_probe"), text
        )
        val (rs, re) = WordSelection.rangeAt(block, probe)
        val s = maxOf(rs, lineStart)
        val e = minOf(re, lineEnd)
        return if (e > s) s to e else null
    }

    /** 整段文本是否为 URL / 邮箱（供选区操作条显示“打开链接/发邮件”）。 */
    fun linkKind(text: String): String? {
        val t = text.trim().trimEnd(*TRAILING_PUNCT.toCharArray()).trim()
        if (t.isEmpty() || t.any { it.isWhitespace() }) return null
        if (emailRegex.matches(t)) return "email"
        if (urlRegex.matches(t) || bareDomainRegex.matches(t)) return "url"
        return null
    }

    /** 给裸域名补 https://。 */
    fun normalizeUrl(text: String): String {
        val t = text.trim().trimEnd(*TRAILING_PUNCT.toCharArray())
        return if (t.startsWith("http://", true) || t.startsWith("https://", true)) t else "https://$t"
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

    /**
     * 人名规则（保守启发式，避免把普通词当人名）：
     * - 英文：两个及以上首字母大写单词；
     * - 中文：常见单姓/复姓 + 1~2 字名，且后接称谓/动词或前有“叫/是/和…”等上下文。
     */
    private fun matchPerson(text: String, offset: Int): Selection? {
        for (m in englishNameRegex.findAll(text)) {
            if (offset >= m.range.first && offset < m.range.last + 1) {
                return Selection(m.range.first, m.range.last + 1, "person")
            }
        }
        val at = offset.coerceIn(0, text.length - 1)
        if (!isHan(text[at])) return null
        var runStart = at
        while (runStart > 0 && isHan(text[runStart - 1])) runStart--
        var runEnd = at + 1
        while (runEnd < text.length && isHan(text[runEnd])) runEnd++

        data class Cand(val start: Int, val end: Int, val score: Int)
        val cands = ArrayList<Cand>()
        fun consider(start: Int, end: Int) {
            if (end > runEnd || end <= start) return
            if (at < start || at >= end) return
            var score = 0
            val after = text.substring(end, (end + 4).coerceAtMost(text.length))
            if (nameTitleAfter.any { after.startsWith(it) }) score = 3
            if (score == 0 && end - start <= 2 && nameVerbAfter.any { after.startsWith(it) }) score = 3
            if (score == 0) {
                val before = text.substring((start - 4).coerceAtLeast(0), start)
                if (nameContextBefore.any { before.endsWith(it) }) score = 2
            }
            if (score > 0) cands.add(Cand(start, end, score))
        }
        for (start in runStart until runEnd) {
            val rest = text.substring(start, runEnd)
            val comp = compoundSurnames.firstOrNull { rest.startsWith(it) }
            if (comp != null) {
                consider(start, start + comp.length + 1)
                consider(start, start + comp.length + 2)
            }
            if (CJK_SURNAMES.indexOf(text[start]) >= 0) {
                consider(start, start + 2)
                consider(start, start + 3)
            }
        }
        val best = cands.maxWithOrNull(compareBy<Cand>({ it.score }, { it.end - it.start })) ?: return null
        return Selection(best.start, best.end, "person")
    }

    private fun isHan(c: Char): Boolean =
        Character.UnicodeScript.of(c.code) == Character.UnicodeScript.HAN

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
     * 逐级扩选：当前选区 → 所在自然段（按换行分界）→ 整个文字块。
     * 第一次点“扩选”直接把词扩到整个自然段，避免“只挪一点”的观感。
     * 返回严格大于当前选区的范围；已经最大则返回 null。
     */
    fun expand(text: String, start: Int, end: Int, wordSegmenter: WordSegmenter? = null): Pair<Int, Int>? {
        if (text.isEmpty()) return null
        val s = start.coerceIn(0, text.length)
        val e = end.coerceIn(s, text.length)
        val at = if (s < text.length) s else (text.length - 1)
        val para = paragraphRange(text, at)
        if (para.first < s || para.second > e) return para
        if (s > 0 || e < text.length) return 0 to text.length
        return null
    }
}
