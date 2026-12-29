package com.sideroca.shinian.editor

import android.content.Context
import com.sideroca.shinian.Note
import com.sideroca.shinian.core.data.ArticleCodec
import com.sideroca.shinian.core.layout.ArticleBuilder
import com.sideroca.shinian.core.data.LegacyRichTextMigration
import com.sideroca.shinian.core.model.Article
import org.json.JSONObject

/** 真实笔记加载入口：新 v2 直接读，旧 RichText 一次性迁移（新旧编辑器/画布共用）。 */
object NoteArticleLoader {
    fun load(
        context: Context,
        note: Note,
        contentWidth: Float,
        baseFontPx: Float,
        density: Float
    ): Article {
        val raw = note.content
        if (raw.isNotBlank() && raw.contains("\"formatVersion\"")) {
            ArticleCodec.decode(raw)?.let { return VideoMediaNormalizer.normalize(it) }
            // 有 v2 标记但解析失败（损坏 / 未知新版本）：绝不能当旧 RichText 迁移成空文章；
            // 尽量从 blocks 里捞回纯文字，原 raw 会由 FinalEditActivity 备份后再允许覆盖。
            return VideoMediaNormalizer.normalize(recoverV2PlainText(note.id.toString(), note.title, raw))
        }
        val migrated = LegacyRichTextMigration.migrate(
            noteId = note.id.toString(),
            title = note.title,
            legacyJson = raw,
            opts = LegacyRichTextMigration.Options(
                contentWidth = contentWidth.coerceAtLeast(120f),
                baseFontPx = baseFontPx,
                density = density,
                mediaSizeProvider = AndroidLegacyMediaSizeProvider(context)
            )
        )
        return VideoMediaNormalizer.normalize(migrated)
    }

    /** v2 JSON 损坏/版本不支持时：把能读到的 text 块按顺序拼成纯文本；实在读不出就保留原串。 */
    private fun recoverV2PlainText(noteId: String, title: String, raw: String): Article {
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
        val text = if (sb.isNotEmpty()) sb.toString() else raw
        return ArticleBuilder.singleStream(noteId, text, title)
    }
}
