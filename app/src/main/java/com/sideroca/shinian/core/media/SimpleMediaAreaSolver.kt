package com.sideroca.shinian.core.media

import com.sideroca.shinian.core.layout.CaretAffinity
import com.sideroca.shinian.core.layout.CaretPosition
import com.sideroca.shinian.core.layout.LineBox
import com.sideroca.shinian.core.layout.PageLayoutResult
import com.sideroca.shinian.core.layout.TextRegion
import com.sideroca.shinian.core.layout.XSpan
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.MediaGeometry
import kotlin.math.max
import kotlin.math.min

/**
 * simpleFlow 专用媒体面积/插入位置求解（纯 JVM，纯几何）。
 *
 * 原则（单向几何模型）：
 * - 媒体矩形是输入、文字排版是输出；不读取 hasTextBelow / ghost / 行高等文字状态；
 * - 不按行高限高，不放大自然尺寸；
 * - 单一缩放系数 s∈(0,1]：x/y 固定，w=naturalW*s、h=naturalH*s；
 * - 当前 span 能算出正尺寸就采用（即使面积很小），不因下方更大而跳行；
 * - 只有当前 span 连正宽/正高都放不下或与已有媒体完全冲突时，才向下一可用 span 重试；
 * - 不返回低于尺寸保护的 attempted；无解返回 null。
 *
 * 口径：
 * - resolver 先算媒体左缘 mediaX：
 *   行首/空行 mediaX = spanLeft；
 *   行中/行尾 mediaX = caretX + gap；
 * - solver 内 x = mediaX，约束 mediaX + w <= min(spanRight, contentWidth) - gap。
 */
object SimpleMediaAreaSolver {

    private const val EPS = 0.01f
    private const val MAX_DOWN_TRIES = 64

    data class Result(
        val x: Float,
        val y: Float,
        val width: Float,
        val height: Float,
        val scale: Float,
        /** 供诊断：最终采用的左/右可写 span。 */
        val spanLeft: Float,
        val spanRight: Float
    )

    /** 解析出的几何插入锚点（供测试/诊断；不参与文字内容判断）。 */
    data class Anchor(
        val streamId: com.sideroca.shinian.core.model.StreamId,
        val line: LineBox?,
        val lineTop: Float,
        val lineHeight: Float,
        val spanLeft: Float,
        val spanRight: Float,
        val caretX: Float,
        val mediaX: Float,
        val caretAtLineStart: Boolean,
        val region: TextRegion
    )

    fun anchorFor(page: PageLayoutResult, caret: CaretPosition, gap: Float): Anchor? {
        if (caret.pageIndex != page.pageIndex) return null
        val geo = page.resolveCaret(caret) ?: return null
        val line = findLine(page, geo, caret)
        return if (line != null) {
            val region = page.stream(line.streamId)?.region ?: return null
            val spanLeft = line.x0.coerceIn(0f, page.config.contentWidth)
            val spanRight = line.x1.coerceIn(spanLeft, page.config.contentWidth)
            val ghost = line.glyphs.isEmpty()
            val atStart = ghost ||
                (caret.blockId == line.blockId && caret.offsetInBlock <= line.startOffset) ||
                geo.x <= spanLeft + 0.5f
            val caretX = if (ghost) spanLeft else geo.x.coerceIn(spanLeft, spanRight)
            val mediaX = if (atStart) spanLeft else (caretX + gap.coerceAtLeast(0f)).coerceAtLeast(spanLeft)
            Anchor(
                streamId = line.streamId,
                line = line,
                lineTop = line.y.coerceAtLeast(0f),
                lineHeight = line.height.coerceAtLeast(1f),
                spanLeft = spanLeft,
                spanRight = spanRight,
                caretX = caretX,
                mediaX = mediaX,
                caretAtLineStart = atStart,
                region = region
            )
        } else {
            if (!geo.isVirtual) return null
            val stream = page.stream(geo.streamId)
                ?: page.streams.firstOrNull { it.region.coversY(geo.top) }
                ?: return null
            val region = stream.region
            val top = max(geo.top, region.y0.coerceAtLeast(0f)).coerceAtLeast(0f)
            val h = (geo.bottom - geo.top).coerceAtLeast(page.baseLineHeight).coerceAtLeast(1f)
            val spans = spansForLine(region, top, h, allowFallbackToTop = true)
            if (spans.isEmpty()) return null
            val chosen = spans.firstOrNull { geo.x >= it.x0 - 0.5f && geo.x <= it.x1 + 0.5f }
                ?: spans.minByOrNull { s ->
                    when {
                        geo.x < s.x0 -> s.x0 - geo.x
                        geo.x > s.x1 -> geo.x - s.x1
                        else -> 0f
                    }
                }
                ?: return null
            val spanLeft = chosen.x0.coerceIn(0f, page.config.contentWidth)
            val spanRight = chosen.x1.coerceIn(spanLeft, page.config.contentWidth)
            Anchor(
                streamId = stream.streamId,
                line = null,
                lineTop = top,
                lineHeight = h,
                spanLeft = spanLeft,
                spanRight = spanRight,
                caretX = spanLeft,
                mediaX = spanLeft,
                caretAtLineStart = true,
                region = region
            )
        }
    }

    /**
     * 求解媒体插入位置/尺寸。无有效插入点返回 null。
     * 注意：此处 mediaX 已是“媒体左缘”，行中/行尾由锚点带 gap 计算。
     */
    /**
     * minShortSidePx / minLongSidePx：极小的退化保护（业务口径：短边<2dp 或长边<4dp 视为本 span 无解，
     * 才向下一可用 span 重试；默认 0 兼容旧测试；View 按 density 传 px）。只判最终结果，不改变右区优先。
     */
    fun solve(
        page: PageLayoutResult,
        caret: CaretPosition?,
        naturalWidth: Float,
        naturalHeight: Float,
        contentWidth: Float,
        gap: Float,
        minShortSidePx: Float = 0f,
        minLongSidePx: Float = 0f
    ): Result? {
        if (caret == null) return null
        val anchor = anchorFor(page, caret, gap) ?: return null
        return solveFromAnchor(page, anchor, naturalWidth, naturalHeight, contentWidth, gap, minShortSidePx, minLongSidePx)
    }

    private fun solveFromAnchor(
        page: PageLayoutResult,
        anchor: Anchor,
        naturalWidth: Float,
        naturalHeight: Float,
        contentWidth: Float,
        gap: Float,
        minShortSidePx: Float,
        minLongSidePx: Float
    ): Result? {
        val cw = contentWidth.coerceAtLeast(1f)
        val nw = naturalWidth.coerceAtLeast(EPS)
        val nh = naturalHeight.coerceAtLeast(EPS)
        val gapSafe = gap.coerceAtLeast(0f)

        // 1) 当前锚点行/span：resolver 已把 mediaX 统一成“媒体左缘”（行首=spanLeft，行中/行尾=caretX+gap）。
        val firstMediaX = anchor.mediaX
        solveOnSpan(
            page, anchor.spanLeft, anchor.spanRight, firstMediaX,
            anchor.lineTop, nw, nh, cw, gapSafe, minShortSidePx, minLongSidePx
        )?.let { return it }

        // 2) 当前 span 连正尺寸都放不下/完全冲突：只向同一列的下一个可用 span 重试。
        val region = anchor.region
        val lineHeight = anchor.lineHeight.coerceAtLeast(1f)
        var y = if (anchor.line != null) anchor.line.bottom else anchor.lineTop + lineHeight
        var prevLeft = anchor.spanLeft
        var tries = 0
        while (tries++ < MAX_DOWN_TRIES) {
            val spans = spansForLine(region, y, lineHeight, allowFallbackToTop = false)
            if (spans.isNotEmpty()) {
                val chosen = chooseSpan(spans, prevLeft)
                val res = solveOnSpan(
                    page, chosen.x0, chosen.x1, chosen.x0.coerceAtLeast(0f),
                    y, nw, nh, cw, gapSafe, minShortSidePx, minLongSidePx
                )
                if (res != null) return res
                prevLeft = chosen.x0
            }
            val nextY = region.geometry.nextStartY(y + 0.001f, lineHeight, EPS)
                ?: break
            if (nextY <= y + 0.001f) break
            y = nextY
        }
        return null
    }

    /**
     * 在单个 span 上求最大 s。x/y 固定，只缩不放。
     * 约束：x+w <= min(spanRight, cw) - gap；不与任何已有媒体矩形相交。
     */
    private fun solveOnSpan(
        page: PageLayoutResult,
        spanLeft: Float,
        spanRight: Float,
        mediaX: Float,
        lineTop: Float,
        nw: Float,
        nh: Float,
        cw: Float,
        gap: Float,
        minShortSidePx: Float,
        minLongSidePx: Float
    ): Result? {
        val x = mediaX
        if (!x.isFinite() || x < -EPS || x >= cw) return null
        // 媒体/障碍的 span 右缘已经含 textMediaGap（MediaObstacles 外扩过 gap）；
        // 只有右缘是内容边界时再留一份右侧 gap，避免已有媒体旁重复扣 2 份间距。
        val rightEdge = min(spanRight, cw)
        val rightLimit = if (rightEdge >= cw - 0.5f) rightEdge - gap else rightEdge
        val availW = rightLimit - x
        if (availW <= EPS) return null

        var sMax = min(1f, availW / nw)
        if (sMax <= 0f) return null

        val y = lineTop.coerceAtLeast(0f)
        for (pm in page.media) {
            val b = MediaGeometry.occupancyBox(pm.placement)
            if (b.right <= b.left + EPS || b.bottom <= b.top + EPS) continue
            // 完全在候选行上方/与候选起点不相交：忽略。
            if (b.bottom <= y + EPS) continue
            // 已有媒体整体在 x 左边：任何候选都不会与它相交。
            if (b.right <= x + EPS) continue

            // 非相交条件二选一：横向分离（w <= b.left - x）或纵向分离（h <= b.top - y）。
            val sHoriz = if (b.left > x + EPS) (b.left - x) / nw else null
            val sVert = if (b.top > y + EPS) (b.top - y) / nh else null
            val bound = when {
                sHoriz != null && sVert != null -> max(sHoriz, sVert)
                sHoriz != null -> sHoriz
                sVert != null -> sVert
                else -> 0f // 既有媒体覆盖了当前 x 且从行顶向下延伸：本 span 无解
            }
            if (bound <= 0f) return null
            if (bound < sMax) sMax = bound
            if (sMax <= 0f) return null
        }

        val w = nw * sMax
        val h = nh * sMax
        if (w <= EPS || h <= EPS) return null
        val shortSide = min(w, h)
        val longSide = max(w, h)
        if ((minShortSidePx > 0f && shortSide < minShortSidePx) ||
            (minLongSidePx > 0f && longSide < minLongSidePx)) return null
        if (x + w > cw + 0.05f) return null
        return Result(
            x = x,
            y = y,
            width = w,
            height = h,
            scale = sMax,
            spanLeft = spanLeft,
            spanRight = spanRight
        )
    }

    /**
     * 插媒体后由 core 返回目标光标槽（纯几何，不依赖 View / hitTest / __empty 命名）。
     * 优先媒体右侧区域的真实文字行行首；否则该区域为空时返回该区域左缘的虚拟光标
     * （支持尾部窄缝/零宽 caretOnly 槽）；没有右侧区域（满宽媒体等）返回 null，由调用方回退原光标。
     */
    fun caretAfterMedia(page: PageLayoutResult, mediaId: BlockId): CaretPosition? {
        val pm = page.media.firstOrNull { it.blockId == mediaId } ?: return null
        val pl = pm.placement
        val mediaRight = pl.x + pl.occupancyWidth
        val baseLine = page.baseLineHeight.coerceAtLeast(1f)
        val probeY = (pl.y + minOf(pl.occupancyHeight * 0.5f, baseLine * 0.5f))
            .coerceAtLeast(pl.y + 0.5f)
        val candidates = page.streams.filter { st ->
            val r = st.region
            r.x0 >= mediaRight - 0.5f &&
                r.coversY(probeY) &&
                (r.caretOnly || r.x1 > r.x0 + 0.01f)
        }.sortedBy { it.region.x0 }

        for (st in candidates) {
            val r = st.region
            val lineAt = st.lines.firstOrNull { l ->
                probeY >= l.y - 0.5f && probeY < l.bottom &&
                    (l.x1 > mediaRight - 0.5f || l.glyphs.isEmpty())
            }
            if (lineAt != null) {
                return CaretPosition(
                    pageIndex = page.pageIndex,
                    streamId = st.streamId,
                    blockId = lineAt.blockId,
                    offsetInBlock = lineAt.startOffset,
                    affinity = CaretAffinity.UPSTREAM,
                    rowHint = lineAt.rowIndex
                )
            }
            if (st.lines.isNotEmpty()) continue

            val slotY = max(r.y0.coerceAtLeast(0f), pl.y.coerceAtLeast(0f))
            val spans = r.geometry.spansAt(probeY)
                .ifEmpty { r.geometry.spansAt(slotY) }
                .filter { it.x0 >= mediaRight - 0.5f }
            val span = spans.minByOrNull { it.x0 }
            val vx = span?.x0 ?: max(r.x0, mediaRight)
            return CaretPosition(
                pageIndex = page.pageIndex,
                streamId = st.streamId,
                blockId = null,
                offsetInBlock = 0,
                affinity = CaretAffinity.DOWNSTREAM,
                rowHint = -1,
                virtualY = slotY,
                virtualRowIndex = -1,
                virtualX = vx
            )
        }
        return null
    }

    private fun spansForLine(
        region: TextRegion,
        y: Float,
        lineHeight: Float,
        allowFallbackToTop: Boolean
    ): List<XSpan> {
        val band = region.geometry.spansForBand(y, y + lineHeight.coerceAtLeast(EPS))
        val usable = band.filter { it.width > EPS }
        if (usable.isNotEmpty()) return usable
        val at = region.geometry.spansAt(y).filter { it.width > EPS }
        if (at.isNotEmpty()) return at
        if (!allowFallbackToTop) return emptyList()
        return region.geometry.spansAt(region.y0.coerceAtLeast(0f)).filter { it.width > EPS }
    }

    private fun chooseSpan(spans: List<XSpan>, preferredX: Float): XSpan {
        val containing = spans.firstOrNull { preferredX >= it.x0 - 0.5f && preferredX <= it.x1 + 0.5f }
        if (containing != null) return containing
        return spans.minByOrNull { s ->
            when {
                preferredX < s.x0 -> s.x0 - preferredX
                preferredX > s.x1 -> preferredX - s.x1
                else -> 0f
            }
        } ?: spans.first()
    }

    private fun findLine(
        page: PageLayoutResult,
        geo: com.sideroca.shinian.core.layout.CaretGeometry,
        caret: CaretPosition
    ): LineBox? {
        val candidates = page.streams.asSequence().flatMap { it.lines.asSequence() }
            .filter { it.streamId == geo.streamId && it.rowIndex == geo.rowIndex }
            .toList()
        if (candidates.size <= 1) return candidates.firstOrNull()
        return candidates.firstOrNull { l ->
            (geo.blockId == null || l.blockId == geo.blockId) &&
                geo.offsetInBlock >= l.startOffset && geo.offsetInBlock <= l.endOffset
        } ?: candidates.firstOrNull()
    }
}
