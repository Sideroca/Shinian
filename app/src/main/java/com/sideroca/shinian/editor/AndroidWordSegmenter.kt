package com.sideroca.shinian.editor

import com.sideroca.shinian.core.edit.WordSegmenter
import java.util.Locale

/** Android 端用 ICU 词典分词（Android 8+ 自带），CJK 长按不再只选一个字。 */
object AndroidWordSegmenter : WordSegmenter {
    override fun wordAt(text: String, offset: Int): Pair<Int, Int>? {
        if (text.isEmpty()) return null
        val at = offset.coerceIn(0, text.length - 1)
        return try {
            val it = android.icu.text.BreakIterator.getWordInstance(Locale.CHINA)
            it.setText(text)
            val s = it.preceding(at + 1)
            val e = it.following(at)
            if (s < 0 || e <= s || e > text.length) return null
            val sub = text.substring(s, e)
            if (sub.isBlank()) null else s to e
        } catch (_: Throwable) {
            null
        }
    }
}
