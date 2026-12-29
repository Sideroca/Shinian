package com.sideroca.shinian.core.layout

import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.GlyphAdjust
import com.sideroca.shinian.core.model.MediaPlacement
import com.sideroca.shinian.core.model.StreamId
import com.sideroca.shinian.core.model.TextStyle
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max

/** 排版配置（页内本地单位）。Android 层把 dp/px 换算后传入，核心不依赖屏幕。 */
data class StreamLayoutConfig(
    val contentWidth: Float,
    val baseFontPx: Float,
    val lineSpacingMultiplier: Float = 1f,
    val lineSpacingExtra: Float = 0f,
    val textMediaGapPx: Float = baseFontPx * 0.25f,
    val minTextWidth: Float = baseFontPx * 0.7f,
    /** 媒体下方整行区与媒体底边的额外留白（默认等于行距额外量）。 */
    val mediaVerticalPad: Float = lineSpacingExtra,
    /** 全局：行首闭合标点自动回挂到上一行（默认开；按钮状态机控制）。 */
    val punctuationHangEnabled: Boolean = true,
    /** 全局默认字符微调（用户未单独设置的字使用；null=无）。 */
    val defaultGlyphAdjust: GlyphAdjust? = null
) {
    init {
        require(contentWidth > 0f) { "contentWidth must > 0" }
        require(baseFontPx > 0f) { "baseFontPx must > 0" }
    }
}

data class TextMetrics(val width: Float, val ascent: Float, val descent: Float)

/** 纯文字测量接口；正式 Android 实现放在渲染适配层，核心测试用固定字体测量。 */
interface TextMeasurer {
    fun base(fontSizePx: Float): TextMetrics
    /** codePoint 可能来自代理对；返回宽度与上下行高（ascent 为负）。 */
    fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle): TextMetrics
}

data class GlyphBox(
    val blockId: BlockId,
    val from: Int,
    val to: Int,
    val x: Float,
    val width: Float,
    val ascent: Float,
    val descent: Float,
    val inlineObjectId: BlockId? = null,
    /** 字形上下偏移（px），只影响绘制与命中盒，不撑行高/不改换行。 */
    val baselineShiftY: Float = 0f
)

/** 一个视觉行。它引用原文块和字符范围，不复制文字。 */
data class LineBox(
    val pageIndex: Int,
    val streamId: StreamId,
    val rowIndex: Int,
    val x0: Float,
    val x1: Float,
    val y: Float,
    val height: Float,
    val baseline: Float,
    val glyphs: List<GlyphBox>,
    val blockId: BlockId,
    val startOffset: Int,
    val endOffset: Int,
    val softOverflow: Boolean = false,
    val quoteIndent: Float = 0f,
    val isGhost: Boolean = false
) {
    val bottom: Float get() = y + height
}

/** 排版中还没放下的段落片段（已消费到原文中间时保留 from..to）。 */
data class TextFragment(
    val blockId: BlockId,
    val start: Int,
    val end: Int
)

data class StreamLayoutResult(
    val streamId: StreamId,
    val region: TextRegion,
    val lines: List<LineBox>,
    /** 本流当前放不下、已交给回退流的片段；保留用于诊断。 */
    val pending: List<TextFragment> = emptyList(),
    val pendingMinY: Float? = null,
    val notes: List<String> = emptyList()
) {
    val contentBottom: Float get() = lines.lastOrNull()?.bottom ?: region.y0
}

data class PageMedia(
    val blockId: BlockId,
    val placement: MediaPlacement
)

enum class CaretAffinity { UPSTREAM, DOWNSTREAM }

/**
 * 完整光标位置：不是全局 offset。
 * 空区域/空行时 blockId=null，virtualY/virtualRowIndex 记下点击出的写作行。
 */
data class CaretPosition(
    val pageIndex: Int,
    val streamId: StreamId,
    val blockId: BlockId?,
    val offsetInBlock: Int,
    val affinity: CaretAffinity = CaretAffinity.DOWNSTREAM,
    val rowHint: Int = -1,
    val virtualY: Float? = null,
    val virtualRowIndex: Int = -1
) {
    val isVirtual: Boolean get() = blockId == null && virtualY != null
}

data class CaretGeometry(
    val pageIndex: Int,
    val streamId: StreamId,
    val x: Float,
    val top: Float,
    val bottom: Float,
    val rowIndex: Int,
    val blockId: BlockId?,
    val offsetInBlock: Int,
    val isVirtual: Boolean
)

sealed interface PageHit {
    data class Caret(val position: CaretPosition) : PageHit
    data class Media(
        val blockId: BlockId,
        val placement: MediaPlacement,
        val before: Boolean
    ) : PageHit
    data object None : PageHit
}

/** 一页的排版结果（计算结果，不持久化）。 */
class PageLayoutResult(
    val pageIndex: Int,
    val config: StreamLayoutConfig,
    val regions: List<TextRegion>,
    val streams: List<StreamLayoutResult>,
    val media: List<PageMedia>,
    val issues: List<String>,
    val baseMetrics: TextMetrics
) {
    val baseLineHeight: Float =
        ((baseMetrics.descent - baseMetrics.ascent) * config.lineSpacingMultiplier + config.lineSpacingExtra)
            .coerceAtLeast(1f)

    fun stream(id: StreamId): StreamLayoutResult? = streams.firstOrNull { it.streamId == id }

    /**
     * 某文字块/字符位置的所有视觉光标槽（可能多个：自动换行边界等）。
     * 注意：文字块可能因软越界/回退流被排到另一条流（例如左流→媒体下方整行流），
     * 所以按 blockId 在全页所有流里找行，而不是只查 CaretPosition 原来的 streamId。
     */
    fun caretSlots(streamId: StreamId, blockId: BlockId, offset: Int): List<CaretGeometry> {
        val out = ArrayList<CaretGeometry>()
        val candidateStreams = streams
        for (s in candidateStreams) for (line in s.lines) {
            if (line.blockId != blockId) continue
            if (offset < line.startOffset || offset > line.endOffset) continue
            var x: Float
            var m: TextMetrics
            val glyphs = line.glyphs
            if (glyphs.isEmpty()) {
                x = line.x0
                m = baseMetrics
            } else {
                var found = false
                x = glyphs.last().x + glyphs.last().width
                m = TextMetrics(0f, glyphs.last().ascent, glyphs.last().descent)
                for (g in glyphs) {
                    if (offset < g.from) {
                        x = g.x
                        m = TextMetrics(0f, g.ascent, g.descent)
                        found = true
                        break
                    }
                    if (offset >= g.from && offset <= g.to) {
                        x = when {
                            offset <= g.from -> g.x
                            offset >= g.to -> g.x + g.width
                            g.to - g.from <= 1 -> if (offset == g.from) g.x else g.x + g.width
                            else -> g.x + g.width * (offset - g.from) / (g.to - g.from).toFloat()
                        }
                        m = TextMetrics(0f, g.ascent, g.descent)
                        found = true
                        break
                    }
                }
                if (!found) {
                    val last = glyphs.last()
                    x = last.x + last.width
                    m = TextMetrics(0f, last.ascent, last.descent)
                }
            }
            var top = line.baseline + m.ascent
            var bottom = line.baseline + m.descent
            if (top < line.y) top = line.y
            if (bottom > line.bottom) bottom = line.bottom
            if (bottom <= top) bottom = top + 1f
            out.add(
                CaretGeometry(
                    pageIndex = pageIndex,
                    streamId = line.streamId,
                    x = x,
                    top = top,
                    bottom = bottom,
                    rowIndex = line.rowIndex,
                    blockId = blockId,
                    offsetInBlock = offset,
                    isVirtual = false
                )
            )
        }
        return out
    }

    /**
     * 把完整光标位置解析成视觉几何。
     * 同一字符位置多槽时按 rowHint 选；没有行提示时按前后倾向选最前/最后槽，不再靠横坐标猜。
     */
    fun resolveCaret(position: CaretPosition): CaretGeometry? {
        if (position.pageIndex != pageIndex) return null
        val s = stream(position.streamId)
        if (position.blockId == null) {
            if (s == null) return null
            val vy = position.virtualY ?: return null
            val top = max(vy, s.region.y0)
            return CaretGeometry(
                pageIndex = pageIndex,
                streamId = position.streamId,
                x = s.region.x0,
                top = top,
                bottom = top + baseLineHeight,
                rowIndex = position.virtualRowIndex,
                blockId = null,
                offsetInBlock = 0,
                isVirtual = true
            )
        }
        val slots = caretSlots(position.streamId, position.blockId, position.offsetInBlock)
        if (slots.isEmpty()) return null
        if (position.rowHint >= 0) {
            slots.firstOrNull { it.rowIndex == position.rowHint }?.let { return it }
        }
        val sorted = slots.sortedBy { it.rowIndex }
        return if (position.affinity == CaretAffinity.UPSTREAM) sorted.first() else sorted.last()
    }

    /**
     * 统一点击命中：
     * 1) 媒体矩形优先；
     * 2) 已有文字行：精确到字间；空白行/空流：保持点击高度，x 归到该流左边界；
     * 3) 返回完整光标位置或媒体命中，绝不只返回一个 offset。
     */
    fun hitTest(x: Float, y: Float): PageHit {
        // 先命中后绘制（视觉上在最上层）的媒体，重叠时点击/长按符合直觉。
        for (m in media.asReversed()) {
            val pl = m.placement
            val hit = if (pl.rotationDeg == 0f) {
                x >= pl.x - 0.01f && x <= pl.x + pl.width + 0.01f &&
                    y >= pl.y - 0.01f && y <= pl.y + pl.height + 0.01f
            } else {
                val rad = Math.toRadians(-pl.rotationDeg.toDouble())
                val c = kotlin.math.cos(rad).toFloat()
                val s = kotlin.math.sin(rad).toFloat()
                val dx = x - (pl.x + pl.width / 2f)
                val dy = y - (pl.y + pl.height / 2f)
                val lx = dx * c - dy * s
                val ly = dx * s + dy * c
                kotlin.math.abs(lx) <= pl.width / 2f + 0.01f && kotlin.math.abs(ly) <= pl.height / 2f + 0.01f
            }
            if (hit) {
                return PageHit.Media(m.blockId, pl, x < pl.x + pl.width / 2f)
            }
        }
        if (streams.isEmpty()) return PageHit.None

        // 有上下偏移的字形可能越出本行 y 区间：先按视觉盒命中它们，再走普通行命中。
        for (st in streams) for (line in st.lines) {
            for (g in line.glyphs) {
                if (g.inlineObjectId != null || kotlin.math.abs(g.baselineShiftY) < 0.01f) continue
                val top = line.baseline + g.ascent + g.baselineShiftY
                val bottom = line.baseline + g.descent + g.baselineShiftY
                if (x >= g.x - 0.01f && x <= g.x + g.width + 0.01f && y >= top - 0.01f && y <= bottom + 0.01f) {
                    val up = x < g.x + g.width / 2f
                    return PageHit.Caret(
                        CaretPosition(
                            pageIndex = pageIndex,
                            streamId = st.streamId,
                            blockId = line.blockId,
                            offsetInBlock = if (up) g.from else g.to,
                            affinity = if (up) CaretAffinity.UPSTREAM else CaretAffinity.DOWNSTREAM,
                            rowHint = line.rowIndex
                        )
                    )
                }
            }
        }

        // 先确定点击所在/最近的文字区域（同一区域可能临时栈式排列多条流，也可能有一条流跨多个区域续排）。
        // 区域集合以 streams 各自认领的 region 为准（含 home 恢复区）；续排出来的区域由合成空流认领，
        // 这样不会因为 computed region 比 home 更大而抢先命中、反而匹配不到 home 里的行。
        val allRegions = streams.map { it.region }.distinct()
        val inBand = allRegions.filter { it.coversY(y) }
        val targetRegion = inBand.minByOrNull { horizontalDistance(x, it) }
            ?: allRegions.minByOrNull { rectDistanceSq(x, y, it) }
            ?: return PageHit.None

        fun lineInRegion(line: LineBox): Boolean =
            line.x1 >= targetRegion.x1 - 0.5f && line.x0 >= targetRegion.x0 - 0.5f &&
                line.y >= targetRegion.y0 - 0.5f &&
                (targetRegion.y1 >= Float.MAX_VALUE / 4f || line.y < targetRegion.y1 - 0.5f)

        val streamLines = streams.mapNotNull { st ->
            val ls = st.lines.filter { lineInRegion(it) }
            if (ls.isEmpty()) null else st to ls
        }
        val lineHit = streamLines.firstNotNullOfOrNull { (st, ls) ->
            ls.firstOrNull { y >= it.y - 0.01f && y < it.bottom }?.let { st to it }
        }
        if (lineHit != null) {
            val (st, line) = lineHit
            if (line.glyphs.isEmpty()) {
                return PageHit.Caret(
                    CaretPosition(
                        pageIndex = pageIndex,
                        streamId = st.streamId,
                        blockId = line.blockId,
                        offsetInBlock = line.startOffset,
                        affinity = CaretAffinity.UPSTREAM,
                        rowHint = line.rowIndex
                    )
                )
            }
            val (off, aff) = offsetAtX(line, x)
            return PageHit.Caret(
                CaretPosition(
                    pageIndex = pageIndex,
                    streamId = st.streamId,
                    blockId = line.blockId,
                    offsetInBlock = off,
                    affinity = aff,
                    rowHint = line.rowIndex
                )
            )
        }

        // 点击区域空白处（非已有文字行）：光标落到点击所在那一行的最左边；
        // 点击在最后一行下方 → 用虚拟光标定位到对应的空白行（以后输入会自然生成新段）；
        // 区域里完全没有文字时 → 区域第 1 行最左。
        val allRegionLines = streamLines.flatMap { (st, ls) -> ls.map { st to it } }
        if (allRegionLines.isEmpty()) {
            val virtualStream = streams.firstOrNull { it.region == targetRegion }
                ?: streams.firstOrNull { it.region.coversY(targetRegion.y0.coerceAtLeast(0f)) }
                ?: streams.firstOrNull()
                ?: return PageHit.None
            return PageHit.Caret(
                CaretPosition(
                    pageIndex = pageIndex,
                    streamId = virtualStream.streamId,
                    blockId = null,
                    offsetInBlock = 0,
                    affinity = CaretAffinity.DOWNSTREAM,
                    rowHint = -1,
                    virtualY = targetRegion.y0.coerceAtLeast(0f),
                    virtualRowIndex = 0
                )
            )
        }
        val firstLinePair = allRegionLines.minByOrNull { it.second.y }
        if (firstLinePair != null && y < firstLinePair.second.y - 0.5f) {
            val (st, line) = firstLinePair
            return PageHit.Caret(
                CaretPosition(
                    pageIndex = pageIndex,
                    streamId = st.streamId,
                    blockId = line.blockId,
                    offsetInBlock = line.startOffset,
                    affinity = CaretAffinity.UPSTREAM,
                    rowHint = line.rowIndex
                )
            )
        }
        val lastLinePair = allRegionLines.maxByOrNull { it.second.bottom } ?: return PageHit.None
        val (lastStream, lastLine) = lastLinePair
        val lineHeight = lastLine.height.coerceAtLeast(1f)
        val extraRows = ((y - lastLine.bottom) / lineHeight).toInt().coerceAtLeast(0)
        val fullStreamLines = streams.firstOrNull { it.streamId == lastStream.streamId }?.lines?.size
            ?: allRegionLines.count { it.first.streamId == lastStream.streamId }
        return PageHit.Caret(
            CaretPosition(
                pageIndex = pageIndex,
                streamId = lastStream.streamId,
                blockId = null,
                offsetInBlock = 0,
                affinity = CaretAffinity.DOWNSTREAM,
                rowHint = -1,
                virtualY = (lastLine.bottom + extraRows * lineHeight).coerceAtLeast(targetRegion.y0),
                virtualRowIndex = fullStreamLines + extraRows
            )
        )
    }

    fun caretForClick(x: Float, y: Float): CaretPosition? =
        (hitTest(x, y) as? PageHit.Caret)?.position

    private fun offsetAtX(line: LineBox, x: Float): Pair<Int, CaretAffinity> {
        val gs = line.glyphs
        if (gs.isEmpty()) return line.startOffset to CaretAffinity.UPSTREAM
        if (x <= gs.first().x) return gs.first().from to CaretAffinity.UPSTREAM
        val last = gs.last()
        if (x >= last.x + last.width) return last.to to CaretAffinity.DOWNSTREAM
        for (i in gs.indices) {
            val g = gs[i]
            if (x >= g.x && x <= g.x + g.width) {
                return if (x < g.x + g.width / 2f) g.from to CaretAffinity.UPSTREAM
                else g.to to CaretAffinity.DOWNSTREAM
            }
            if (i + 1 < gs.size) {
                val n = gs[i + 1]
                if (x > g.x + g.width && x < n.x) return g.to to CaretAffinity.DOWNSTREAM
            }
        }
        return last.to to CaretAffinity.DOWNSTREAM
    }

    private fun horizontalDistance(x: Float, r: TextRegion): Float = when {
        x < r.x0 -> r.x0 - x
        x > r.x1 -> x - r.x1
        else -> 0f
    }

    private fun rectDistanceSq(x: Float, y: Float, r: TextRegion): Float {
        val dx = when {
            x < r.x0 -> r.x0 - x
            x > r.x1 -> x - r.x1
            else -> 0f
        }
        val dy = when {
            y < r.y0 -> r.y0 - y
            y > r.y1 -> y - r.y1
            else -> 0f
        }
        return dx * dx + dy * dy
    }
}
