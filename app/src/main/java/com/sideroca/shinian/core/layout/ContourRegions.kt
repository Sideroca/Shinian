package com.sideroca.shinian.core.layout

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * 轮廓区域几何：在区域包络 bounds 内按媒体轮廓动态查询每行可用 span。
 * 旧矩形区域用 RectRegionGeometry；这里只用于 POLYGON_V1/V2 新模式。
 */
class ContourRegionGeometry(
    override val bounds: RegionBounds,
    private val obstacles: MediaObstacles,
    private val minTextWidth: Float,
    private val caretOnly: Boolean = false,
    override val key: String
) : RegionGeometry {
    private val minW = minTextWidth.coerceAtLeast(0.01f)
    private val maxInf = Float.MAX_VALUE / 4f

    override fun canStartLine(yTop: Float): Boolean =
        bounds.y1 >= maxInf || yTop < bounds.y1 - 0.5f

    override fun spansForBand(yTop: Float, yBottom: Float): List<XSpan> {
        if (!canStartLine(yTop)) return emptyList()
        if (caretOnly && bounds.x1 <= bounds.x0 + 0.01f) {
            return listOf(XSpan(bounds.x0, bounds.x1))
        }
        val env = listOf(XSpan(bounds.x0, bounds.x1))
        val free = XSpans.intersect(obstacles.freeSpans(yTop, yBottom), env)
        if (caretOnly) return free.filter { it.width > 0.01f }
        return free.filter { it.width >= minW - 0.01f }
    }

    override fun spansAt(y: Float): List<XSpan> {
        if (y < bounds.y0 - 0.5f || y >= bounds.y1 - 0.5f) return emptyList()
        if (caretOnly && bounds.x1 <= bounds.x0 + 0.01f) {
            return listOf(XSpan(bounds.x0, bounds.x1))
        }
        val env = listOf(XSpan(bounds.x0, bounds.x1))
        val free = XSpans.intersect(obstacles.freeSpansAt(y), env)
        if (caretOnly) return free.filter { it.width > 0.01f }
        return free.filter { it.width >= minW - 0.01f }
    }

    override fun contains(x: Float, y: Float): Boolean {
        val spans = spansAt(y)
        if (spans.isNotEmpty()) return spans.any { x >= it.x0 - 0.5f && x <= it.x1 + 0.5f }
        return y >= bounds.y0 - 0.5f && y < bounds.y1 - 0.5f &&
            x >= bounds.x0 - 0.5f && x <= bounds.x1 + 0.5f
    }

    override fun horizontalDistance(x: Float): Float = when {
        x < bounds.x0 -> bounds.x0 - x
        x > bounds.x1 -> x - bounds.x1
        else -> 0f
    }

    override fun horizontalDistanceAt(x: Float, y: Float): Float {
        val spans = spansAt(y)
        if (spans.isEmpty()) return horizontalDistance(x)
        return spans.minOf { s -> when {
            x < s.x0 -> s.x0 - x
            x > s.x1 -> x - s.x1
            else -> 0f
        } }
    }

    override fun nextStartY(fromY: Float, minLineHeight: Float, minWidth: Float): Float? {
        val candidates = sortedSetOf(fromY)
        for (y in obstacles.criticalYs) {
            if (y > fromY + 0.001f && y < bounds.y1 - 0.5f) candidates.add(y)
        }
        val h = minLineHeight.coerceAtLeast(1f)
        for (c in candidates) {
            if (!canStartLine(c)) break
            val spans = spansForBand(c, c + h)
            if (spans.any { it.width >= minWidth - 0.01f }) return c
        }
        return null
    }
}

/**
 * 新模式区域生成：按多边形顶点 y 切带，按每带真实自由区间建立纵向走廊并合并。
 * 矩形媒体（未开启轮廓）也以 4 点矩形参与，因此与旧规则同构，但允许每行宽度变化。
 */
object ContourRegions {

    private data class Cell(
        val x0: Float,
        var x1: Float,
        val y0: Float,
        var y1: Float,
        val caretOnly: Boolean
    )

    fun compute(
        outlines: List<MediaOutline>,
        contentWidth: Float,
        minTextWidth: Float,
        pad: Float,
        verticalPad: Float = 0f
    ): List<TextRegion> {
        if (contentWidth <= 0f) return emptyList()
        val cw = contentWidth
        val minW = minTextWidth.coerceAtLeast(1f)
        val obstacles = MediaObstacles(outlines, pad, cw)
        if (outlines.isEmpty()) {
            return listOf(
                TextRegion(
                    0f, cw, 0f, Float.MAX_VALUE,
                    geometry = ContourRegionGeometry(RegionBounds(0f, cw, 0f, Float.MAX_VALUE), obstacles, minW, false, "c0"),
                    key = "c0"
                )
            )
        }

        val ys = sortedSetOf(0f)
        var maxBottom = 0f
        for (o in outlines) {
            if (o.bounds.y1 > maxBottom) maxBottom = o.bounds.y1
            for (y in o.criticalYs()) if (y > 0.5f) ys.add(y)
        }
        if (maxBottom > 0f) ys.add(maxBottom)
        val bounds = ys.toList()

        val cells = ArrayList<Cell>()
        for (i in 0 until bounds.size - 1) {
            val y0 = bounds[i]
            val y1 = bounds[i + 1]
            if (y1 <= y0 + 0.01f) continue
            val midY = (y0 + y1) / 2f
            val freeAtMid = obstacles.freeSpansAt(midY)
            val occupiedAtMid = obstacles.occupiedAt(midY)
            val active = occupiedAtMid.isNotEmpty()
            if (!active) {
                val vp = if (y0 > 0.5f) verticalPad.coerceAtLeast(0f) else 0f
                val ry0 = (y0 + vp).coerceAtMost(y1)
                if (y1 > ry0 + 0.01f) {
                    cells.add(Cell(0f, cw, ry0, y1, false))
                }
                continue
            }
            val envelopes = bandEnvelopes(obstacles, y0, y1, freeAtMid)
            for (idx in freeAtMid.indices) {
                val base = freeAtMid[idx]
                val env = envelopes.getOrNull(idx) ?: base
                val isLast = idx == freeAtMid.lastIndex
                if (env.width >= minW) {
                    cells.add(Cell(env.x0, env.x1, y0, y1, false))
                } else if (isLast && env.width > 0.01f) {
                    // 右缘窄缝：保留光标槽。
                    cells.add(Cell(env.x0, env.x1, y0, y1, true))
                }
            }
            // 媒体贴到右边缘且不是满宽：保留零宽右侧光标槽。
            val lastEndsAtRight = freeAtMid.isNotEmpty() && freeAtMid.last().x1 >= cw - 0.01f
            val touchesRight = occupiedAtMid.any { it.x1 >= cw - 0.01f }
            val wholeRow = occupiedAtMid.size == 1 &&
                occupiedAtMid[0].x0 <= 0.01f && occupiedAtMid[0].x1 >= cw - 0.01f
            if (!lastEndsAtRight && touchesRight && !wholeRow) {
                cells.add(Cell(cw, cw, y0, y1, true))
            }
        }
        // 媒体底部以后的整行无限区域。
        if (maxBottom > 0f) {
            val bottomY0 = maxBottom + verticalPad.coerceAtLeast(0f)
            cells.add(Cell(0f, cw, bottomY0, Float.MAX_VALUE, false))
        }
        if (cells.isEmpty()) {
            cells.add(Cell(0f, cw, 0f, Float.MAX_VALUE, false))
        }

        // 合并上下相邻且同一走廊的 cell；包络可能随斜边变化，但必须显著重叠。
        cells.sortWith(compareBy<Cell>({ it.y0 }, { it.x0 }))
        val mergedCells = mergeCells(cells)
        val out = ArrayList<TextRegion>()
        for ((i, c) in mergedCells.withIndex()) {
            val b = RegionBounds(c.x0, c.x1, c.y0, c.y1)
            val key = "c$i"
            val geom = ContourRegionGeometry(b, obstacles, minW, c.caretOnly, key)
            out.add(
                TextRegion(
                    x0 = b.x0, x1 = b.x1, y0 = b.y0, y1 = b.y1,
                    caretOnly = c.caretOnly,
                    geometry = geom,
                    key = key
                )
            )
        }
        return out.sortedWith(compareBy<TextRegion>({ it.y0 }, { it.x0 }))
    }

    private data class MutableCell(
        var x0: Float,
        var x1: Float,
        var y0: Float,
        var y1: Float,
        val caretOnly: Boolean
    )

    private fun mergeCells(cells: List<Cell>): List<MutableCell> {
        val out = ArrayList<MutableCell>()
        for (cell in cells) {
            var best: MutableCell? = null
            var bestOverlap = 0f
            for (r in out) {
                if (r.caretOnly != cell.caretOnly) continue
                if (abs(r.y1 - cell.y0) > 0.05f) continue
                val overlap = intervalOverlap(r.x0, r.x1, cell.x0, cell.x1)
                val maxW = max(r.x1 - r.x0, cell.x1 - cell.x0)
                val ok = if (maxW <= 0.01f) abs(r.x0 - cell.x0) <= 0.5f
                else overlap >= maxW * 0.75f
                if (ok && overlap >= bestOverlap) {
                    bestOverlap = overlap
                    best = r
                }
            }
            if (best != null) {
                best.x0 = min(best.x0, cell.x0)
                best.x1 = max(best.x1, cell.x1)
                best.y1 = max(best.y1, cell.y1)
            } else {
                out.add(MutableCell(cell.x0, cell.x1, cell.y0, cell.y1, cell.caretOnly))
            }
        }
        return out
    }

    private fun intervalOverlap(a0: Float, a1: Float, b0: Float, b1: Float): Float =
        max(0f, min(a1, b1) - max(a0, b0))

    /** 在每个带内取若干 y 扫描，得到对应 span 的 x 包络（避免只用 mid 丢失斜边端点宽度）。 */
    private fun bandEnvelopes(
        obstacles: MediaObstacles,
        y0: Float,
        y1: Float,
        midSpans: List<XSpan>
    ): List<XSpan> {
        if (midSpans.isEmpty()) return emptyList()
        val result = midSpans.map { it.copy() }.toMutableList()
        val eps = ((y1 - y0) * 0.01f).coerceAtLeast(0.001f)
        val samples = listOf(
            y0 + eps,
            (y0 + y1) / 2f,
            (y1 - eps).coerceAtLeast(y0 + eps)
        )
        for (sy in samples) {
            val spans = obstacles.freeSpansAt(sy)
            if (spans.isEmpty()) continue
            for (i in midSpans.indices) {
                val base = midSpans[i]
                val match = if (spans.size == midSpans.size) spans[i] else
                    spans.maxByOrNull { intervalOverlap(it.x0, it.x1, base.x0, base.x1) }
                        ?: continue
                if (intervalOverlap(match.x0, match.x1, base.x0, base.x1) <= 0.01f) continue
                val cur = result[i]
                result[i] = XSpan(min(cur.x0, match.x0), max(cur.x1, match.x1))
            }
        }
        return result
    }
}
