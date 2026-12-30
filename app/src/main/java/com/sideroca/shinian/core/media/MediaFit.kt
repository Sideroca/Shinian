package com.sideroca.shinian.core.media

import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.MediaPlacement

/**
 * 插入/摆放媒体时自动避开已有媒体：在同高度带找空闲横向间隙，
 * 空间不够时按原宽高比自动缩小塞进间隙；实在没有间隙则移到所有阻挡媒体下方。
 * 不缩文字、不拉伸图片；只算几何。
 */
object MediaFit {
    fun fit(
        placement: MediaPlacement,
        existing: List<MediaPlacement>,
        contentWidth: Float,
        gap: Float = 0f,
        minWidth: Float = 10f
    ): MediaPlacement {
        val cw = contentWidth.coerceAtLeast(1f)
        val pw = placement.occupancyWidth
        val ph = placement.occupancyHeight
        if (pw <= 0f || ph <= 0f) return placement
        val others = existing.filter { it.pageIndex == placement.pageIndex && it.occupancyWidth > 0f && it.occupancyHeight > 0f }
        val y0 = placement.y
        val y1 = placement.y + ph
        val blockers = others.filter { it.y < y1 && it.y + it.occupancyHeight > y0 }
        if (blockers.isEmpty()) return placement.copy(x = placement.x.coerceIn(0f, (cw - pw).coerceAtLeast(0f)))
        // 已被阻挡则按水平区间切空闲区（不把 gap 算作占用，避免极端狭窄时完全找不到）
        val occ = blockers.map { maxOf(0f, it.x) to minOf(cw, it.x + it.occupancyWidth) }
            .filter { it.second > it.first }
            .sortedBy { it.first }
        val merged = ArrayList<Pair<Float, Float>>()
        for (iv in occ) {
            val last = merged.lastOrNull()
            if (last != null && iv.first <= last.second + 0.01f) {
                merged[merged.size - 1] = last.first to maxOf(last.second, iv.second)
            } else merged.add(iv)
        }
        val gaps = ArrayList<Pair<Float, Float>>()
        var cur = 0f
        for ((a, b) in merged) {
            if (a > cur + 0.01f) gaps.add(cur to a)
            cur = maxOf(cur, b)
        }
        if (cur < cw - 0.01f) gaps.add(cur to cw)
        if (gaps.isEmpty()) {
            val bottom = blockers.maxOf { it.y + it.occupancyHeight } + gap
            return placement.copy(x = 0f, y = bottom)
        }
        // 优先包含原 x 的间隙，否则选最宽间隙
        val px = placement.x.coerceIn(0f, cw)
        val best = gaps.firstOrNull { px >= it.first - 0.01f && px <= it.second + 0.01f }
            ?: gaps.maxByOrNull { it.second - it.first }!!
        val gapW = (best.second - best.first).coerceAtLeast(0f)
        val usable = maxOf(0f, gapW - gap)
        if (usable >= minWidth) {
            val nw = minOf(pw, usable)
            val scale = nw / pw
            val nh = (ph * scale).coerceAtLeast(1f)
            val nx = if (px >= best.first - 0.01f && px <= best.second + 0.01f)
                px.coerceIn(best.first, (best.second - nw).coerceAtLeast(best.first))
            else best.first
            return placement.withOccupancy(nw, nh).copy(x = nx)
        }
        val bottom = blockers.maxOf { it.y + it.occupancyHeight } + gap
        return placement.copy(x = 0f, y = bottom)
    }

    /**
     * 放大某个媒体后，自动处理它右侧同排的媒体（全部按占位框计算）：
     * - 只看与它纵向重叠、中心在它右边的媒体；
     * - 右侧媒体先向右让出 gap；顶到内容右边界时保持宽高比缩小；
     * - 缩到 [minWidth] 仍放不下时保持最小宽度并尽量留在屏内（允许与左侧重叠，不推走/不换行）；
     * - 不移动、不放大左边的媒体；缩小时不反向拉大右侧媒体。
     * 输入的 [placements] 应已包含 [changedId] 的新位置；返回需要更新的右侧媒体（不含 changedId）。
     */
    fun squeezeRightNeighbors(
        changedId: BlockId,
        placements: Map<BlockId, MediaPlacement>,
        contentWidth: Float,
        gap: Float = 0f,
        minWidth: Float = 10f
    ): Map<BlockId, MediaPlacement> {
        val changed = placements[changedId] ?: return emptyMap()
        val cw = contentWidth.coerceAtLeast(1f)
        val safeGap = gap.coerceAtLeast(0f)
        val minW = minWidth.coerceIn(1f, cw)
        val changedW = changed.occupancyWidth
        val changedH = changed.occupancyHeight
        val changedCenter = changed.x + changedW / 2f
        val changedBottom = changed.y + changedH
        val candidates = placements.filter { (id, pl) ->
            id != changedId && pl.pageIndex == changed.pageIndex &&
                pl.occupancyWidth > 0f && pl.occupancyHeight > 0f &&
                pl.x + pl.occupancyWidth / 2f > changedCenter + 0.01f &&
                pl.y < changedBottom - 0.01f && pl.y + pl.occupancyHeight > changed.y + 0.01f
        }.map { it.key to it.value }.sortedBy { it.second.x }
        if (candidates.isEmpty()) return emptyMap()
        val working = LinkedHashMap(placements)
        val out = LinkedHashMap<BlockId, MediaPlacement>()
        for ((id, original) in candidates) {
            val cur = working[id] ?: original
            val curW = cur.occupancyWidth
            val curH = cur.occupancyHeight
            val center = cur.x + curW / 2f
            var blockerRight = changed.x + changedW
            for ((otherId, other) in working) {
                if (otherId == id || otherId == changedId) continue
                if (other.pageIndex != cur.pageIndex) continue
                if (other.x + other.occupancyWidth / 2f >= center) continue
                if (other.y >= cur.y + curH - 0.01f || other.y + other.occupancyHeight <= cur.y + 0.01f) continue
                val right = other.x + other.occupancyWidth
                if (right > blockerRight) blockerRight = right
            }
            val minX = blockerRight + safeGap
            if (cur.x >= minX - 0.01f) continue
            val available = cw - minX
            val next = if (available >= curW - 0.01f) {
                cur.copy(x = minX)
            } else if (available >= minW) {
                val scale = available / curW
                cur.withOccupancy(available, (curH * scale).coerceAtLeast(1f)).copy(x = minX)
            } else {
                val nw = minOf(curW, minW)
                val scale = nw / curW
                val nx = (cw - nw).coerceAtLeast(0f)
                cur.withOccupancy(nw, (curH * scale).coerceAtLeast(1f)).copy(x = nx)
            }
            working[id] = next
            out[id] = next
        }
        return out
    }
}
