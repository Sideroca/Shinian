package com.sideroca.shinian.core.model

/** 所有实际排版/编辑加载入口的统一媒体几何规范化（纯 JVM、幂等、不改文字/流）。 */
object ArticleGeometryNormalizer {
    fun normalize(article: Article): Article {
        if (article.mediaPlacements.isEmpty()) return article
        var changed = false
        val out = LinkedHashMap<BlockId, MediaPlacement>()
        for ((id, raw) in article.mediaPlacements) {
            var pl = MediaGeometry.unifiedArea(raw)
            // 显式 footprint 若非法则丢弃，回退旧 shape 字段派生的轮廓（不丢媒体）。
            if (pl.footprint != null && pl.footprint.sanitized() == null) {
                pl = pl.copy(footprint = null)
            }
            if (pl != raw) changed = true
            out[id] = pl
        }
        return if (changed) article.copy(mediaPlacements = out) else article
    }
}
