package com.sideroca.shinian

import org.json.JSONArray
import org.json.JSONObject
import com.sideroca.shinian.core.data.ArticleCodec
import com.sideroca.shinian.core.data.ArticlePlainText

/**
 * 旧 RichText 兼容的极小实现：
 * - 新 v2 Article JSON：交给 ArticleCodec / ArticlePlainText；
 * - 旧 JSON：只抽纯文本（折叠/公式尽量展开），不再保留旧编辑器的 Span 渲染类。
 */
object RichText {

    const val FOLD_MARK: Char = '\uE000'
    const val MATH_MARK: Char = '\uE001'
    val QUOTE_TEXT = 0xFF8A8A8A.toInt()
    val QUOTE_BAR = 0xFFC2C2C2.toInt()

    fun fromPlain(text: String): String {
        val j = JSONObject()
        j.put("t", text)
        j.put("s", JSONArray())
        return j.toString()
    }

    fun expanded(rawText: String, spans: JSONArray?): String = expandedAll(rawText, spans)

    /** 把旧 FOLD / MATH 占位符还原成文本（只要文字，不处理样式）。 */
    fun expandedAll(rawText: String, spans: JSONArray?): String {
        if (spans == null) return rawText
        if (rawText.indexOf(FOLD_MARK) < 0 && rawText.indexOf(MATH_MARK) < 0) return rawText
        val reps = ArrayList<Pair<Int, String>>()
        for (i in 0 until spans.length()) {
            val e = spans.optJSONArray(i) ?: continue
            val st = e.optInt(1, -1)
            if (st !in rawText.indices) continue
            when (e.optString(0)) {
                "FOLD" -> if (rawText[st] == FOLD_MARK) reps.add(st to foldTextOf(e))
                "MATH" -> if (rawText[st] == MATH_MARK) {
                    val tex = e.optString(3)
                    val disp = e.optInt(4, 0) == 1
                    reps.add(st to if (disp) " $$" + tex + "$$ " else " $" + tex + "$ ")
                }
            }
        }
        var t = rawText
        reps.sortedByDescending { it.first }.forEach { (at, s) ->
            if (at in t.indices) t = t.substring(0, at) + s + t.substring(at + 1)
        }
        return t
    }

    /** 纯文本（摘要 / 搜索片段 / 分享用）。 */
    fun plain(json: String): String {
        if (json.isBlank()) return ""
        return try {
            val j = JSONObject(json)
            if (j.optInt("formatVersion", 0) >= ArticleCodec.FORMAT_VERSION) {
                ArticleCodec.decode(json)?.let { return ArticlePlainText.plain(it) }
            }
            expandedAll(j.optString("t", ""), j.optJSONArray("s")).replace("\uFFFC", "［图片］")
        } catch (e: Exception) {
            Logs.e("RichText", e, "plain() 解析失败，回退原始文本")
            rawText(json)
        }
    }

    fun rawText(json: String): String = try {
        val j = JSONObject(json)
        if (j.optInt("formatVersion", 0) >= ArticleCodec.FORMAT_VERSION) {
            ArticleCodec.decode(json)?.let { return ArticlePlainText.plain(it) }
        }
        j.optString("t", json)
    } catch (_: Throwable) {
        json
    }

    private fun foldTextOf(entry: JSONArray): String {
        val v = entry.optString(3, "")
        if (!v.trimStart().startsWith("{")) return v
        return try {
            JSONObject(v).optString("t", "")
        } catch (_: Exception) {
            v
        }
    }
}
