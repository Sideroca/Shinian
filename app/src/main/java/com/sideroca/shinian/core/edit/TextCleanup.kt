package com.sideroca.shinian.core.edit

import com.sideroca.shinian.core.model.TextBlock

enum class TextCleanupMode {
    TIDY_SPACES,      // 行尾空格 + 连续重复空格
    REMOVE_ZERO_WIDTH,// 零宽/格式控制字符
    REMOVE_HALF_SPACES// 全部半角空格
}

/** 文本清理：只计算并删除字符，不改样式对象范围之外的内容；删除时样式/对象同步平移。 */
object TextCleanup {

    fun rangesToDelete(text: String, start: Int, end: Int, mode: TextCleanupMode): List<IntRange> {
        val s = start.coerceIn(0, text.length)
        val e = end.coerceIn(s, text.length)
        val out = ArrayList<IntRange>()
        when (mode) {
            TextCleanupMode.REMOVE_HALF_SPACES -> {
                for (i in s until e) if (text[i] == ' ') out.add(i..i)
            }
            TextCleanupMode.REMOVE_ZERO_WIDTH -> {
                for (i in s until e) {
                    val c = text[i]
                    if (Character.getType(c).toByte() == Character.FORMAT.toByte() || c == '\u034F' || c == '\u180E') {
                        out.add(i..i)
                    }
                }
            }
            TextCleanupMode.TIDY_SPACES -> {
                // 行尾空格（含行尾 tab）
                var lineEnd = e
                var i = s
                while (i <= e) {
                    if (i == e || text[i] == '\n') {
                        var j = i - 1
                        while (j >= s && (text[j] == ' ' || text[j] == '\t')) {
                            out.add(j..j)
                            j--
                        }
                    }
                    i++
                }
                // 连续重复半角空格：保留每段第一个
                var prevSpace = s > 0 && text[s - 1] == ' '
                for (k in s until e) {
                    val c = text[k]
                    if (c == ' ') {
                        if (prevSpace) out.add(k..k)
                        prevSpace = true
                    } else {
                        prevSpace = false
                    }
                }
            }
        }
        return out.distinct()
    }

    fun rangesForBlock(block: TextBlock, start: Int, end: Int, mode: TextCleanupMode): List<IntRange> =
        rangesToDelete(block.text, start, end, mode)
}
