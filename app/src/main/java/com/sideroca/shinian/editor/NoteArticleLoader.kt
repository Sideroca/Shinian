package com.sideroca.shinian.editor

import android.content.Context
import com.sideroca.shinian.Note
import com.sideroca.shinian.core.data.ArticleCodec
import com.sideroca.shinian.core.data.LegacyRichTextMigration
import com.sideroca.shinian.core.model.Article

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
}
