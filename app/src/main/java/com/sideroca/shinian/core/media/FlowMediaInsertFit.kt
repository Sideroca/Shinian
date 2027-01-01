package com.sideroca.shinian.core.media

import com.sideroca.shinian.core.model.MediaGeometry
import com.sideroca.shinian.core.model.MediaPlacement
import kotlin.math.max
import kotlin.math.min

/**
 * flow 页（手画区域）媒体插入尺寸：媒体表现/位置独立于文字区域，不受小画区宽度限制。
 * - 自然尺寸是上限：空间足够时按自然宽高（不放大）；
 * - 仅当自然宽度超过整页内容可用宽度时等比缩小；
 * - 与已有媒体占位框冲突时向下让位（保持自然尺寸）；
 * - 不修改/不挤压任何文字。
 */
object FlowMediaInsertFit {
    data class Result(val x: Float, val y: Float, val width: Float, val height: Float, val scale: Float)

    fun fit(
        naturalWidth: Float,
        naturalHeight: Float,
        contentWidth: Float,
        gap: Float,
        startX: Float = 0f,
        startY: Float = 0f,
        existing: List<MediaPlacement> = emptyList(),
        maxDownTries: Int = 64
    ): Result? {
        val nw = naturalWidth.takeIf { it.isFinite() && it > 0.01f } ?: return null
        val nh = naturalHeight.takeIf { it.isFinite() && it > 0.01f } ?: return null
        val cw = contentWidth.coerceAtLeast(1f)
        val g = gap.coerceAtLeast(0f)
        val avail = (cw - g).coerceAtLeast(1f)
        val scale = min(1f, avail / nw)
        val w = nw * scale
        val h = nh * scale
        if (w <= 0.01f || h <= 0.01f) return null
        val x = startX.coerceIn(0f, max(0f, cw - w))
        var y = max(0f, startY)
        val boxes = existing.map { MediaGeometry.occupancyBox(it) }
        var tries = 0
        while (tries++ < maxDownTries) {
            var hit: Float? = null
            for (b in boxes) {
                if (b.right <= b.left + 0.01f || b.bottom <= b.top + 0.01f) continue
                val overlapX = x + w + g > b.left && x < b.right + g
                val overlapY = y + h + g > b.top && y < b.bottom + g
                if (overlapX && overlapY) {
                    hit = max(hit ?: 0f, b.bottom + g)
                }
            }
            if (hit == null) return Result(x, y, w, h, scale)
            if (hit <= y + 0.01f) return null
            y = hit
        }
        return null
    }
}
