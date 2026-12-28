package com.sideroca.shinian.editor

import android.media.MediaMetadataRetriever
import com.sideroca.shinian.VideoNormalizer
import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.ContentBlock
import com.sideroca.shinian.core.model.MediaBlock
import com.sideroca.shinian.core.model.MediaKind
import com.sideroca.shinian.core.model.MediaPlacement
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

/**
 * 新编辑器视频方向统一入口：
 * - 继承旧编辑器 VideoNormalizer 流程：带 rotation metadata 的视频无损重封装成 .rot0.mp4；
 * - 真实显示方向写成该媒体实例的 baseRotationDeg（显式数据，不让解码器/厂商 ROM 猜）；
 * - 静态首帧 / 页内实时视频 / 全屏播放 / 画布首帧都按 baseRotationDeg + rotationOffsetDeg 显式旋转；
 * - 加载旧 v2 笔记或旧 RichText 迁移结果时自动补归一化与尺寸比例。
 */
object VideoMediaNormalizer {
    private val normCache = ConcurrentHashMap<String, VideoNormalizer.Result>()
    private val sizeCache = ConcurrentHashMap<String, Pair<Int, Int>>()

    fun normalizeDeg(d: Int): Int = ((d % 360) + 360) % 360

    fun totalRotation(block: MediaBlock): Int {
        val base = if (block.baseRotationDeg >= 0) block.baseRotationDeg else 0
        return normalizeDeg(base + block.rotationOffsetDeg)
    }

    fun normalized(source: String): VideoNormalizer.Result {
        if (source.isBlank()) return VideoNormalizer.Result(source, 0, false)
        return normCache.getOrPut(source) {
            try {
                VideoNormalizer.normalizeIfNeeded(source)
            } catch (_: Throwable) {
                VideoNormalizer.Result(source, 0, false)
            }
        }
    }

    fun rawVideoSize(path: String): Pair<Int, Int>? {
        if (path.isBlank() || !File(path).exists()) return null
        sizeCache[path]?.let { return it }
        var mmr: MediaMetadataRetriever? = null
        try {
            mmr = MediaMetadataRetriever()
            mmr.setDataSource(path)
            val w = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val h = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            if (w > 0 && h > 0) {
                val pair = w to h
                sizeCache[path] = pair
                return pair
            }
        } catch (_: Throwable) {
        } finally {
            try { mmr?.release() } catch (_: Throwable) {}
        }
        return null
    }

    fun normalize(article: Article): Article {
        var changed = false
        val blocks = LinkedHashMap<BlockId, ContentBlock>(article.blocks)
        val placements = LinkedHashMap<BlockId, MediaPlacement>(article.mediaPlacements)
        for ((id, block) in article.blocks) {
            if (block !is MediaBlock || block.kind != MediaKind.VIDEO) continue
            val src = block.source
            if (src.isBlank() || !File(src).exists()) continue
            val res = normalized(src)
            val source = if (res.normalized && res.path.isNotEmpty()) res.path else src
            var base = block.baseRotationDeg
            if (res.normalized && res.rotationDeg != 0 && (base < 0 || base == 0)) base = res.rotationDeg
            if (base < 0) base = res.rotationDeg
            if (base < 0) base = 0
            val nb = block.copy(source = source, baseRotationDeg = base)
            if (nb != block) {
                blocks[id] = nb
                changed = true
            }
            val pl = placements[id] ?: continue
            val raw = rawVideoSize(source) ?: continue
            val rot = normalizeDeg(base + block.rotationOffsetDeg)
            val dw = if (rot == 90 || rot == 270) raw.second else raw.first
            val dh = if (rot == 90 || rot == 270) raw.first else raw.second
            if (dw > 0 && dh > 0 && pl.width > 0f) {
                val targetH = pl.width * dh.toFloat() / dw.toFloat()
                if (abs(pl.height - targetH) > maxOf(1.5f, targetH * 0.015f)) {
                    placements[id] = pl.copy(height = targetH)
                    changed = true
                }
            }
        }
        if (!changed) return article
        return article.copy(blocks = blocks, mediaPlacements = placements)
    }
}
