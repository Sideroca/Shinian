package com.sideroca.shinian.editor

import android.content.Context
import com.sideroca.shinian.Note
import com.sideroca.shinian.core.data.ArticleCodec
import com.sideroca.shinian.core.data.ArticleRecovery
import com.sideroca.shinian.core.data.LegacyRichTextMigration
import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.ArticleGeometryNormalizer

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
            ArticleCodec.decode(raw)?.let { return normalizeGeometry(VideoMediaNormalizer.normalize(it)) }
            // 有 v2 标记但解析失败（损坏 / 未知新版本）：绝不能当旧 RichText 迁移成空文章；
            // 尽量从 blocks 里捞回纯文字，原 raw 会由 FinalEditActivity 备份后再允许覆盖。
            return normalizeGeometry(VideoMediaNormalizer.normalize(ArticleRecovery.recoverPlainText(note.id.toString(), note.title, raw)))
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
        return normalizeGeometry(VideoMediaNormalizer.normalize(migrated))
    }

    /** 统一面积 + 轮廓合法性：所有实际加载入口共用 core normalizer。 */
    private fun normalizeGeometry(article: Article): Article = ArticleGeometryNormalizer.normalize(article)
}
