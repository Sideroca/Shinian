package com.sideroca.shinian.core.edit

import com.sideroca.shinian.core.model.TextBlock

/** 长按选词范围：英文/数字连续串按词，CJK/标点按单字，空块返回 0..0。 */
object WordSelection {
    fun rangeAt(block: TextBlock, offset: Int): Pair<Int, Int> {
        val raw = block.text
        if (raw.isEmpty()) return 0 to 0
        val len = raw.length
        val clamped = offset.coerceIn(0, len)
        val at = if (clamped == len) len - 1 else clamped
        val cp = Character.codePointAt(raw, at)
        val cpStart = at
        val cpEnd = at + Character.charCount(cp)
        if (isCjk(cp)) return cpStart to cpEnd
        if (!isWordChar(cp)) {
            // 空白按单字符；其它标点单字
            return cpStart to cpEnd
        }
        var s = cpStart
        while (s > 0) {
            val prev = raw.offsetByCodePoints(s, -1)
            val c = Character.codePointAt(raw, prev)
            if (!isWordChar(c) || isCjk(c)) break
            s = prev
        }
        var e = cpEnd
        while (e < len) {
            val c = Character.codePointAt(raw, e)
            if (!isWordChar(c) || isCjk(c)) break
            e += Character.charCount(c)
        }
        return s to e
    }

    private fun isWordChar(cp: Int): Boolean = Character.isLetterOrDigit(cp) || cp == '_'.code

    private fun isCjk(cp: Int): Boolean {
        val b = Character.UnicodeBlock.of(cp)
        return b == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS ||
            b == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_A ||
            b == Character.UnicodeBlock.CJK_COMPATIBILITY_IDEOGRAPHS ||
            b == Character.UnicodeBlock.HIRAGANA ||
            b == Character.UnicodeBlock.KATAKANA ||
            b == Character.UnicodeBlock.HANGUL_SYLLABLES
    }
}
