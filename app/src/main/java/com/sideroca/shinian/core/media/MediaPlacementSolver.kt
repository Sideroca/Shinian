package com.sideroca.shinian.core.media

import com.sideroca.shinian.core.layout.CaretGeometry
import com.sideroca.shinian.core.layout.CaretPosition
import com.sideroca.shinian.core.layout.GlyphBox
import com.sideroca.shinian.core.layout.LayoutMode
import com.sideroca.shinian.core.layout.LineBox
import com.sideroca.shinian.core.layout.MediaOutlines
import com.sideroca.shinian.core.layout.PageLayoutResult
import com.sideroca.shinian.core.layout.XSpan
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.StreamId
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * 媒体插入求解（纯 JVM，唯一规则源）。
 *
 * 规范：docs/媒体面积与插入位置计算规范.md
 * - 先有“有效插入点/视觉行锚点”，没有就拒绝（resolve 返回 null）；
 * - 宽度优先、等比缩放、只向下、贴光标视觉行顶；
 * - 行下方还有文字时高度受行高约束；否则不限高（但仍避开本列下方已有媒体）；
 * - 只有“光标在同一行两个真实字形之间且间距≈0”的推挤特例可以按原尺寸插入；
 * - 不在同高度带横向跳列（旧 MediaFit.fit 的选最宽 gap 逻辑不再参与插入）。
 */
data class MediaInsertionAnchor(
    val lineLeft: Float,
    /** 本行文字右缘（LineBox.x1；短行时可能远小于可写区域右缘）。 */
    val lineRight: Float,
    val lineTop: Float,
    val lineHeight: Float,
    /** 光标语义 x（已解析成 CaretGeometry.x；虚拟/空行通常等于 lineLeft）。 */
    val caretX: Float,
    val isGhostLine: Boolean,
    /** 同一列范围向下是否还有文字行（不含当前行；含回退流/媒体下方整行区）。 */
    val hasTextBelow: Boolean,
    /** 光标是否在同一行两个真实字形之间（且程序判定字距≈0）。 */
    val isBetweenGlyphs: Boolean,
    /** 可写区域/列右缘（region.x1 或 contentWidth）；求解器算右侧可用宽度以它为准，不能用短行文字右缘。 */
    val regionRight: Float = lineRight,
    /** 新几何下本行实际选中的可用区间（旧矩形默认等于 [lineLeft,lineRight]）。 */
    val lineSpan: XSpan? = null,
    /** 本列下方最近已有媒体的顶边 y；null = 无遮挡。 */
    val belowObstacleTop: Float? = null,
    val streamId: StreamId? = null,
    val rowIndex: Int = -1,
    val blockId: BlockId? = null,
    val offsetInBlock: Int = 0
)

/** 有效插入点的上下文：锚点行 + 向下可重试的候选行（按 y 升序）。 */
data class MediaInsertionContext(
    val anchor: MediaInsertionAnchor,
    val below: List<MediaInsertionAnchor> = emptyList()
)

object MediaInsertionAnchorResolver {
    private const val EPS = 0.5f

    /**
     * 把 CaretPosition 解析成“有效插入点”。无光标、无几何、无区域 → null（调用方必须拒绝插入）。
     */
    fun resolve(
        page: PageLayoutResult,
        caret: CaretPosition?,
        contentWidth: Float
    ): MediaInsertionContext? {
        if (caret == null || caret.pageIndex != page.pageIndex) return null
        val cw = contentWidth.coerceAtLeast(1f)
        val geo = page.resolveCaret(caret) ?: return null
        val line = findLine(page, geo)
        val anchor: MediaInsertionAnchor
        if (line != null) {
            anchor = anchorFromLine(page, line, geo.x, cw, caret)
        } else {
            if (!geo.isVirtual) return null
            val region = page.stream(geo.streamId)?.region ?: return null
            val top = max(geo.top, region.y0.coerceAtLeast(0f))
            val h = (geo.bottom - geo.top).coerceAtLeast(page.baseLineHeight).coerceAtLeast(1f)
            var x0 = region.x0.coerceIn(0f, cw)
            var x1 = region.x1.coerceIn(x0, cw)
            var lineSpan: XSpan? = null
            if (page.config.layoutMode != LayoutMode.LEGACY_RECT || page.config.simpleFlow) {
                // 新几何：虚拟插入点按该 y 的真实可用 span（没有则找最近可用 y/span）。
                val spans = region.geometry.spansAt(top).ifEmpty { region.geometry.spansAt(region.y0) }
                val chosen = spans.filter { it.width > EPS }.maxByOrNull { it.width }
                if (chosen != null) {
                    x0 = chosen.x0.coerceIn(0f, cw)
                    x1 = chosen.x1.coerceIn(x0, cw)
                    lineSpan = XSpan(x0, x1)
                }
            }
            if (x1 <= x0 + EPS) return null
            anchor = MediaInsertionAnchor(
                lineLeft = x0, lineRight = x1, lineTop = top, lineHeight = h,
                caretX = x0, isGhostLine = true,
                hasTextBelow = hasTextBelow(page, x0, x1, top, h),
                isBetweenGlyphs = false,
                regionRight = x1,
                lineSpan = lineSpan,
                belowObstacleTop = nearestObstacleTop(page, x0, x1, top + h),
                streamId = geo.streamId, rowIndex = geo.rowIndex,
                blockId = null, offsetInBlock = 0
            )
        }

        // 向下可重试的候选行：同一/相交列、y 在锚点行下方。按 y 升序；不合成重叠在文字上的假行。
        val below = ArrayList<MediaInsertionAnchor>()
        val seen = HashSet<String>()
        for (st in page.streams) {
            for (l in st.lines) {
                if (l.y < anchor.lineTop + anchor.lineHeight - EPS) continue
                if (l.x1 <= anchor.lineLeft + EPS || l.x0 >= anchor.regionRight - EPS) continue
                val key = "${l.streamId.value}:${l.rowIndex}"
                if (!seen.add(key)) continue
                val a = anchorFromLine(page, l, l.x0, cw, null)
                below.add(a)
            }
        }
        below.sortWith(compareBy<MediaInsertionAnchor>({ it.lineTop }, { it.lineLeft }))
        return MediaInsertionContext(anchor, below)
    }

    /** 供 View 层/测试直接构造锚点：由一条已有 LineBox 生成。 */
    internal fun anchorFromLine(
        page: PageLayoutResult,
        line: LineBox,
        caretX: Float,
        contentWidth: Float,
        caret: CaretPosition?
    ): MediaInsertionAnchor {
        val cw = contentWidth.coerceAtLeast(1f)
        val x0 = line.x0.coerceIn(0f, cw)
        val x1 = line.x1.coerceIn(x0, cw)
        val region = page.stream(line.streamId)?.region
        // 行文字右缘（x1）与可写区域右缘分开：短行文字末尾右侧仍有一大片可写空白。
        // 新轮廓几何下，可写右缘取本行 y 带实际可用 span 的右缘（不是整列包络）。
        val regionRight = if (page.config.layoutMode == LayoutMode.LEGACY_RECT && !page.config.simpleFlow) {
            region?.x1?.coerceIn(x0, cw)?.let { maxOf(x1, it) } ?: maxOf(x1, cw)
        } else {
            val spans = region?.geometry?.spansForBand(line.y, line.bottom).orEmpty()
            val containing = spans.firstOrNull { it.x0 <= x0 + 0.5f && it.x1 >= x1 - 0.5f }
                ?: spans.maxByOrNull { s -> max(0f, minOf(s.x1, x1) - maxOf(s.x0, x0)) }
            val edge = containing?.x1 ?: region?.x1 ?: cw
            edge.coerceIn(x0, cw).let { maxOf(x1, it) }
        }
        val ghost = line.glyphs.isEmpty()
        val cx = if (ghost) x0 else caretX.coerceIn(x0, regionRight)
        val h = line.height.coerceAtLeast(1f)
        var between = false
        var off = 0
        if (caret != null && !ghost && caret.blockId == line.blockId &&
            caret.offsetInBlock in line.startOffset..line.endOffset
        ) {
            off = caret.offsetInBlock
            between = isBetweenGlyphs(line, off)
        }
        return MediaInsertionAnchor(
            lineLeft = x0, lineRight = x1, lineTop = line.y, lineHeight = h,
            caretX = cx, isGhostLine = ghost,
            hasTextBelow = hasTextBelow(page, x0, regionRight, line.y, h),
            isBetweenGlyphs = between,
            regionRight = regionRight,
            lineSpan = XSpan(x0, regionRight),
            belowObstacleTop = nearestObstacleTop(page, x0, regionRight, line.y + h),
            streamId = line.streamId, rowIndex = line.rowIndex,
            blockId = line.blockId, offsetInBlock = off
        )
    }

    private fun findLine(page: PageLayoutResult, geo: CaretGeometry): LineBox? {
        val candidates = page.streams.asSequence().flatMap { it.lines.asSequence() }
            .filter { it.streamId == geo.streamId && it.rowIndex == geo.rowIndex }
            .toList()
        if (candidates.size <= 1) return candidates.firstOrNull()
        return candidates.firstOrNull { l ->
            (geo.blockId == null || l.blockId == geo.blockId) &&
                geo.offsetInBlock >= l.startOffset && geo.offsetInBlock <= l.endOffset
        } ?: candidates.firstOrNull()
    }

    /** 同一列范围向下是否还有“会被这块媒体影响”的文字行（有字形）。 */
    private fun hasTextBelow(
        page: PageLayoutResult,
        x0: Float,
        x1: Float,
        top: Float,
        height: Float
    ): Boolean {
        val bottom = top + height
        for (st in page.streams) for (l in st.lines) {
            if (l.glyphs.isEmpty()) continue
            if (l.y < bottom - EPS) continue
            if (l.x1 <= x0 + EPS || l.x0 >= x1 - EPS) continue
            return true
        }
        return false
    }

    /** 本列下方、与候选媒体带相交的最近已有媒体顶边；没有则 null。 */
    private fun nearestObstacleTop(
        page: PageLayoutResult,
        x0: Float,
        x1: Float,
        fromY: Float
    ): Float? {
        var best: Float? = null
        for (pm in page.media) {
            val pl = pm.placement
            // 避让用占位框；新轮廓模式下若该媒体显式开启轮廓，按轮廓顶边近似（保守取轮廓 y 范围与 x 范围相交）。
            if ((page.config.layoutMode != LayoutMode.LEGACY_RECT || page.config.simpleFlow) &&
                pl.layoutContour == com.sideroca.shinian.core.model.LayoutContourMode.OCCUPANCY_SHAPE
            ) {
                val outline = MediaOutlines.fromPlacement(pl, page.config.contentWidth)
                if (outline != null) {
                    if (outline.bounds.x1 <= x0 + EPS || outline.bounds.x0 >= x1 - EPS) continue
                    val top = outline.bounds.y0
                    if (top < fromY - EPS) continue
                    if (best == null || top < best) best = top
                    continue
                }
            }
            if (pl.x + pl.occupancyWidth <= x0 + EPS || pl.x >= x1 - EPS) continue
            if (pl.y < fromY - EPS) continue
            if (best == null || pl.y < best) best = pl.y
        }
        return best
    }

    /**
     * 光标是否在同一行两个“真实字形”之间，且程序字距≈0（≈1px 容差）。
     * 行首/行尾/空行/字形内部/跨行边界都返回 false。
     */
    internal fun isBetweenGlyphs(line: LineBox, offset: Int): Boolean {
        if (line.glyphs.isEmpty()) return false
        var prev: GlyphBox? = null
        var next: GlyphBox? = null
        for (g in line.glyphs) {
            // 回挂标点只视觉挂出行尾，不参与排版宽度/“字间”判定。
            if (g.hang) continue
            if (g.from < offset && offset < g.to) return false
            if (g.to == offset && g.from < g.to) {
                if (prev == null || g.x > prev.x) prev = g
            }
            if (g.from == offset && g.to > g.from) {
                if (next == null || g.x < next.x) next = g
            }
        }
        val p = prev ?: return false
        val n = next ?: return false
        return abs(n.x - (p.x + p.width)) <= 1f
    }
}

object MediaPlacementSolver {
    private const val EPS = 0.01f
    private const val INF = Float.MAX_VALUE / 4f

    sealed interface Result {
        data class Placed(
            val x: Float,
            val y: Float,
            val width: Float,
            val height: Float,
            val scale: Float,
            val usedPush: Boolean
        ) : Result

        /** 本行缩到最小尺寸仍放不下：调用方应取下一行重算（只向下）；无下一行时可用 attempted 保底。 */
        data class NeedsNextLineBelow(val attempted: Placed) : Result
    }

    /**
     * 对单个锚点行求解。纯函数、无 Android 依赖。
     * 输入 anchor 必须来自 resolver（没有有效插入点时 resolver 返回 null）。
     */
    fun fitOnLine(
        anchor: MediaInsertionAnchor,
        naturalWidth: Float,
        naturalHeight: Float,
        contentWidth: Float,
        gap: Float,
        minWidth: Float,
        minHeight: Float,
        allowPush: Boolean = true
    ): Result {
        val cw = contentWidth.coerceAtLeast(1f)
        val nw = naturalWidth.coerceAtLeast(0.01f)
        val nh = naturalHeight.coerceAtLeast(0.01f)
        val lineLeft = anchor.lineLeft.coerceIn(0f, cw)
        val lineRight = anchor.lineRight.coerceIn(lineLeft, cw)
        val regionRight = anchor.regionRight.coerceIn(lineRight, cw)
        val top = anchor.lineTop.coerceAtLeast(0f)
        val lineH = anchor.lineHeight.coerceAtLeast(1f)
        val gapSafe = gap.coerceAtLeast(0f)

        // 唯一例外：光标在同行两个字形之间且字距≈0 → 允许原尺寸（内容宽封顶）并推挤后面的文字
        if (allowPush && anchor.isBetweenGlyphs) {
            val caretX = anchor.caretX.coerceIn(lineLeft, regionRight)
            // 推挤也只能在本行/本横向区域可用右缘内推走文字，不能穿过/盖住右侧已有媒体。
            val maxW = max(0f, minOf(regionRight, cw) - caretX)
            val scale = if (nw <= 0f) 1f else min(1f, maxW / nw)
            val w = nw * scale
            val h = nh * scale
            return Result.Placed(caretX, top, w, h, scale, usedPush = true)
        }

        val atLineStart = anchor.isGhostLine || anchor.caretX <= lineLeft + 0.5f
        val anchorX = if (atLineStart) lineLeft else anchor.caretX.coerceIn(lineLeft, regionRight)
        // anchorX 是“文字结束点 / 行左边界”；非行首时媒体本身还要再让出 gap（文字↔媒体间距）。
        // 右侧可用宽度必须按可写区域右缘算，不能按短行文字右缘（否则短行尾插入会被缩成字大小/掉到下一行）。
        val availW = max(0f, regionRight - anchorX - gapSafe)
        val mediaX = if (atLineStart) lineLeft else (anchorX + gapSafe).coerceAtMost(regionRight)

        // 行下方有文字：只有“空行/行首”才按本行行高限高；
        // 光标在文字行右侧（已有文字让出右侧空间）时允许按自然/下方可用空间放大，不能缩成字大小。
        val capByLineHeight = anchor.hasTextBelow && (anchor.isGhostLine || anchor.caretX <= lineLeft + 0.5f)
        var availH = if (capByLineHeight) lineH else INF
        anchor.belowObstacleTop?.let { obst ->
            availH = min(availH, max(0f, obst - top))
        }

        val scaleW = if (nw <= 0f) 1f else (availW / nw).coerceIn(0f, 1f)
        val scaleH = if (availH >= INF / 2f) 1f else (availH / nh).coerceIn(0f, 1f)
        val scale = min(scaleW, scaleH)
        val w = nw * scale
        val h = nh * scale
        val attempt = Result.Placed(mediaX, top, w, h, scale, usedPush = false)
        if (w <= 0.5f || h <= 0.5f || w < minWidth - EPS || h < minHeight - EPS) {
            return Result.NeedsNextLineBelow(attempt)
        }
        return attempt
    }

    /**
     * 从 anchor 行开始，放不下就只向下找候选行重算；都没有最小尺寸时用第一次尝试保底。
     * 没有有效插入点（context == null）返回 null —— 调用方必须拒绝插入。
     */
    fun solve(
        context: MediaInsertionContext?,
        naturalWidth: Float,
        naturalHeight: Float,
        contentWidth: Float,
        gap: Float,
        minWidth: Float,
        minHeight: Float,
        allowPush: Boolean = true
    ): Result.Placed? {
        if (context == null) return null
        var fallback: Result.Placed? = null
        val lines = listOf(context.anchor) + context.below
        for (a in lines) {
            when (val r = fitOnLine(
                anchor = a, naturalWidth = naturalWidth, naturalHeight = naturalHeight,
                contentWidth = contentWidth, gap = gap, minWidth = minWidth, minHeight = minHeight,
                allowPush = allowPush
            )) {
                is Result.Placed -> return r
                is Result.NeedsNextLineBelow -> if (fallback == null) fallback = r.attempted
            }
        }
        return fallback
    }
}
