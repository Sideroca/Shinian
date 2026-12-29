package com.sideroca.shinian.core.data

import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.MediaBlock
import com.sideroca.shinian.core.model.MediaKind
import com.sideroca.shinian.core.model.PageBreakBlock
import com.sideroca.shinian.core.model.TextBlock
import org.json.JSONObject

/** 从新 Article 生成摘要/搜索/分享用纯文本（不修改文档，也不用于保存）。 */
object ArticlePlainText {
    fun plain(article: Article): String {
        val sb = StringBuilder()
        for (id in article.logicalOrder) {
            when (val block = article.blocks[id]) {
                is TextBlock -> sb.append(textBlockPlain(block))
                is MediaBlock -> sb.append(
                    when (block.kind) {
                        MediaKind.IMAGE -> "［图片］"
                        MediaKind.GIF -> "［动态图］"
                        MediaKind.VIDEO -> "［视频］"
                        MediaKind.AUDIO -> "［音频］"
                    }
                )
                is PageBreakBlock -> sb.append('\n')
                null -> Unit
            }
        }
        return sb.toString()
    }

    private fun textBlockPlain(block: TextBlock): String {
        if (block.objects.isEmpty()) return block.text
        val sorted = block.objects.sortedBy { it.start }
        val sb = StringBuilder()
        var cursor = 0
        for (obj in sorted) {
            val s = obj.start.coerceIn(0, block.text.length)
            val e = obj.end.coerceIn(s, block.text.length)
            if (s < cursor) continue
            sb.append(block.text, cursor, s)
            sb.append(
                when (obj.kind) {
                    "fold" -> {
                        val raw = obj.payload["hidden"] ?: ""
                        if (raw.trimStart().startsWith("{")) {
                            runCatching { JSONObject(raw).optString("t", raw) }.getOrDefault(raw)
                        } else raw
                    }
                    "math" -> {
                        val tex = obj.payload["latex"] ?: ""
                        if (obj.payload["display"] == "1") " $$ $tex $$ " else " $tex "
                    }
                    "link" -> obj.payload["label"] ?: "跳转笔记"
                    "audio" -> obj.payload["title"] ?: "语音"
                    "media_fold" -> when (obj.payload["kind"]?.uppercase()) {
                        "VIDEO" -> "［视频］"
                        "GIF" -> "［动态图］"
                        "AUDIO" -> "［音频］"
                        "IMAGE" -> "［图片］"
                        else -> "［媒体］"
                    }
                    else -> obj.payload["title"]
                        ?: obj.payload["label"]
                        ?: obj.payload["text"]
                        ?: "▢"
                }
            )
            cursor = e.coerceAtLeast(s)
        }
        if (cursor < block.text.length) sb.append(block.text, cursor, block.text.length)
        return sb.toString()
    }
}
