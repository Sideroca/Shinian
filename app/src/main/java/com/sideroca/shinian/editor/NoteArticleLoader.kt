package com.sideroca.shinian.editor

import android.content.Context
import com.sideroca.shinian.Note
import com.sideroca.shinian.core.data.ArticleCodec
import com.sideroca.shinian.core.data.ArticleRecovery
import com.sideroca.shinian.core.data.LegacyRichTextMigration
import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.MediaGeometry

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
            ArticleCodec.decode(raw)?.let { return unifyMediaArea(VideoMediaNormalizer.normalize(it)) }
            // 有 v2 标记但解析失败（损坏 / 未知新版本）：绝不能当旧 RichText 迁移成空文章；
            // 尽量从 blocks 里捞回纯文字，原 raw 会由 FinalEditActivity 备份后再允许覆盖。
            return unifyMediaArea(VideoMediaNormalizer.normalize(ArticleRecovery.recoverPlainText(note.id.toString(), note.title, raw)))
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
        return unifyMediaArea(VideoMediaNormalizer.normalize(migrated))
    }

    /** 统一面积：旧笔记的占位覆盖合并成一份宽高，绘制/排版/命中/拖动同源。 */
    private fun unifyMediaArea(article: Article): Article {
        if (article.mediaPlacements.isEmpty()) return article
        var changed = false
        val out = LinkedHashMap<com.sideroca.shinian.core.model.BlockId, com.sideroca.shinian.core.model.MediaPlacement>()
        for ((id, pl) in article.mediaPlacements) {
            val n = MediaGeometry.unifiedArea(pl)
            if (n != pl) changed = true
            out[id] = n
        }
        return if (changed) article.copy(mediaPlacements = out) else article
    }
}
