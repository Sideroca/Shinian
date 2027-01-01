package com.sideroca.shinian.core.layout

import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.GlyphAdjust
import com.sideroca.shinian.core.model.GlyphDefaults
import com.sideroca.shinian.core.model.MediaGeometry
import com.sideroca.shinian.core.model.MediaPlacement
import com.sideroca.shinian.core.model.StreamId
import com.sideroca.shinian.core.model.TextStyle
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max

/** 排版内核模式：默认 LEGACY_RECT 走旧矩形路径；新模式下启用轮廓/连续几何。 */
enum class LayoutMode { LEGACY_RECT, POLYGON_V1, POLYGON_V2 }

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
    /** 全局默认字符微调（旧接口；一般由 glyphDefaults 按类别决定）。 */
    val defaultGlyphAdjust: GlyphAdjust? = null,
    /** 按字符类别（大写/小写/汉字/数字/中文标点/英文标点/空白/其他）独立的默认间距。 */
    val glyphDefaults: GlyphDefaults = GlyphDefaults.EMPTY,
    /** 总开关：默认 LEGACY_RECT 保持旧矩形路径逐值不变；POLYGON 系列启用新几何。 */
    val layoutMode: LayoutMode = LayoutMode.LEGACY_RECT,
    /** UI「按形状绕排」开关：开启后轮廓模式使用媒体的显示形状（多边形/圆/胶囊），未显式设 layoutContour 也生效。 */
    val useDisplayShapeContour: Boolean = false,
    /**
     * 收敛模式（第三档降级）：编辑器运行时使用。
     * - 排版不再自动回写 stream.home（home 只作列偏好）；
     * - 光标退格/Delete 不再删除块媒体（图片/视频/GIF），媒体只走媒体卡片/选中删除；
     * - 删媒体暂不自动合并文字块/文字流。
     * 默认 false 保持旧行为与旧测试不变；UI 编辑器传 true。
     */
    val simpleFlow: Boolean = false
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
    val baselineShiftY: Float = 0f,
    /** 立体朝向（度）：正=朝用户，负=朝屏幕内，绕字中心水平轴带透视。 */
    val pitchDeg: Float = 0f,
    /** 左右旋转（度）：绕字中心平面内旋转。 */
    val rotationDeg: Float = 0f,
    /**
     * 行尾回挂的闭合标点：只视觉画在本行排版右缘之外，
     * 不计入 wrapX/行宽，不影响下一行/后续区域/媒体避让/行高/光标槽。
     */
    val hang: Boolean = false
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
    val isGhost: Boolean = false,
    /** 同一行可用区间列表里的第几段（当前始终 0；为以后多段预留）。 */
    val spanIndex: Int = 0,
    /** 该行所属区域键；null = 旧矩形路径（hitTest 继续按旧 x0/x1 规则）。 */
    val regionKey: String? = null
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
    val virtualRowIndex: Int = -1,
    /** 虚拟光标的明确视觉 x（如插媒体后右侧槽）；null 时沿用旧的区域左缘/几何回退。 */
    val virtualX: Float? = null,
    /** 手画区域排版派生的光标提示：不落盘；编辑/换行/改字号后重算，失效安全回退 -1。 */
    val flowLineIndex: Int = -1,
    val flowRunIndex: Int = -1,
    /** 若光标在本 run 开头，记录该偏移；输入时据此建立显式 FlowBreak，防止新字回流前一 run。 */
    val flowRunStartOffset: Int = -1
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
    val isVirtual: Boolean,
    /** LineBox.spanIndex（flow 页即 runIndex）：多 run 同行时区分光标属于哪一段。 */
    val spanIndex: Int = 0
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

    /** 当前页是否存在带上下偏移/俯仰/旋转的字形；命中/绘制前先判断，避免每次点击扫全页字形。 */
    val hasShiftedGlyphs: Boolean by lazy(LazyThreadSafetyMode.NONE) {
        streams.any { st ->
            st.lines.any { ln ->
                ln.glyphs.any { g ->
                    abs(g.baselineShiftY) >= 0.01f || abs(g.pitchDeg) >= 0.01f || abs(g.rotationDeg) >= 0.01f
                }
            }
        }
    }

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
                fun hangSlotX(g: GlyphBox): Float =
                    g.x.coerceIn(line.x0, line.x1.coerceAtLeast(line.x0))
                // 同一行内光标高度统一使用整行的字形上下界，不随光标停在标点/Emoji/末字时忽大忽小。
                val lineAscent = glyphs.minOfOrNull { it.ascent } ?: baseMetrics.ascent
                val lineDescent = glyphs.maxOfOrNull { it.descent } ?: baseMetrics.descent
                val lineMetrics = TextMetrics(0f, lineAscent, lineDescent)
                var found = false
                val lastGlyph = glyphs.last()
                x = if (lastGlyph.hang) hangSlotX(lastGlyph) else lastGlyph.x + lastGlyph.width
                m = if (config.simpleFlow) lineMetrics else TextMetrics(0f, lastGlyph.ascent, lastGlyph.descent)
                for (g in glyphs) {
                    if (offset < g.from) {
                        x = if (g.hang) hangSlotX(g) else g.x
                        if (!config.simpleFlow) m = TextMetrics(0f, g.ascent, g.descent)
                        found = true
                        break
                    }
                    if (offset >= g.from && offset <= g.to) {
                        // 回挂标点只视觉挂出、不占排版宽：光标槽收在行排版右缘内，不跟着漂到页边距。
                        x = if (g.hang) hangSlotX(g) else when {
                            offset <= g.from -> g.x
                            offset >= g.to -> g.x + g.width
                            g.to - g.from <= 1 -> if (offset == g.from) g.x else g.x + g.width
                            else -> g.x + g.width * (offset - g.from) / (g.to - g.from).toFloat()
                        }
                        if (!config.simpleFlow) m = TextMetrics(0f, g.ascent, g.descent)
                        found = true
                        break
                    }
                }
                if (!found) {
                    val last = glyphs.last()
                    x = if (last.hang) hangSlotX(last) else last.x + last.width
                    if (!config.simpleFlow) m = TextMetrics(0f, last.ascent, last.descent)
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
                    isVirtual = false,
                    spanIndex = line.spanIndex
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
            // 虚拟光标：旧路径保持 region.x0 / baseLineHeight 完全不变；
            // 新几何按该 y 的真实可用 span 左缘与最近行高解析，保证轮廓/小数行可落点。
            val activeStream = s
                ?: if (config.layoutMode != LayoutMode.LEGACY_RECT) {
                    streams.firstOrNull { it.region.coversY(position.virtualY ?: 0f) }
                        ?: streams.firstOrNull()
                } else null
            if (activeStream == null) return null
            val vy = position.virtualY ?: return null
            val region = activeStream.region
            val top = max(vy, region.y0)
            val explicitX = position.virtualX
            val x = when {
                explicitX != null -> explicitX.coerceIn(0f, config.contentWidth)
                config.layoutMode == LayoutMode.LEGACY_RECT -> region.x0
                else -> region.geometry.spansAt(top).firstOrNull()?.x0 ?: region.x0
            }
            val lineHeight = if (config.layoutMode == LayoutMode.LEGACY_RECT) {
                baseLineHeight
            } else {
                virtualLineHeight(activeStream, top)
            }
            return CaretGeometry(
                pageIndex = pageIndex,
                streamId = activeStream.streamId,
                x = x,
                top = top,
                bottom = top + lineHeight,
                rowIndex = position.virtualRowIndex,
                blockId = null,
                offsetInBlock = 0,
                isVirtual = true
            )
        }
        val slots = caretSlots(position.streamId, position.blockId, position.offsetInBlock)
        if (slots.isEmpty()) return null
        if (position.rowHint >= 0) {
            val rowSlots = slots.filter { it.rowIndex == position.rowHint }
            if (rowSlots.isNotEmpty()) {
                if (position.flowRunIndex >= 0) {
                    rowSlots.firstOrNull { it.spanIndex == position.flowRunIndex }?.let { return it }
                }
                return rowSlots.first()
            }
        }
        if (position.flowRunIndex >= 0) {
            slots.firstOrNull { it.spanIndex == position.flowRunIndex }?.let { return it }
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
        // 媒体在上层：命中按统一 footprint 真实轮廓，空角/凹口/洞不算媒体（落到文字）。
        for (m in media.asReversed()) {
            val pl = m.placement
            if (MediaGeometry.footprintContains(pl, x, y)) {
                val occCenterX = pl.x + pl.occupancyWidth / 2f
                return PageHit.Media(m.blockId, pl, x < occCenterX)
            }
        }
        if (streams.isEmpty()) return PageHit.None

        // 有上下偏移的字形可能越出本行 y 区间：先按 PageVisualMap 的视觉盒命中它们，再走普通行命中。
        if (hasShiftedGlyphs) {
            val shiftedHit = PageVisualMap(this).hitShiftedGlyph(x, y)
            if (shiftedHit != null) {
                return PageHit.Caret(
                    CaretPosition(
                        pageIndex = pageIndex,
                        streamId = shiftedHit.streamId,
                        blockId = shiftedHit.blockId,
                        offsetInBlock = shiftedHit.offset,
                        affinity = shiftedHit.affinity,
                        rowHint = shiftedHit.rowIndex
                    )
                )
            }
        }

        // 先确定点击所在/最近的文字区域（同一区域可能临时栈式排列多条流，也可能有一条流跨多个区域续排）。
        // 区域集合以 streams 各自认领的 region 为准（含 home 恢复区）；续排出来的区域由合成空流认领，
        // 这样不会因为 computed region 比 home 更大而抢先命中、反而匹配不到 home 里的行。
        val allRegions = streams.map { it.region }.distinct()
        val inBand = allRegions.filter { it.coversY(y) }
        val targetRegion = if (config.simpleFlow) {
            // simpleFlow 同 x 多区域重叠时：优先更晚起始的区域（媒体下方整行区/新点击列），
            // 其次更窄列/更近行，避免下方全宽区被旧左列 extended region 吃掉而只能写窄列。
            inBand.minWithOrNull(compareBy<TextRegion>(
                { regionDistance(x, y, it) }, { -it.y0 }, { it.width }
            ))
                ?: allRegions.minWithOrNull(compareBy<TextRegion>(
                    { rectDistanceSq(x, y, it) }, { -it.y0 }, { it.width }
                ))
                ?: return PageHit.None
        } else {
            inBand.minByOrNull { regionDistance(x, y, it) }
                ?: allRegions.minByOrNull { rectDistanceSq(x, y, it) }
                ?: return PageHit.None
        }

        // simpleFlow：先按行实际 x 范围命中已有文字（整行宽流绕过媒体时，右侧空白不能被左侧行吃掉）。
        // 多条流重叠/ghost 行时按“点中字形 > 属于目标区域 > 非空行 > 更窄列 > 更近行”选，避免 streams 顺序抢占。
        if (config.simpleFlow) {
            fun lineXRange(line: LineBox): Pair<Float, Float> {
                val lx0 = minOf(line.x0, line.glyphs.minOfOrNull { it.x } ?: line.x0)
                val lx1 = maxOf(
                    line.x1,
                    line.glyphs.maxOfOrNull { it.x + it.width } ?: line.x1
                )
                return lx0 to lx1
            }
            fun lineHasGlyphAt(line: LineBox, px: Float): Boolean =
                line.glyphs.any { px >= it.x - 0.5f && px <= it.x + it.width + 0.5f }
            fun lineMatchesTarget(line: LineBox): Boolean {
                if (targetRegion.key != null && line.regionKey != null && line.regionKey == targetRegion.key) return true
                return line.x0 >= targetRegion.x0 - 0.5f && line.x1 <= targetRegion.x1 + 0.5f
            }
            val directLine = streams.asSequence().flatMap { it.lines.asSequence() }
                .filter { y >= it.y - 0.01f && y < it.bottom }
                .filter { line ->
                    val (lx0, lx1) = lineXRange(line)
                    x >= lx0 - 0.5f && x <= lx1 + 0.5f
                }
                .minWithOrNull(
                    compareBy<LineBox>(
                        { if (lineHasGlyphAt(it, x)) 0 else 1 },
                        { if (lineMatchesTarget(it)) 0 else 1 },
                        { if (it.glyphs.isEmpty()) 1 else 0 },
                        { it.x1 - it.x0 },
                        { kotlin.math.abs(y - (it.y + it.height / 2f)) },
                        { it.rowIndex }
                    )
                )
            if (directLine != null) {
                if (directLine.glyphs.isNotEmpty()) {
                    val last = directLine.glyphs.last()
                    val lastRight = last.x + last.width
                    val farBlankRight = x > lastRight + config.baseFontPx
                    if (farBlankRight) {
                        // 同一行文字右侧远处空白：不当作行尾，走下面的空白横向区域落点。
                    } else {
                        return contentHitAtLine(directLine, x)
                    }
                } else {
                    return contentHitAtLine(directLine, x)
                }
            }
        }

        fun lineInRegion(line: LineBox): Boolean {
            val verticalOk = line.y >= targetRegion.y0 - 0.5f &&
                (targetRegion.y1 >= Float.MAX_VALUE / 4f || line.y < targetRegion.y1 - 0.5f)
            if (!verticalOk) return false
            if (targetRegion.key != null) {
                // 新几何：行记录自己所属的稳定区域键；短行（line.x1 < region.x1）也能正确命中。
                if (line.regionKey != null) return line.regionKey == targetRegion.key
            }
            return line.x1 >= targetRegion.x1 - 0.5f && line.x0 >= targetRegion.x0 - 0.5f
        }

        val streamLines = streams.mapNotNull { st ->
            val ls = st.lines.filter { lineInRegion(it) }
            if (ls.isEmpty()) null else st to ls
        }
        if (!config.simpleFlow) {
            val lineHit = streamLines.firstNotNullOfOrNull { (st, ls) ->
                ls.firstOrNull { y >= it.y - 0.01f && y < it.bottom }?.let { st to it }
            }
            if (lineHit != null) {
                val (st, line) = lineHit
                return contentHitAtLine(line, x, st.streamId)
            }
        }

        // 点击区域空白处（非已有文字行）：光标落到点击所在那一行的最左边；
        // 点击在最后一行下方 → 用虚拟光标定位到对应的空白行（以后输入会自然生成新段）；
        // 区域里完全没有文字时 → 区域第 1 行最左。
        val allRegionLines = streamLines.flatMap { (st, ls) -> ls.map { st to it } }
        if (config.simpleFlow) {
            // 同一行已有文字：点它右侧远处空白按该行行尾处理，绝不再生成会切开旧文字列的虚拟新列。
            val farRightLine = allRegionLines.filter { (_, line) ->
                y >= line.y - 0.01f && y < line.bottom && line.glyphs.isNotEmpty() &&
                    x > line.glyphs.last().x + line.glyphs.last().width + config.baseFontPx
            }.minByOrNull { kotlin.math.abs(y - (it.second.y + it.second.height / 2f)) }
            if (farRightLine != null) {
                val (st, line) = farRightLine
                return contentHitAtLine(line, x, st.streamId)
            }
        }
        if (allRegionLines.isEmpty()) {
            val virtualStream = streams.firstOrNull { sameRegion(it.region, targetRegion) }
                ?: streams.firstOrNull { it.region.coversY(targetRegion.y0.coerceAtLeast(0f)) }
                ?: streams.firstOrNull()
                ?: return PageHit.None
            val baseY = targetRegion.y0.coerceAtLeast(0f)
            val rowFromClick = if (config.simpleFlow) {
                ((y.coerceAtLeast(baseY) - baseY) / baseLineHeight).toInt().coerceAtLeast(0)
            } else 0
            val virtualY = if (config.simpleFlow) baseY + rowFromClick * baseLineHeight else baseY
            val vx = if (config.simpleFlow) blankClickVirtualX(targetRegion, virtualY, x) else null
            return PageHit.Caret(
                CaretPosition(
                    pageIndex = pageIndex,
                    streamId = virtualStream.streamId,
                    blockId = null,
                    offsetInBlock = 0,
                    affinity = CaretAffinity.DOWNSTREAM,
                    rowHint = -1,
                    virtualY = virtualY,
                    virtualRowIndex = rowFromClick,
                    virtualX = vx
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
        // 空白落点：取点击上方最近的一行（而不是整个区域最底行），避免在空档/媒体旁空白时跳到远处底部。
        val abovePair = allRegionLines
            .filter { it.second.bottom <= y + 0.5f }
            .maxWithOrNull(compareBy<Pair<StreamLayoutResult, LineBox>>({ it.second.bottom }, { it.second.rowIndex }))
        if (abovePair != null) {
            val (aboveStream, aboveLine) = abovePair
            val lineHeight = aboveLine.height.coerceAtLeast(1f)
            val extraRows = ((y - aboveLine.bottom) / lineHeight).toInt().coerceAtLeast(0)
            var virtualY = (aboveLine.bottom + extraRows * lineHeight)
                .coerceAtLeast(targetRegion.y0.coerceAtLeast(0f))
            var vx = if (config.simpleFlow) blankClickVirtualX(targetRegion, virtualY, x) else null
            if (config.simpleFlow && vx != null) {
                // 空白落点所在虚拟行可能仍与媒体横向重叠（如从上方文字行按行高推算到媒体旁）：
                // 若点击 x 不在该 y 的可用 span 内，向下走到下一个可用关键 y（通常是媒体底边），
                // 避免把光标/新横向区域硬夹回左侧窄列。
                val minColCheck = maxOf(config.minTextWidth, config.baseFontPx).coerceAtLeast(0.01f)
                fun clickInSpanAt(yy: Float): Boolean {
                    val hh = baseLineHeight.coerceAtLeast(1f)
                    val spans = targetRegion.geometry.spansForBand(yy, yy + hh)
                        .ifEmpty { targetRegion.geometry.spansAt(yy) }
                        .filter { it.width >= minColCheck - 0.01f }
                    return spans.any { x >= it.x0 - 0.5f && x <= it.x1 + 0.5f }
                }
                var tries = 0
                while (vx != null && !clickInSpanAt(virtualY) && tries++ < 32) {
                    val nextY = targetRegion.geometry.nextStartY(virtualY, baseLineHeight.coerceAtLeast(1f), minColCheck)
                        ?: break
                    if (nextY <= virtualY + 0.01f) break
                    virtualY = nextY
                    vx = blankClickVirtualX(targetRegion, virtualY, x)
                }
            }
            if (config.simpleFlow && vx == null) {
                val h = baseLineHeight.coerceAtLeast(1f)
                val rawSpans = targetRegion.geometry.spansForBand(virtualY, virtualY + h)
                    .ifEmpty { targetRegion.geometry.spansAt(virtualY) }
                    .filter { it.width > 0.01f }
                if (rawSpans.isNotEmpty()) {
                    // 下方有空隙但窄到放不下一个实际字宽：退回最近文字行末尾，不建半个字宽的怪列。
                    val off = aboveLine.glyphs.lastOrNull()?.to ?: aboveLine.startOffset
                    return PageHit.Caret(
                        CaretPosition(
                            pageIndex = pageIndex,
                            streamId = aboveStream.streamId,
                            blockId = aboveLine.blockId,
                            offsetInBlock = off,
                            affinity = CaretAffinity.DOWNSTREAM,
                            rowHint = aboveLine.rowIndex
                        )
                    )
                }
            }
            return PageHit.Caret(
                CaretPosition(
                    pageIndex = pageIndex,
                    streamId = aboveStream.streamId,
                    blockId = null,
                    offsetInBlock = 0,
                    affinity = CaretAffinity.DOWNSTREAM,
                    rowHint = -1,
                    virtualY = virtualY,
                    virtualRowIndex = aboveLine.rowIndex + 1 + extraRows,
                    virtualX = vx
                )
            )
        }
        // y 在第一行带内但 x 不在该行范围（例如区域左侧空白）：仍按该行最左。
        val fallbackPair = firstLinePair ?: return PageHit.None
        val (fbStream, fbLine) = fallbackPair
        return PageHit.Caret(
            CaretPosition(
                pageIndex = pageIndex,
                streamId = fbStream.streamId,
                blockId = fbLine.blockId,
                offsetInBlock = fbLine.startOffset,
                affinity = CaretAffinity.UPSTREAM,
                rowHint = fbLine.rowIndex
            )
        )
    }

    fun caretForClick(x: Float, y: Float): CaretPosition? =
        (hitTest(x, y) as? PageHit.Caret)?.position

    private fun contentHitAtLine(line: LineBox, x: Float, streamId: StreamId? = null): PageHit.Caret {
        val sid = streamId ?: line.streamId
        if (line.glyphs.isEmpty()) {
            return PageHit.Caret(
                CaretPosition(
                    pageIndex = pageIndex,
                    streamId = sid,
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
                streamId = sid,
                blockId = line.blockId,
                offsetInBlock = off,
                affinity = aff,
                rowHint = line.rowIndex
            )
        )
    }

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

    /** simpleFlow 空白落点 x：夹在目标 y 的可用 span 内，且至少留 minTextWidth 可写宽（太靠右自动左夹）。 */
    private fun blankClickVirtualX(region: TextRegion, y: Float, clickX: Float): Float? {
        val h = baseLineHeight.coerceAtLeast(1f)
        val minCol = maxOf(config.minTextWidth, config.baseFontPx).coerceAtLeast(0.01f)
        val spans = region.geometry.spansForBand(y, y + h).ifEmpty { region.geometry.spansAt(y) }
            .filter { it.width >= minCol - 0.01f }
        if (spans.isEmpty()) return null
        val chosen = spans.firstOrNull { clickX >= it.x0 - 0.5f && clickX <= it.x1 + 0.5f }
            ?: spans.minByOrNull { s ->
                when {
                    clickX < s.x0 -> s.x0 - clickX
                    clickX > s.x1 -> clickX - s.x1
                    else -> 0f
                }
            } ?: return null
        val maxStart = (chosen.x1 - minCol).coerceAtLeast(chosen.x0)
        return clickX.coerceIn(chosen.x0, maxStart)
    }

    private fun sameRegion(a: TextRegion, b: TextRegion): Boolean =
        if (a.key != null || b.key != null) a.key == b.key else a == b

    /** 某行在区域几何上的真实横向距离；旧矩形保持旧公式。 */
    private fun regionDistance(x: Float, y: Float, r: TextRegion): Float =
        if (r.key != null || r.geometry !is RectRegionGeometry) r.distanceTo(x, y)
        else horizontalDistance(x, r)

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

    /**
     * 新几何虚拟光标高度：与真实光标同一口径——使用字形的自然上下界高度（不含行距额外量/段距），
     * 没有字形时用基准字高；避免空白处光标比第一行真实光标高出一个行距（空笔记首行 vs 右下角空白）。
     */
    private fun virtualLineHeight(stream: StreamLayoutResult, top: Float): Float {
        fun naturalHeight(line: LineBox?): Float {
            val gs = line?.glyphs.orEmpty()
            if (gs.isEmpty()) return (baseMetrics.descent - baseMetrics.ascent).coerceAtLeast(1f)
            val asc = gs.minOfOrNull { it.ascent } ?: baseMetrics.ascent
            val desc = gs.maxOfOrNull { it.descent } ?: baseMetrics.descent
            return (desc - asc).coerceAtLeast(1f)
        }
        val lines = stream.lines
        if (lines.isEmpty()) return naturalHeight(null)
        val above = lines.lastOrNull { it.bottom <= top + 0.5f }
        if (above != null) return naturalHeight(above)
        val below = lines.firstOrNull { it.y >= top - 0.5f }
        if (below != null) return naturalHeight(below)
        return naturalHeight(lines.last())
    }
}
