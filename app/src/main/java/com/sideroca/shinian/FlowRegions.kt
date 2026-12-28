package com.sideroca.shinian

/**
 * 正文文字区域计算（纯几何，不依赖文字行/字号）。
 *
 * 规则（用户确认的模型）：
 *  - 媒体块是固定尺度：它们的矩形决定横向带内剩余的空白文字区域；
 *  - 文字区域只分左 / 中 / 右（不单独设上/下区；媒体下方自然成为下一段整行区域）；
 *  - 同一横向带有多个媒体时，媒体之间的空隙可成为中间区域；
 *  - 太窄（不足最小可读字宽）的缝不是文字区域；
 *  - 较矮媒体结束后，其高度不再限制文字，空白区域自然扩展（不留死带）。
 */
object FlowRegions {

    data class Rect(val x0: Float, val y0: Float, val x1: Float, val y1: Float)

    data class Region(
        val x0: Float, val x1: Float,
        val y0: Float, val y1: Float
    ) {
        val width: Float get() = x1 - x0
        val height: Float get() = y1 - y0
        fun coversY(y: Float): Boolean = y >= y0 - 0.5f && y < y1 - 0.5f
    }

    /**
     * 从固定媒体矩形切出文字区域。
     * @param media 媒体外框（坐标/宽高与排版同一套本地单位）
     * @param contentWidth 正文宽度
     * @param minTextWidth 最小可读文字宽度（小于它的缝不算文字区）
     * @param pad 媒体与文字的安全边（左右各留）
     */
    fun compute(
        media: List<Rect>,
        contentWidth: Float,
        minTextWidth: Float,
        pad: Float,
        verticalPad: Float = 0f
    ): List<Region> {
        if (contentWidth <= 0f) return emptyList()
        if (media.isEmpty()) return listOf(Region(0f, contentWidth, 0f, Float.MAX_VALUE))
        val cw = contentWidth
        val safePad = pad.coerceAtLeast(0f)
        val minW = minTextWidth.coerceAtLeast(1f)

        // 纵向切分带：所有媒体的上/下沿 + 页面顶/媒体最低底
        val ys = sortedSetOf(0f)
        var maxBottom = 0f
        for (m in media) {
            val a = m.y0.coerceAtLeast(0f)
            val b = m.y1.coerceAtLeast(a)
            ys.add(a); ys.add(b)
            if (b > maxBottom) maxBottom = b
        }
        val bounds = ys.toList()

        val slabs = ArrayList<Region>()
        for (i in 0 until bounds.size - 1) {
            val y0 = bounds[i]
            val y1 = bounds[i + 1]
            if (y1 <= y0 + 0.01f) continue
            val midY = (y0 + y1) / 2f
            // 本带内实际存在的媒体
            val active = media.filter { it.y0 <= midY + 0.01f && it.y1 > midY - 0.01f }
            if (active.isEmpty()) {
                // 媒体下方整行区域与媒体底部之间保留上下留白（默认=行距额外量）
                val vp = if (y0 > 0.5f) verticalPad.coerceAtLeast(0f) else 0f
                val ry0 = (y0 + vp).coerceAtMost(y1)
                if (y1 > ry0 + 0.01f) slabs.add(Region(0f, cw, ry0, y1))
                continue
            }
            val occupied = ArrayList<Pair<Float, Float>>()
            for (m in active) {
                val a = (m.x0 - safePad).coerceIn(0f, cw)
                val b = (m.x1 + safePad).coerceIn(0f, cw)
                if (b > a + 0.01f) occupied.add(a to b)
            }
            occupied.sortBy { it.first }
            val merged = ArrayList<Pair<Float, Float>>()
            for (o in occupied) {
                if (merged.isEmpty() || o.first > merged.last().second + 0.01f) {
                    merged.add(o)
                } else {
                    val last = merged.removeAt(merged.size - 1)
                    merged.add(last.first to maxOf(last.second, o.second))
                }
            }
            var cur = 0f
            for (m in merged) {
                if (m.first - cur >= minW) slabs.add(Region(cur, m.first, y0, y1))
                cur = maxOf(cur, m.second)
            }
            if (cw - cur >= minW) slabs.add(Region(cur, cw, y0, y1))
        }

        // 媒体最低下沿之后：整行无限高区域（排版层按内容增长；底部留白=verticalPad）
        if (maxBottom > 0f) {
            slabs.add(Region(0f, cw, maxBottom + verticalPad.coerceAtLeast(0f), Float.MAX_VALUE))
        }

        // 合并上下相邻且左右边界一致的块，形成更高的连续区域（同列独立向下流）
        val out = ArrayList<Region>()
        for (r in slabs) {
            val last = out.lastOrNull()
            if (last != null &&
                kotlin.math.abs(last.x0 - r.x0) < 0.5f &&
                kotlin.math.abs(last.x1 - r.x1) < 0.5f &&
                kotlin.math.abs(last.y1 - r.y0) < 0.5f &&
                last.y1 < Float.MAX_VALUE / 2f
            ) {
                out[out.size - 1] = Region(last.x0, last.x1, last.y0, r.y1)
            } else {
                out.add(r)
            }
        }
        return out.sortedWith(compareBy<Region>({ it.y0 }, { it.x0 }))
    }

    /** 某个 y 高度上有哪些文字区域（按从左到右）。 */
    fun regionsAt(regions: List<Region>, y: Float): List<Region> =
        regions.filter { it.coversY(y) }.sortedBy { it.x0 }

    /** y 是否在某个被媒体完全占满的带内（没有任何文字区域，但媒体还压着这一行）。 */
    fun fullyBlockedAt(regions: List<Region>, mediaBottom: Float, y: Float): Boolean {
        if (y < -0.5f || y >= mediaBottom - 0.5f) return false
        return regionsAt(regions, y).isEmpty()
    }
}
