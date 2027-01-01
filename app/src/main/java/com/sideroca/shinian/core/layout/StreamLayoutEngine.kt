package com.sideroca.shinian.core.layout

import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.StreamId
import com.sideroca.shinian.core.model.TextBlock
import com.sideroca.shinian.core.model.TextStyle
import kotlin.math.max
import kotlin.math.min

/**
 * 单条文字流的排版：完全独立，不知道其他流的存在。
 * 输入是本流要写的段落片段；输出视觉行 + 放不下的片段（由上层交给回退流）。
 */
/** 独占空段的块级媒体：空段本身由媒体占用，后续段落从媒体底部+间距之后开始。 */
internal data class BlockMediaBreak(
    val blockId: com.sideroca.shinian.core.model.BlockId,
    val anchorOffset: Int,
    val bottomY: Float,
    val gap: Float
)

internal object StreamLayoutEngine {

    private const val MAX_INFINITY_HALF = Float.MAX_VALUE / 2f

    fun layout(
        article: Article,
        streamId: StreamId,
        region: TextRegion,
        fragments: List<TextFragment>,
        initialMinY: Float?,
        cfg: StreamLayoutConfig,
        measurer: TextMeasurer,
        blockMediaBreaks: List<BlockMediaBreak> = emptyList()
    ): StreamLayoutResult {
        // 默认总开关：旧矩形路径完全沿用旧实现，保证旧笔记逐行逐坐标不变。
        // simpleFlow 使用 RegionGeometry 路径（横向区域固定 x 范围向下，按障碍跳过遮挡）。
        if (cfg.layoutMode == LayoutMode.LEGACY_RECT && !cfg.simpleFlow) {
            return layoutLegacy(article, streamId, region, fragments, initialMinY, cfg, measurer)
        }
        return layoutGeometry(article, streamId, region, fragments, initialMinY, cfg, measurer, blockMediaBreaks)
    }

    private fun layoutLegacy(
        article: Article,
        streamId: StreamId,
        region: TextRegion,
        fragments: List<TextFragment>,
        initialMinY: Float?,
        cfg: StreamLayoutConfig,
        measurer: TextMeasurer
    ): StreamLayoutResult {
        if (fragments.isEmpty()) {
            return StreamLayoutResult(streamId, region, emptyList())
        }
        val base = measurer.base(cfg.baseFontPx)
        val shaper = StreamLineShaper(cfg, measurer)
        val baseHeight = ((base.descent - base.ascent) * cfg.lineSpacingMultiplier + cfg.lineSpacingExtra)
            .coerceAtLeast(1f)
        var y = max(region.y0, initialMinY ?: region.y0)
        val lines = ArrayList<LineBox>()
        val notes = ArrayList<String>()
        var rowIndex = 0
        var fi = 0
        var pending: List<TextFragment> = emptyList()
        var pendingMinY: Float? = null
        var stopped = false
        var guard = 0

        fun canStartLine(atY: Float): Boolean =
            region.y1 >= MAX_INFINITY_HALF || atY < region.y1 - 0.5f

        fun remainingFrom(index: Int, currentOff: Int, inclusiveCurrent: Boolean): List<TextFragment> {
            val out = ArrayList<TextFragment>()
            if (index < fragments.size) {
                val f = fragments[index]
                if (inclusiveCurrent) {
                    val s = currentOff.coerceIn(f.start, f.end)
                    if (s < f.end || (f.start == f.end && inclusiveCurrent && currentOff <= f.end)) {
                        out.add(TextFragment(f.blockId, s, f.end))
                    }
                }
                for (j in (if (inclusiveCurrent) index + 1 else index) until fragments.size) {
                    out.add(fragments[j])
                }
            }
            return out
        }

        while (fi < fragments.size && !stopped && guard++ < 100_000) {
            val frag = fragments[fi]
            val block = article.blocks[frag.blockId] as? TextBlock
            if (block == null) {
                notes.add("文字流 ${streamId.value} 引用了非文字块：${frag.blockId.value}")
                fi++
                continue
            }
            if (frag.start < 0 || frag.end > block.text.length || frag.start > frag.end) {
                notes.add("文字流 ${streamId.value} 片段越界：${frag.blockId.value} ${frag.start}..${frag.end}")
                fi++
                continue
            }

            // 空段落（包括刚回车出的空行）：仍占一个视觉行，供光标站立。
            if (frag.start == frag.end) {
                if (!canStartLine(y)) {
                    pending = remainingFrom(fi, frag.start, true)
                    pendingMinY = y
                    stopped = true
                    break
                }
                val h = baseHeight
                val baseline = y - base.ascent
                val bottom = y + h
                val soft = region.y1 < MAX_INFINITY_HALF && bottom > region.y1 + 0.01f
                lines.add(
                    LineBox(
                        pageIndex = -1,
                        streamId = streamId,
                        rowIndex = rowIndex++,
                        x0 = region.x0,
                        x1 = region.x1,
                        y = y,
                        height = h,
                        baseline = baseline,
                        glyphs = emptyList(),
                        blockId = frag.blockId,
                        startOffset = frag.start,
                        endOffset = frag.end,
                        softOverflow = soft,
                        quoteIndent = 0f,
                        isGhost = true
                    )
                )
                y = bottom
                if (soft) {
                    pending = if (fi + 1 < fragments.size) fragments.subList(fi + 1, fragments.size).toList() else emptyList()
                    pendingMinY = y
                    stopped = true
                    break
                }
                fi++
                continue
            }

            var off = frag.start
            while (off < frag.end && !stopped) {
                if (!canStartLine(y)) {
                    pending = remainingFrom(fi, off, true)
                    pendingMinY = y
                    stopped = true
                    break
                }
                val lineStart = off
                val style0 = styleAt(block, off)
                val left = max(region.x0, style0.quoteIndent)
                val shaped = shaper.shapeLine(block, frag, lineStart, left, region)
                val glyphs = shaped.glyphs
                off = shaped.off
                val ascent = shaped.ascent
                val descent = shaped.descent
                // 段距挂在每段最后一条视觉行的行尾（样式来自本行末尾字符），负值不能压过字形本身高度。
                val paraGap = if (off >= frag.end && off > lineStart) {
                    styleAt(block, (off - 1).coerceAtLeast(lineStart)).paragraphGapPx
                } else 0f
                val natural = (descent - ascent).coerceAtLeast(1f)
                val h = ((descent - ascent) * cfg.lineSpacingMultiplier + cfg.lineSpacingExtra + paraGap)
                    .coerceAtLeast(natural)
                val baseline = y - ascent
                val bottom = y + h
                val soft = region.y1 < MAX_INFINITY_HALF && bottom > region.y1 + 0.01f
                lines.add(
                    LineBox(
                        pageIndex = -1,
                        streamId = streamId,
                        rowIndex = rowIndex++,
                        x0 = left,
                        x1 = region.x1,
                        y = y,
                        height = h,
                        baseline = baseline,
                        glyphs = glyphs,
                        blockId = block.id,
                        startOffset = lineStart,
                        endOffset = off,
                        softOverflow = soft,
                        quoteIndent = left - region.x0,
                        isGhost = false
                    )
                )
                y = bottom

                if (soft) {
                    val rem = ArrayList<TextFragment>()
                    if (off < frag.end) rem.add(TextFragment(frag.blockId, off, frag.end))
                    for (j in fi + 1 until fragments.size) rem.add(fragments[j])
                    pending = rem
                    pendingMinY = y
                    stopped = true
                    break
                }
            }
            if (stopped) break
            fi++
        }

        if (guard >= 100_000) notes.add("文字流 ${streamId.value} 行数保护触发")
        return StreamLayoutResult(
            streamId = streamId,
            region = region,
            lines = lines.map { it.copy(pageIndex = 0) },
            pending = pending,
            pendingMinY = pendingMinY,
            notes = notes
        )
    }

    /**
     * 新几何排版路径（POLYGON_V1/V2）：
     * - 每行通过 RegionGeometry 查询 [y, y+h] 可用 span；
     * - 行高按本行实际字形/字号计算，可用小数 y/height，不做整数取整；
     * - 无可用 span 时尝试 nextStartY 连续推进，否则交给 pending/fallback；
     * - 保持与旧路径相同的字符消费、段距、软越界与文字守恒语义。
     */
    private fun layoutGeometry(
        article: Article,
        streamId: StreamId,
        region: TextRegion,
        fragments: List<TextFragment>,
        initialMinY: Float?,
        cfg: StreamLayoutConfig,
        measurer: TextMeasurer,
        blockMediaBreaks: List<BlockMediaBreak>
    ): StreamLayoutResult {
        if (fragments.isEmpty()) {
            return StreamLayoutResult(streamId, region, emptyList())
        }
        val base = measurer.base(cfg.baseFontPx)
        val shaper = StreamLineShaper(cfg, measurer)
        val baseHeight = ((base.descent - base.ascent) * cfg.lineSpacingMultiplier + cfg.lineSpacingExtra)
            .coerceAtLeast(1f)
        var y = max(region.y0, initialMinY ?: region.y0)
        val lines = ArrayList<LineBox>()
        val notes = ArrayList<String>()
        var rowIndex = 0
        var fi = 0
        var pending: List<TextFragment> = emptyList()
        var pendingMinY: Float? = null
        var stopped = false
        var guard = 0
        val minW = cfg.minTextWidth.coerceAtLeast(0.01f)
        var lastSpan: XSpan? = null

        fun canStartLine(atY: Float): Boolean = region.geometry.canStartLine(atY)

        fun remainingFrom(index: Int, currentOff: Int, inclusiveCurrent: Boolean): List<TextFragment> {
            val out = ArrayList<TextFragment>()
            if (index < fragments.size) {
                val f = fragments[index]
                if (inclusiveCurrent) {
                    val s = currentOff.coerceIn(f.start, f.end)
                    if (s < f.end || (f.start == f.end && inclusiveCurrent && currentOff <= f.end)) {
                        out.add(TextFragment(f.blockId, s, f.end))
                    }
                }
                for (j in (if (inclusiveCurrent) index + 1 else index) until fragments.size) {
                    out.add(fragments[j])
                }
            }
            return out
        }

        fun chooseSpan(spans: List<XSpan>): XSpan? {
            if (spans.isEmpty()) return null
            val preferredX = lastSpan?.x0
            if (preferredX != null) {
                spans.maxByOrNull { s ->
                    when {
                        // 优先延续上一行的左缘所在 span（LTR 文字不要因为上一行居中而跳到媒体右侧）
                        preferredX >= s.x0 - 0.5f && preferredX <= s.x1 + 0.5f -> 2_000_000f + s.width
                        else -> -kotlin.math.abs(s.x0 - preferredX)
                    }
                }?.let { return it }
            }
            return spans.firstOrNull()
        }

        fun spanFor(yTop: Float, height: Float): XSpan? {
            if (!canStartLine(yTop)) return null
            val spans = region.geometry.spansForBand(yTop, yTop + height.coerceAtLeast(0.01f))
            val usable = if (region.caretOnly) spans else spans.filter { it.width >= minW - 0.01f }
            return chooseSpan(usable)
        }

        fun nextUsableY(fromY: Float, height: Float): Float? {
            val next = region.geometry.nextStartY(fromY, height, minW) ?: return null
            return if (next > fromY + 0.001f) next else null
        }

        fun computeLineHeight(
            shapedAscent: Float,
            shapedDescent: Float,
            off: Int,
            frag: TextFragment,
            block: TextBlock,
            lineStart: Int
        ): Float {
            val paraGap = if (off >= frag.end && off > lineStart) {
                styleAt(block, (off - 1).coerceAtLeast(lineStart)).paragraphGapPx
            } else 0f
            val natural = (shapedDescent - shapedAscent).coerceAtLeast(1f)
            return ((shapedDescent - shapedAscent) * cfg.lineSpacingMultiplier +
                cfg.lineSpacingExtra + paraGap).coerceAtLeast(natural)
        }

        while (fi < fragments.size && !stopped && guard++ < 100_000) {
            val frag = fragments[fi]
            val block = article.blocks[frag.blockId] as? TextBlock
            if (block == null) {
                notes.add("文字流 ${streamId.value} 引用了非文字块：${frag.blockId.value}")
                fi++
                continue
            }
            if (frag.start < 0 || frag.end > block.text.length || frag.start > frag.end) {
                notes.add("文字流 ${streamId.value} 片段越界：${frag.blockId.value} ${frag.start}..${frag.end}")
                fi++
                continue
            }

            // 空段落（包括刚回车出的空行）：仍占一个视觉行，供光标站立。
            if (frag.start == frag.end) {
                val brk = blockMediaBreaks.firstOrNull { it.blockId == block.id && it.anchorOffset == frag.start }
                if (brk != null) {
                    // 块级媒体独占这个空段：跳过空行本身，后续段落直接从媒体底部+间距开始（不再绕到视频右侧顶部）。
                    y = maxOf(y, brk.bottomY + brk.gap.coerceAtLeast(0f))
                    fi++
                    continue
                }
                var span: XSpan? = spanFor(y, baseHeight)
                var advanceTries = 0
                while (span == null && advanceTries++ < 64) {
                    val nextY = nextUsableY(y, baseHeight)
                    if (nextY == null) break
                    y = nextY
                    span = spanFor(y, baseHeight)
                }
                if (!canStartLine(y)) {
                    pending = remainingFrom(fi, frag.start, true)
                    pendingMinY = y
                    stopped = true
                    break
                }
                if (span == null) {
                    if (region.caretOnly) span = XSpan(region.x0, region.x1) else {
                        pending = remainingFrom(fi, frag.start, true)
                        pendingMinY = y
                        stopped = true
                        break
                    }
                }
                // 空行按该处样式字号算行高（同带不同字号时不被基准行高钉死）。
                val st = styleAt(block, (frag.start - 1).coerceAtLeast(0).coerceAtMost(block.text.length))
                val fs = cfg.baseFontPx * st.fontScale.coerceAtLeast(0.01f)
                val em = if (fs == cfg.baseFontPx) base else measurer.base(fs)
                val natural = (em.descent - em.ascent).coerceAtLeast(1f)
                val h = ((em.descent - em.ascent) * cfg.lineSpacingMultiplier + cfg.lineSpacingExtra)
                    .coerceAtLeast(natural)
                val baseline = y - em.ascent
                val bottom = y + h
                val soft = region.y1 < MAX_INFINITY_HALF && bottom > region.y1 + 0.01f
                lines.add(
                    LineBox(
                        pageIndex = -1,
                        streamId = streamId,
                        rowIndex = rowIndex++,
                        x0 = span!!.x0,
                        x1 = span.x1,
                        y = y,
                        height = h,
                        baseline = baseline,
                        glyphs = emptyList(),
                        blockId = frag.blockId,
                        startOffset = frag.start,
                        endOffset = frag.end,
                        softOverflow = soft,
                        quoteIndent = 0f,
                        isGhost = true,
                        regionKey = region.key
                    )
                )
                lastSpan = span
                y = bottom
                if (soft) {
                    pending = if (fi + 1 < fragments.size) fragments.subList(fi + 1, fragments.size).toList() else emptyList()
                    pendingMinY = y
                    stopped = true
                    break
                }
                fi++
                continue
            }

            var off = frag.start
            while (off < frag.end && !stopped) {
                if (!canStartLine(y)) {
                    pending = remainingFrom(fi, off, true)
                    pendingMinY = y
                    stopped = true
                    break
                }
                val lineStart = off
                val style0 = styleAt(block, off)
                var span: XSpan? = spanFor(y, baseHeight)
                var advanceTries = 0
                while (span == null && advanceTries++ < 64) {
                    val nextY = nextUsableY(y, baseHeight)
                    if (nextY == null) break
                    y = nextY
                    span = spanFor(y, baseHeight)
                }
                if (!canStartLine(y)) {
                    pending = remainingFrom(fi, off, true)
                    pendingMinY = y
                    stopped = true
                    break
                }
                if (span == null) {
                    pending = remainingFrom(fi, off, true)
                    pendingMinY = y
                    stopped = true
                    break
                }
                var chosen: XSpan = span
                var left = max(chosen.x0, style0.quoteIndent)
                var shaped = shaper.shapeLine(
                    block, frag, lineStart, left, chosen.x1,
                    contentRightEdge = chosen.x1 >= cfg.contentWidth - 0.5f
                )
                var h = computeLineHeight(shaped.ascent, shaped.descent, shaped.off, frag, block, lineStart)
                // 行高取决于行内实际字号；若高度变化会改变该 y 带的可用 span，则用实际高度重查并最多重排两次。
                var refine = 0
                while (refine++ < 2) {
                    val newSpan = spanFor(y, h)
                    if (newSpan == null) break
                    if (newSpan.x0 == chosen.x0 && newSpan.x1 == chosen.x1) break
                    chosen = newSpan
                    left = max(chosen.x0, style0.quoteIndent)
                    shaped = shaper.shapeLine(
                        block, frag, lineStart, left, chosen.x1,
                        contentRightEdge = chosen.x1 >= cfg.contentWidth - 0.5f
                    )
                    h = computeLineHeight(shaped.ascent, shaped.descent, shaped.off, frag, block, lineStart)
                }
                val glyphs = shaped.glyphs
                off = shaped.off
                if (off <= lineStart) {
                    // 理论上 shapeLine 有强制推进；防止异常死循环。
                    pending = remainingFrom(fi, lineStart, true)
                    pendingMinY = y
                    stopped = true
                    break
                }
                val baseline = y - shaped.ascent
                val bottom = y + h
                val soft = region.y1 < MAX_INFINITY_HALF && bottom > region.y1 + 0.01f
                lines.add(
                    LineBox(
                        pageIndex = -1,
                        streamId = streamId,
                        rowIndex = rowIndex++,
                        x0 = left,
                        x1 = chosen.x1,
                        y = y,
                        height = h,
                        baseline = baseline,
                        glyphs = glyphs,
                        blockId = block.id,
                        startOffset = lineStart,
                        endOffset = off,
                        softOverflow = soft,
                        quoteIndent = left - chosen.x0,
                        isGhost = false,
                        regionKey = region.key
                    )
                )
                lastSpan = chosen
                y = bottom
                if (soft) {
                    val rem = ArrayList<TextFragment>()
                    if (off < frag.end) rem.add(TextFragment(frag.blockId, off, frag.end))
                    for (j in fi + 1 until fragments.size) rem.add(fragments[j])
                    pending = rem
                    pendingMinY = y
                    stopped = true
                    break
                }
            }
            if (stopped) break
            fi++
        }

        if (guard >= 100_000) notes.add("文字流 ${streamId.value} 行数保护触发")
        return StreamLayoutResult(
            streamId = streamId,
            region = region,
            lines = lines.map { it.copy(pageIndex = 0) },
            pending = pending,
            pendingMinY = pendingMinY,
            notes = notes
        )
    }

    private fun styleAt(block: TextBlock, off: Int): TextStyle {
        var result = TextStyle()
        // 多 span 可重叠（旧笔记里粗体+字号+颜色是分开的条目）；按字段合并。
        for (span in block.spans) {
            if (off >= span.start && off < span.end) result = result.merged(span.style)
        }
        return result
    }
}
