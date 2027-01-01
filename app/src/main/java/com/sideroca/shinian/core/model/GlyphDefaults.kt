package com.sideroca.shinian.core.model

/**
 * 默认字符间距按“字符类别”独立保存：
 * 大写字母 / 小写字母 / 汉字 / 数字 / 中文标点 / 英文标点 / 空白 / 其他。
 * 只影响视觉位置（与单实例 GlyphAdjust 同一套绘制/命中逻辑），不参与换行判定。
 */
enum class GlyphCategory(val key: String, val label: String) {
    UPPER("upper", "大写字母"),
    LOWER("lower", "小写字母"),
    HAN("han", "汉字"),
    DIGIT("digit", "数字"),
    CJK_PUNCT("cjk_punct", "中文标点"),
    LATIN_PUNCT("latin_punct", "英文标点"),
    SPACE("space", "空白"),
    OTHER("other", "其他");

    companion object {
        fun of(codePoint: Int): GlyphCategory {
            if (Character.isWhitespace(codePoint) || Character.isSpaceChar(codePoint)) return SPACE
            if (Character.isUpperCase(codePoint)) return UPPER
            if (Character.isLowerCase(codePoint)) return LOWER
            if (Character.isDigit(codePoint)) return DIGIT
            // 汉字（CJK 统一表意文字及扩展区）
            if (isHan(codePoint)) return HAN
            if (isCjkPunctuation(codePoint)) return CJK_PUNCT
            if (isLatinPunctuation(codePoint)) return LATIN_PUNCT
            return OTHER
        }

        fun fromKey(key: String): GlyphCategory? = values().firstOrNull { it.key == key }

        private fun isHan(cp: Int): Boolean {
            if (cp in 0x4E00..0x9FFF) return true
            if (cp in 0x3400..0x4DBF) return true
            if (cp in 0xF900..0xFAFF) return true
            if (cp in 0x20000..0x2FA1F) return true
            if (cp in 0x30000..0x323AF) return true
            return try {
                Character.UnicodeScript.of(cp) == Character.UnicodeScript.HAN
            } catch (_: Throwable) {
                false
            }
        }

        private fun isCjkPunctuation(cp: Int): Boolean =
            cp in 0x3000..0x303F || cp in 0xFF00..0xFF65 || cp in 0xFE30..0xFE4F

        private fun isLatinPunctuation(cp: Int): Boolean =
            cp in 0x21..0x2F || cp in 0x3A..0x40 || cp in 0x5B..0x60 || cp in 0x7B..0x7E
    }
}

/**
 * 默认字形微调；没有配置的返回 null（等于 0）。
 * 优先级：byCodePoint（用户手动添加的某个字） > byCategory（字符类别默认）。
 */
data class GlyphDefaults(
    val byCategory: Map<GlyphCategory, GlyphAdjust> = emptyMap(),
    val byCodePoint: Map<Int, GlyphAdjust> = emptyMap()
) {
    fun forCodePoint(codePoint: Int): GlyphAdjust? {
        byCodePoint[codePoint]?.takeIf { !it.isDefault }?.let { return it }
        byCategory[GlyphCategory.of(codePoint)]?.takeIf { !it.isDefault }?.let { return it }
        // 内置默认规则：冒号（中/英文）左右默认间距调大；用户显式配置优先保留。
        return when (codePoint) {
            '：'.code, ':'.code -> DEFAULT_COLON_ADJUST
            else -> null
        }
    }

    fun forCategory(cat: GlyphCategory): GlyphAdjust? = byCategory[cat]?.takeIf { !it.isDefault }

    fun with(cat: GlyphCategory, adjust: GlyphAdjust?): GlyphDefaults {
        val m = LinkedHashMap(byCategory)
        if (adjust == null || adjust.isDefault) m.remove(cat) else m[cat] = adjust
        return GlyphDefaults(m, byCodePoint)
    }

    fun withCodePoint(codePoint: Int, adjust: GlyphAdjust?): GlyphDefaults {
        val m = LinkedHashMap(byCodePoint)
        if (adjust == null || adjust.isDefault) m.remove(codePoint) else m[codePoint] = adjust
        return GlyphDefaults(byCategory, m)
    }

    val isEmpty: Boolean get() = byCategory.isEmpty() && byCodePoint.isEmpty()

    companion object {
        /** 冒号默认左右视觉间距（em）；用户按类别/按码点显式配置会覆盖它。 */
        val DEFAULT_COLON_ADJUST = GlyphAdjust(spaceBeforeEm = 0.15f, spaceAfterEm = 0.15f)
        val EMPTY = GlyphDefaults()
    }
}
