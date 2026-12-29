package com.sideroca.shinian.core.data

import com.sideroca.shinian.core.layout.ArticleBuilder
import com.sideroca.shinian.core.model.Article
import org.json.JSONObject
import org.json.JSONTokener

/**
 * v2 文章内容损坏/版本不支持时的纯数据恢复：
 * 尽量把还能读到的 text 块拼成纯文本；读不出也绝不把整段 JSON 当正文展示。
 * 不属于 UI，也不依赖 Android。
 */
object ArticleRecovery {
    fun recoverPlainText(noteId: String, title: String, raw: String): Article {
        val sb = StringBuilder()
        try {
            val root = JSONObject(raw)
            val blocks = root.optJSONArray("blocks")
            if (blocks != null) {
                for (i in 0 until blocks.length()) {
                    val o = blocks.optJSONObject(i) ?: continue
                    if (o.optString("type") == "text") {
                        val t = o.optString("text", "")
                        if (t.isNotEmpty()) {
                            if (sb.isNotEmpty()) sb.append('\n')
                            sb.append(t)
                        }
                    }
                }
            }
        } catch (_: Throwable) {
        }
        if (sb.isEmpty()) {
            // blocks 数组本身坏了：尽量用正则把 "text":"..." 里的字符串捞出来（还能保住文字）。
            try {
                val re = Regex("\"text\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"")
                for (m in re.findAll(raw)) {
                    val decoded = try {
                        (JSONTokener("\"${m.groupValues[1]}\"").nextValue() as? String)
                    } catch (_: Throwable) {
                        null
                    } ?: m.groupValues[1]
                    if (decoded.isNotEmpty()) {
                        if (sb.isNotEmpty()) sb.append('\n')
                        sb.append(decoded)
                    }
                }
            } catch (_: Throwable) {
            }
        }
        val text = if (sb.isNotEmpty()) sb.toString() else "（这篇笔记的内容已损坏，原内容已备份，暂时无法显示正文。）"
        return ArticleBuilder.singleStream(noteId, text, title)
    }
}
