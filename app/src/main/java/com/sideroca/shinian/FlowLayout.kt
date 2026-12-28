package com.sideroca.shinian

import android.text.Spanned
import android.text.style.ReplacementSpan
import kotlin.math.max
import kotlin.math.min

/**
 * 流内媒体元素（图片/GIF/视频等）参与 B 方案排版时暴露给 FlowLayout 的最小接口。
 * 媒体仍是正文文字流里的一个占位元素：位置跟着字符流走，不会另存并列数组而失步。
 */
interface FlowElementSpan {
    fun flowKind(): String = "image"
    fun flowMode(): String = Doc.FloatMode.INLINE
    fun flowWidthPx(): Float
    fun flowHeightPx(): Float
    fun flowSetWidthPx(px: Float) {}
    fun flowSetMode(mode: String) {}

    /** 独立空间对象：是否已有显式页面坐标（新交互）；老/测试媒体无坐标时走旧 auto 浮动兼容。 */
    fun flowHasExplicitPlacement(): Boolean = false
    fun flowX(): Float = 0f
    fun flowY(): Float = 0f
    fun flowSetPlacement(x: Float, y: Float) {}
    /** 正文内部形状：rect / round / circle。 */
    fun flowShape(): String = MediaShape.RECT
    fun flowShapeRadius(): Float = 0f
    fun flowSetShape(shape: String, radius: Float = 0f) {}

    /** 把媒体元素画进给定矩形（B 渲染层/测试可统一调用；视频/GIF 将来在此画实时帧）。 */
    fun drawFlow(
        canvas: android.graphics.Canvas,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        paint: android.graphics.Paint?
    ) {}
}

/**
 * B 方案的排版核心：把「一条文字流 + 样式 spans + 媒体元素」切成页 / 行 / 区间。
 *
 * 这是旧 `Pager` 的正式升级版（旧 Pager 只给只读预览、固定字号/行高）：
 *  - 支持按每个字的实际 span 字号测宽与行高（混排字号，不同行高）
 *  - 每行可以有多个区间（左浮 / 右浮 / 居中左右两栏 / zigzag 统一成同一种模型）
 *  - 图片/媒体可插在任意光标 offset：落在哪一行就从那一行顶部开始浮动，行从行首重新排
 *  - 回车是显式意图：左区间填满默认续到右区间；遇到 '\n' 就强制下一行左区间开始
 *  - 分页符 '\f' 把文字流切成页（手动分页，不是自动分页）
 *  - 行表同时提供绘制、点击、光标所需的 glyph 坐标
 *
 * 约定：坐标都以各自页的左上角为原点；页可以比屏幕高（页内滚动）。
 */
class FlowLayout(private val measurer: FlowMeasurer) {

    /** 当前页显式媒体切出的文字区域（由 seedExplicit 按页刷新）。 */
    private var explicitRegions: List<FlowRegions.Region> = emptyList()

    /** 预留分页符；与旧讨论里的 \u000C 一致。绘制/编辑层应把它当作不可见的页边界。 */
    companion object {
        const val PAGE_BREAK: Char = '\u000C'
        const val DEFAULT_MEDIA_GAP_EM: Float = 0.65f
    }

    interface FlowMeasurer {
        /** 测量一段普通文字（[from,to)）在当前 span 样式下的宽与上下行高。 */
        fun measure(text: Spanned, from: Int, to: Int): Measured

        /** 测量 ReplacementSpan（公式/折叠等）的占位尺寸；调用方保证 [span] 覆盖 [start,end)。 */
        fun measureReplacement(text: Spanned, span: ReplacementSpan, start: Int, end: Int): Measured

        /** 空行/基准行的字形上下行高（宽为 0）。 */
        fun base(): Measured
    }

    data class Measured(
        val width: Float,
        val ascent: Float,
        val descent: Float,
        val replacement: ReplacementSpan? = null
    )

    data class Config(
        val contentWidth: Float,
        val baseFontPx: Float,
        val lineSpacingMultiplier: Float = 1f,
        val lineSpacingExtra: Float = 0f,
        val mediaGapPx: Float = baseFontPx * DEFAULT_MEDIA_GAP_EM,
        val pageBreakChar: Char = PAGE_BREAK,
        /** 文字与显式图片/视频边缘的距离（px）；由设置项控制。 */
        val textMediaGapPx: Float = baseFontPx * 0.25f
    ) {
        init {
            require(contentWidth > 0f) { "contentWidth must > 0" }
            require(baseFontPx > 0f) { "baseFontPx must > 0" }
        }
    }

    data class Glyph(
        val from: Int,
        val to: Int,
        val x: Float,
        val width: Float,
        val ascent: Float,
        val descent: Float,
        val replacement: ReplacementSpan? = null,
        val element: FlowElementSpan? = null
    )

    data class Piece(
        val x: Float,
        val width: Float,
        val from: Int,
        val to: Int,
        val glyphs: List<Glyph>
    )

    class Row(
        val y: Float,
        val height: Float,
        val baseline: Float,
        val pieces: List<Piece>,
        val glyphs: List<Glyph>,
        /** 本行实际可用的横向区间（供调试/光标/测试）。 */
        val intervals: List<Interval>,
        /** 本行对应的文字流起止 offset（含换行符/占位符）。 */
        val startOffset: Int = 0,
        val endOffset: Int = 0,
        /** 引用左侧留白（>0 表示这一行属于引用段，需要画竖线）。 */
        val quoteIndent: Float = 0f
    )

    /** 一行中的一个可用横向区间（[x0,x1]）。 */
    data class Interval(val x0: Float, val x1: Float) {
        val width: Float get() = x1 - x0
    }

    data class Placement(
        val offset: Int,
        val x: Float,
        val y: Float,
        val width: Float,
        val height: Float,
        val mode: String,
        val kind: String,
        val element: FlowElementSpan? = null
    )

    class Page(
        val index: Int,
        val rows: List<Row>,
        val placements: List<Placement>,
        val height: Float,
        val startOffset: Int,
        val endOffset: Int
    )

    class Result(
        val text: Spanned,
        val config: Config,
        val pages: List<Page>,
        /** 基准文字行高（用于旁边/媒体/空行光标的正常文字高度，不跟随大媒体行高）。 */
        val baseAscent: Float = -config.baseFontPx,
        val baseDescent: Float = config.baseFontPx * 0.25f
    ) {
        /** 返回包含 [offset] 的 glyph（仅普通/替换文字；媒体占位符见 placement）。 */
        fun glyphAtOffset(offset: Int): Triple<Int, Row, Glyph>? {
            for (p in pages) for (row in p.rows) for (g in row.glyphs) {
                if (offset >= g.from && offset < g.to) return Triple(p.index, row, g)
            }
            return null
        }

        /** 字符 offset 左上角坐标（页内本地坐标）；返回 (pageIndex, x, rowTop)。 */
        fun xyAt(offset: Int): Triple<Int, Float, Float>? {
            for (p in pages) for (row in p.rows) for (g in row.glyphs) {
                if (offset in g.from..g.to) {
                    val dx = if (offset <= g.from) 0f else {
                        // 只有 range > 1 的重排 span 才需要细拆；普通字符 range=1
                        g.width * (offset - g.from) / max(1, g.to - g.from).toFloat()
                    }
                    return Triple(p.index, g.x + dx, row.y)
                }
            }
            return null
        }

        /** 统一命中结果：文本/媒体/浮动下方空白；View 层不再自己拼 page.height/placement 判断。 */
        sealed class Hit {
            data class Text(
                val offset: Int,
                val rowIndex: Int,
                val intervalIndex: Int,
                val preferY: Float? = null
            ) : Hit()
            data class Media(
                val element: FlowElementSpan?,
                val offset: Int,
                val before: Boolean,
                val x: Float, val y: Float, val width: Float, val height: Float
            ) : Hit()
            data class BelowFloat(
                val offset: Int,
                val exitY: Float
            ) : Hit()
        }

        /** 一个 offset 的视觉光标槽；同一 offset 可能有多个（行首/行尾/浮动旁/空行）。 */
        data class CaretSlot(
            val offset: Int,
            val x: Float,
            val top: Float,
            val bottom: Float,
            val row: Row,
            val intervalIndex: Int = 0,
            val isMedia: Boolean = false
        )

        /** 光标位置：字符 offset 在某一页行里的 x / 行上下沿。 */
        data class Caret(
            val pageIndex: Int,
            val x: Float,
            val top: Float,
            val bottom: Float,
            val row: Row
        )

        private fun baseCaretY(row: Row): Pair<Float, Float> {
            val rh = max(row.height, 1f)
            val rowBottom = row.y + rh
            val top = (row.baseline + baseAscent).coerceIn(row.y, max(row.y, rowBottom - 1f))
            val bottom = (row.baseline + baseDescent).coerceIn(top + 1f, rowBottom)
            return top to bottom
        }

        private fun intervalIndexAt(row: Row, x: Float): Int {
            if (row.intervals.isEmpty()) return 0
            val exact = row.intervals.indexOfFirst { x >= it.x0 - 4f && x <= it.x1 + 4f }
            if (exact >= 0) return exact
            return row.intervals.indices.minByOrNull { kotlin.math.abs((row.intervals[it].x0 + row.intervals[it].x1) / 2f - x) } ?: 0
        }

        /**
         * 给一个字符 offset 找所有可能的视觉光标槽。
         * 光标 y 永远用字符/基准字体行高，不拿媒体整行高度当光标高度。
         */
        fun caretSlots(offset: Int): List<CaretSlot> {
            val target = offset.coerceIn(0, text.length)
            val out = ArrayList<CaretSlot>()
            // 1) 普通字/替换元素/行内媒体
            for (p in pages) for (row in p.rows) for (g in row.glyphs) {
                if (target in g.from..g.to) {
                    val x = when {
                        target <= g.from -> g.x
                        target >= g.to -> g.x + g.width
                        g.to - g.from <= 1 -> if (target == g.from) g.x else g.x + g.width
                        else -> g.x + g.width * (target - g.from) / (g.to - g.from).toFloat()
                    }
                    val (top, bottom) = if (g.element != null) baseCaretY(row) else {
                        val t = (row.baseline + g.ascent).coerceIn(row.y, row.y + row.height)
                        val b = (row.baseline + g.descent).coerceIn(t, row.y + row.height)
                        t to max(b, t + 1f)
                    }
                    out.add(CaretSlot(target, x, top, bottom, row, intervalIndexAt(row, x), g.element != null))
                }
            }
            if (out.isNotEmpty()) return out
            // 2) 媒体占位符 offset（光标在图片前/后）
            for (p in pages) for (pl in p.placements) {
                if (target == pl.offset || target == pl.offset + 1) {
                    // 占位符前面同一锚点行/后续流里的文字会先排到媒体右侧；
                    // 光标在占位符后就应落在这些前置文字的行尾，而不是右侧列起点。
                    var prevRow: Row? = null
                    var prevX: Float? = null
                    if (target == pl.offset + 1) {
                        for (row in p.rows) for (g in row.glyphs) {
                            if (g.to == pl.offset && g.element == null && row.y >= pl.y - 0.5f) {
                                prevRow = row
                                prevX = g.x + g.width
                            }
                        }
                    }
                    val row = prevRow ?: p.rows.minByOrNull { kotlin.math.abs(it.y - pl.y) } ?: continue
                    val x = prevX ?: if (target == pl.offset) pl.x
                        else (row.intervals.firstOrNull()?.x0 ?: (pl.x + pl.width))
                    // 换行到下方的浮动块 pl.y 可能不在任何行上：光标“在媒体前”贴着媒体顶边，
                    // 不借用离得远的最近行的 y（否则会画到上一张媒体里）。
                    val (rowTop, rowBottom) = baseCaretY(row)
                    val farFromRow = prevRow == null && kotlin.math.abs(row.y - pl.y) > 0.5f
                    val top: Float
                    val bottom: Float
                    if (target == pl.offset && farFromRow) {
                        top = pl.y
                        bottom = pl.y + (baseDescent - baseAscent).coerceAtLeast(1f)
                    } else {
                        top = rowTop
                        bottom = rowBottom
                    }
                    out.add(CaretSlot(target, x, top, bottom, row, intervalIndexAt(row, x), true))
                    // 占位符之后也可能落在媒体右侧的空区间（左/中浮媒体右侧、有多列时）
                    if (target == pl.offset + 1) {
                        val rightIdx = row.intervals.indexOfFirst { it.x0 >= pl.x + pl.width - 0.5f }
                        if (rightIdx >= 0) {
                            val rx = row.intervals[rightIdx].x0
                            if (kotlin.math.abs(rx - x) > 0.5f) {
                                out.add(CaretSlot(target, rx, top, bottom, row, rightIdx, true))
                            }
                        }
                    }
                }
            }
            if (out.isNotEmpty()) return out
            // 3) 空行 / 行间占位符间隙 / 最后一行末尾
            for (p in pages) for (row in p.rows) {
                if (row.glyphs.isNotEmpty()) {
                    val gf = row.glyphs.first().from
                    val gl = row.glyphs.last().to
                    if (target in gf..gl) {
                        val x = if (target <= gf) row.glyphs.first().x
                            else row.glyphs.last().let { it.x + it.width }
                        val (top, bottom) = baseCaretY(row)
                        out.add(CaretSlot(target, x, top, bottom, row, intervalIndexAt(row, x), false))
                    }
                } else if (target in row.startOffset..row.endOffset) {
                    // 换行边界：offset 在上一行 endOffset（换行之后）时应属于下一行/ghost 行，
                    // 不能把光标吸回上一行（尤其视频旁最后一行）。
                    if (target == row.endOffset && target > row.startOffset &&
                        target - 1 < text.length && text[target - 1] == '\n') {
                        continue
                    }
                    val x = row.intervals.firstOrNull()?.x0 ?: 0f
                    val (top, bottom) = baseCaretY(row)
                    out.add(CaretSlot(target, x, top, bottom, row, 0, false))
                }
            }
            if (out.isNotEmpty()) return out
            // 4) 任意兜底：最后一行末尾
            val p = pages.lastOrNull() ?: return out
            val row = p.rows.lastOrNull() ?: return out
            val x = row.glyphs.lastOrNull()?.let { it.x + it.width }
                ?: row.intervals.firstOrNull()?.x0 ?: 0f
            val (top, bottom) = baseCaretY(row)
            out.add(CaretSlot(target, x, top, bottom, row, intervalIndexAt(row, x), false))
            return out
        }

        fun caretAt(offset: Int): Caret? {
            val slot = caretSlots(offset).firstOrNull() ?: return null
            return Caret(
                pages.indexOfFirst { p -> p.rows.any { it === slot.row } }.coerceAtLeast(0),
                slot.x, slot.top, slot.bottom, slot.row
            )
        }

        /**
         * 统一命中：媒体本体 / 文字位置 / 浮动下沿之外空白。
         * 媒体矩形可能跨多行，所以先判媒体，再判行和区间。
         */
        fun hitAt(pageIndex: Int, x: Float, y: Float): Hit? {
            val page = pages.getOrNull(pageIndex) ?: return null
            val pl = page.placements.firstOrNull {
                x >= it.x - 4f && x <= it.x + it.width + 4f &&
                    y >= it.y - 4f && y <= it.y + it.height + 4f
            }
            if (pl != null) {
                return Hit.Media(pl.element, pl.offset, x < pl.x + pl.width / 2f,
                    pl.x, pl.y, pl.width, pl.height)
            }
            for (row in page.rows) for (g in row.glyphs) {
                if (g.element != null) {
                    val top = row.baseline + g.ascent
                    val bottom = row.baseline + g.descent
                    if (x >= g.x - 2f && x <= g.x + g.width + 2f && y >= top - 2f && y <= bottom + 2f) {
                        return Hit.Media(g.element, g.from, x < g.x + g.width / 2f,
                            g.x, top, g.width, g.descent - g.ascent)
                    }
                }
            }
            if (page.rows.isEmpty()) return Hit.Text(page.startOffset, 0, 0)
            val candidates = page.rows.indices.filter { y >= page.rows[it].y && y < page.rows[it].y + page.rows[it].height }
            val ri = if (candidates.isEmpty()) -1 else candidates.minByOrNull { idx ->
                val r = page.rows[idx]
                val iv = r.intervals.firstOrNull()
                val dist = when {
                    iv == null -> 1e9f
                    x < iv.x0 -> iv.x0 - x
                    x > iv.x1 -> x - iv.x1
                    else -> 0f
                }
                dist
            }!!
            if (ri < 0) {
                val lastRow = page.rows.last()
                val maxFloatBottom = page.placements.maxOfOrNull { it.y + it.height } ?: 0f
                if (y >= lastRow.y + lastRow.height && maxFloatBottom > lastRow.y + lastRow.height &&
                    y > maxFloatBottom + 1f) {
                    return Hit.BelowFloat(lastRow.endOffset, maxFloatBottom)
                }
                val rowIndex = if (y < page.rows.first().y) 0 else page.rows.lastIndex
                val row = page.rows[rowIndex]
                val off = if (y < page.rows.first().y) row.startOffset else row.endOffset
                return Hit.Text(off, rowIndex, intervalIndexAt(row, x), preferY = y)
            }
            val row = page.rows[ri]
            val glyphs = row.glyphs
            if (glyphs.isEmpty()) {
                val ii = intervalIndexAt(row, x)
                val iv = row.intervals.getOrNull(ii)
                val activePls = page.placements.filter {
                    it.y < row.y + row.height + 0.5f && it.y + it.height > row.y - 0.5f
                }
                val plLeft = if (iv != null) activePls.filter { it.x + it.width <= iv.x0 + 0.5f }.maxByOrNull { it.offset } else null
                val plRight = if (iv != null) activePls.filter { it.x >= iv.x1 - 0.5f }.minByOrNull { it.offset } else null
                val anchorPl = page.placements.firstOrNull {
                    it.offset >= row.startOffset && it.offset <= row.endOffset
                }
                val off = when {
                    plLeft != null -> plLeft.offset + 1
                    plRight != null -> plRight.offset
                    anchorPl != null -> row.endOffset
                    else -> row.startOffset
                }
                return Hit.Text(off, ri, ii, preferY = y)
            }
            // 行内有多个区间时，点在“没有文字的那个区间”：按该区间左右的媒体确定流内 offset
            val clickedIvIdx = intervalIndexAt(row, x)
            val clickedIv = row.intervals.getOrNull(clickedIvIdx)
            if (clickedIv != null) {
                val glyphInIv = glyphs.any {
                    it.x + it.width > clickedIv.x0 - 1f && it.x < clickedIv.x1 + 1f
                }
                if (!glyphInIv) {
                    val activePls = page.placements.filter {
                        it.y < row.y + row.height + 0.5f && it.y + it.height > row.y - 0.5f
                    }
                    val plLeft = activePls.filter { it.x + it.width <= clickedIv.x0 + 0.5f }.maxByOrNull { it.offset }
                    if (plLeft != null) {
                        return Hit.Text(plLeft.offset + 1, ri, clickedIvIdx, preferY = y)
                    }
                    val plRight = activePls.filter { it.x >= clickedIv.x1 - 0.5f }.minByOrNull { it.offset }
                    if (plRight != null) {
                        return Hit.Text(plRight.offset, ri, clickedIvIdx, preferY = y)
                    }
                }
            }
            var best = glyphs.first()
            var bestD = Float.MAX_VALUE
            for (g in glyphs) {
                val d = when {
                    x < g.x -> g.x - x
                    x > g.x + g.width -> x - (g.x + g.width)
                    else -> 0f
                }
                if (d < bestD) { bestD = d; best = g }
            }
            val off = when {
                x <= best.x -> best.from
                x >= best.x + best.width -> best.to
                x < best.x + best.width / 2f -> best.from
                else -> best.to
            }
            return Hit.Text(off, ri, clickedIvIdx, preferY = y)
        }

        /** 兼容：点击命中 offset（内部走统一 hitAt，不再维护第二套几何逻辑）。 */
        fun offsetAt(pageIndex: Int, x: Float, y: Float): Int? {
            return when (val h = hitAt(pageIndex, x, y)) {
                is Hit.Text -> h.offset
                is Hit.Media -> if (h.before) h.offset else h.offset + 1
                is Hit.BelowFloat -> h.offset
                null -> null
            }
        }
    }

    /**
     * 浮动块的运行态。x0/x1 是媒体本身占的矩形；[expanded] 计算区间时会再加左右 gap。
     */
    private data class LiveFloat(
        val anchorOffset: Int,
        val x0: Float,
        val x1: Float,
        val y0: Float,
        val y1: Float,
        val mode: String,
        val kind: String,
        val element: FlowElementSpan?,
        /** 新交互的显式固定媒体：媒体之间真实缝隙里只留很小文字安全边，窄缝也能写字。 */
        val explicit: Boolean = false
    )

    private fun extentHeight(rowsBottom: Float, placements: List<Placement>): Float {
        var h = rowsBottom
        for (pl in placements) {
            val b = pl.y + pl.height
            if (b > h) h = b
        }
        return h
    }

    fun layout(text: Spanned, cfg: Config): Result {
        val explicitAll = try {
            text.getSpans(0, text.length, FlowElementSpan::class.java)
                .filter { it.flowHasExplicitPlacement() && text.getSpanStart(it) >= 0 }
        } catch (_: Throwable) { emptyList() }
        if (explicitAll.isNotEmpty()) {
            try { return layoutExplicitPages(text, cfg, explicitAll) } catch (_: Throwable) { /* 回退旧排版，绝不打开成空 */ }
        }
        val baseMetrics = measurer.base()
        val pages = ArrayList<Page>()
        var rows = ArrayList<Row>()
        var placements = ArrayList<Placement>()
        var pageStartOffset = 0
        var pageIndex = 0
        var y = 0f
        var off = 0
        val live = ArrayList<LiveFloat>()
        var guard = 0
        var lastRowEndedByBreak = false
        var lastWasNewline = false
        var activeCol: Interval? = null

        // 新交互：显式摆放的媒体是固定空间对象（坐标在页内），不是由文字行推算的浮动锚点。
        // 兼容：无显式坐标的媒体（旧笔记/测试）仍走下方 activateFloat 的自动浮动路径。
        val explicitByPage = HashMap<Int, MutableList<FlowElementSpan>>()
        for (e in text.getSpans(0, text.length, FlowElementSpan::class.java)) {
            if (!e.flowHasExplicitPlacement()) continue
            val start = text.getSpanStart(e)
            if (start < 0) continue
            var pg = 0
            for (i in 0 until start.coerceAtMost(text.length)) if (text[i] == cfg.pageBreakChar) pg++
            explicitByPage.getOrPut(pg) { ArrayList() }.add(e)
        }
        fun seedExplicit(pg: Int) {
            live.clear()
            explicitRegions = emptyList()
            val list = explicitByPage[pg] ?: return
            val rects = ArrayList<FlowRegions.Rect>()
            for (e in list) {
                val start = text.getSpanStart(e)
                val w = e.flowWidthPx().coerceAtLeast(1f)
                // 满宽媒体（宽度=正文宽）视为整行铺满，强制 x=0，不能在左边留下可写缝隙
                val x = if (w >= cfg.contentWidth - 0.5f) 0f else e.flowX()
                val y0 = e.flowY()
                val h = e.flowHeightPx().coerceAtLeast(1f)
                live.add(LiveFloat(start, x, x + w, y0, y0 + h, e.flowMode(), e.flowKind(), e, explicit = true))
                placements.add(Placement(start, x, y0, w, h, e.flowMode(), e.flowKind(), e))
                rects.add(FlowRegions.Rect(x, y0, x + w, y0 + h))
            }
            explicitRegions = FlowRegions.compute(
                rects, cfg.contentWidth,
                (cfg.baseFontPx * 0.7f).coerceAtLeast(1f),
                cfg.textMediaGapPx, cfg.lineSpacingExtra
            )
        }

        fun closePage(endOffset: Int) {
            pages.add(Page(pageIndex, rows, placements, extentHeight(y, placements), pageStartOffset, endOffset))
            pageIndex++
            rows = ArrayList()
            placements = ArrayList()
            pageStartOffset = endOffset
            y = 0f
            live.clear()
            activeCol = null
            seedExplicit(pageIndex)
        }
        seedExplicit(0)

        var emptyGuard = 0
        while (off < text.length) {
            if (guard++ > 100_000) break
            // 固定媒体横向占满整行时没有可写区间：文字行跳到媒体下方，不能压在媒体上
            if (intervalsFor(y, live, cfg).isEmpty()) {
                val active = live.filter { it.y0 <= y + 0.001f && it.y1 > y + 0.001f }
                val nextY = active.minOfOrNull { it.y1 + mediaVSpace(cfg) } ?: y
                if (nextY > y + 0.5f && emptyGuard++ < 512) { y = nextY; continue }
            }
            if (text[off] == cfg.pageBreakChar) {
                off++
                // 页边界结束当前页；如果当前页没有内容也建一页，保证页数与手动分页一致
                closePage(off)
                lastWasNewline = false
                lastRowEndedByBreak = false
                continue
            }

            val rowStart = off
            var rowResult = RowBuildResult(null, rowStart, false, false, false)
            var accepted = false
            var boundaryGuard = 0
            while (!accepted && boundaryGuard++ < (live.size * 2 + 16)) {
                var restarts = 0
                do {
                    rowResult = buildRow(text, cfg, rowStart, y, live, placements, activeCol)
                    if (rowResult.restarted) {
                        restarts++
                        if (restarts > 24) break
                    }
                } while (rowResult.restarted && restarts <= 24)

                val candidate = rowResult.row
                if (candidate != null) {
                    // 行不能跨过浮动媒体（下沿 / 换行到下方后的顶边）
                    val boundary = rowBoundaryY(y, candidate.height, live, cfg)
                    if (boundary != null && boundary > y + 0.5f) {
                        y = boundary
                        continue
                    }
                }
                accepted = true
            }

            val row = rowResult.row
            if (row != null) rows.add(row)
            off = rowResult.nextOffset
            y += row?.height ?: 0f
            // 文本列亲和：自动换行/回车后留在同一列，不能因为当前行从最左区间重排又跳回左栏
            val jumpedBelow = rowResult.skipBelowY
            if (jumpedBelow != null) {
                y = maxOf(y, jumpedBelow)
                activeCol = null
            } else {
                activeCol = rowResult.usedCol ?: activeCol
            }
            lastWasNewline = rowResult.endedByNewline
            lastRowEndedByBreak = rowResult.endedByPageBreak
            if (rowResult.endedByPageBreak) {
                closePage(off)
                lastWasNewline = false
                lastRowEndedByBreak = false
            } else if (off == rowStart && !rowResult.restarted) {
                // 理论上不会发生：强制推进一格防死循环
                off = (off + 1).coerceAtMost(text.length)
            }
        }

        // 空笔记 / 以换行或分页符结尾：保留一个可放光标的空行（与 EditText 习惯一致）
        val needGhostLine = text.isEmpty() ||
            (off >= text.length && (lastWasNewline || lastRowEndedByBreak || text.lastOrNull() == cfg.pageBreakChar))
        if (text.isEmpty()) {
            val base = baseMetrics
            val h = lineHeight(base, cfg)
            rows.add(Row(0f, h, -base.ascent, emptyList(), emptyList(),
                listOf(Interval(0f, cfg.contentWidth)), 0, 0))
            y = h
        } else if (needGhostLine) {
            val base = baseMetrics
            val h = lineHeight(base, cfg)
            // 空行/末尾 ghost 行也不能跨过浮动媒体（下沿 / 换行后浮块的顶边）
            var ghostGuard = 0
            while (ghostGuard++ < live.size * 2 + 8) {
                val boundary = rowBoundaryY(y, h, live, cfg) ?: break
                if (boundary <= y + 0.5f) break
                y = boundary
            }
            val intervals = intervalsFor(y, live, cfg)
            rows.add(Row(y, h, y - base.ascent, emptyList(), emptyList(), intervals, off, off))
            y += h
        }

        if (pages.isEmpty() || rows.isNotEmpty() || pageStartOffset < text.length ||
            (text.isNotEmpty() && text.lastOrNull() == cfg.pageBreakChar)) {
            pages.add(Page(pageIndex, rows, placements, extentHeight(y, placements), pageStartOffset, text.length))
        }
        return Result(text, cfg, pages, baseMetrics.ascent, baseMetrics.descent)
    }

    /**
     * 新区域排版入口（有显式媒体时）：按页用 FlowRegionLayout 给每块左/中/右区域独立往下写，
     * 输出转成现有 Row/Page 供画布、光标、选区、点击继续使用。
     */
    private fun layoutExplicitPages(text: Spanned, cfg: Config, explicitAll: List<FlowElementSpan>): Result {
        val pages = ArrayList<Page>()
        val baseMetrics = measurer.base()
        var pageIndex = 0
        var pageStart = 0
        var guard = 0
        while (guard++ < 5000) {
            var pb = pageStart
            while (pb < text.length && text[pb] != cfg.pageBreakChar) pb++
            val pageEnd = pb.coerceAtMost(text.length)
            val pageSpans = explicitAll.filter {
                val st = text.getSpanStart(it)
                st >= pageStart && st < pageEnd
            }.sortedBy { text.getSpanStart(it) }
            val rects = ArrayList<FlowRegions.Rect>()
            val placements = ArrayList<Placement>()
            for (e in pageSpans) {
                val st = text.getSpanStart(e)
                val w = e.flowWidthPx().coerceAtLeast(1f)
                val x = if (w >= cfg.contentWidth - 0.5f) 0f else e.flowX()
                val y0 = e.flowY()
                val h = e.flowHeightPx().coerceAtLeast(1f)
                placements.add(Placement(st, x, y0, w, h, e.flowMode(), e.flowKind(), e))
                rects.add(FlowRegions.Rect(x, y0, x + w, y0 + h))
            }
            val regions = FlowRegions.compute(
                rects, cfg.contentWidth,
                (cfg.baseFontPx * 0.7f).coerceAtLeast(1f), cfg.textMediaGapPx, cfg.lineSpacingExtra
            )
            val planner = FlowRegionLayout(text, cfg, regions, placements, measurer, pageStart, pageEnd)
            val res = planner.layout()
            val rows = ArrayList<Row>()
            for (l in res.lines) {
                val glyphs = l.glyphs
                val pieces: List<Piece> = if (glyphs.isEmpty()) emptyList() else {
                    val first = glyphs.first(); val last = glyphs.last()
                    listOf(Piece(first.x, last.x + last.width - first.x, first.from, last.to, glyphs))
                }
                rows.add(Row(
                    l.y, l.height, l.baseline, pieces, glyphs,
                    listOf(Interval(l.x0, l.x1)), l.startOffset, l.endOffset, l.quoteIndent
                ))
            }
            rows.sortWith(compareBy({ it.y }, { it.intervals.firstOrNull()?.x0 ?: 0f }))
            var pageH = rows.maxOfOrNull { it.y + it.height } ?: 0f
            for (pl in placements) pageH = maxOf(pageH, pl.y + pl.height)
            if (rows.isEmpty() && placements.isEmpty()) pageH = ((baseMetrics.descent - baseMetrics.ascent) * cfg.lineSpacingMultiplier + cfg.lineSpacingExtra).coerceAtLeast(1f)
            val endOff = if (pb < text.length) (pb + 1).coerceAtMost(text.length) else pageEnd
            pages.add(Page(pageIndex, rows, placements, pageH, pageStart, endOff))
            pageIndex++
            if (pb >= text.length) break
            pageStart = pb + 1
            if (pageStart > text.length) break
        }
        return Result(text, cfg, pages, baseMetrics.ascent, baseMetrics.descent)
    }

    /**
     * 行 [y, y+rowH) 与浮动媒体相交时的安全起点：
     *  · 已在行上方开始、底边落在行内的浮动 → 移到它底边（行不能跨过媒体下沿）
     *  · 顶边落在行内的浮动（换行到下方的浮动可能不在行网格上）→ 移到它顶边
     */
    private fun rowBoundaryY(y: Float, rowH: Float, live: List<LiveFloat>, cfg: Config): Float? {
        val vg = mediaVSpace(cfg)
        val hasExplicit = live.any { it.explicit }
        // 新区域模型（显式媒体）：横向区域高度是软边界——文字行允许从侧区开始并向下“越界”一部分，
        // 占用下一横向带；不再为了整行塞下把行硬推到媒体下沿之外。
        // 只有“行顶在媒体上方、行身会压进媒体顶边”时才必须下移（顶边上沿硬边界）。
        val bottomBoundary = if (hasExplicit) null else live.filter {
            it.y0 <= y + 0.001f && it.y1 > y + 0.001f &&
                it.y1 < y + rowH - 0.5f
        }.minOfOrNull { it.y1 + vg }
        // 已贴在媒体下沿的行（或刚掉进下方空档的行）：推到空档下方（旧自动浮动兼容）
        val gapBoundary = if (hasExplicit) null else live.filter {
            it.y0 <= y + 0.001f && it.y1 <= y + 0.5f &&
                y < it.y1 + vg - 0.5f
        }.minOfOrNull { it.y1 + vg }
        val topBoundary = live.filter {
            it.y0 > y + 0.5f && it.y0 < y + rowH - 0.5f
        }.minOfOrNull { it.y0 }
        return listOfNotNull(bottomBoundary, gapBoundary, topBoundary)
            .filter { it > y + 0.5f }
            .minOrNull()
    }

    private data class RowBuildResult(
        val row: Row?,
        val nextOffset: Int,
        val restarted: Boolean,
        val endedByNewline: Boolean,
        val endedByPageBreak: Boolean,
        val usedCol: Interval? = null,
        val skipBelowY: Float? = null
    )

    private fun buildRow(
        text: Spanned,
        cfg: Config,
        rowStart: Int,
        rowY: Float,
        live: MutableList<LiveFloat>,
        placements: MutableList<Placement>,
        preferCol: Interval? = null
    ): RowBuildResult {
        var quoteIndent = 0f
        if (rowStart in 0 until text.length) {
            val qs = text.getSpans(rowStart, (rowStart + 1).coerceAtMost(text.length), QuoteBarSpan::class.java)
            for (q in qs) {
                val qs0 = text.getSpanStart(q); val qe = text.getSpanEnd(q)
                if (qs0 <= rowStart && rowStart < qe) {
                    quoteIndent = maxOf(quoteIndent, try { q.getLeadingMargin(true).toFloat() } catch (_: Throwable) { 0f })
                }
            }
        }
        val baseIntervals = intervalsFor(rowY, live, cfg)
        val inlineBase = measurer.base()
        val intervals = if (quoteIndent > 0f) {
            val adjusted = baseIntervals.mapNotNull { iv ->
                val nx0 = maxOf(iv.x0, quoteIndent)
                if (iv.x1 > nx0 + 1f) Interval(nx0, iv.x1) else null
            }
            if (adjusted.isEmpty()) listOf(Interval(quoteIndent.coerceAtMost(cfg.contentWidth - 1f), cfg.contentWidth))
            else adjusted
        } else baseIntervals
        var off = rowStart
        var endedByNewline = false
        var endedByPageBreak = false
        var restarted = false
        var newlineExtra = 0
        val pieces = ArrayList<Piece>()
        val allGlyphs = ArrayList<Glyph>()

        var intervalIdx = 0
        if (preferCol != null && intervals.isNotEmpty()) {
            // 找上一行所在列在当前行重叠最多的区间；列已消失则落回包含旧列中线的区间
            var bestIdx = -1
            var bestOverlap = 0f
            val mid = (preferCol.x0 + preferCol.x1) / 2f
            for (i in intervals.indices) {
                val iv = intervals[i]
                val ov = minOf(iv.x1, preferCol.x1) - maxOf(iv.x0, preferCol.x0)
                if (ov > bestOverlap + 0.01f) { bestOverlap = ov; bestIdx = i }
            }
            if (bestIdx < 0) {
                bestIdx = intervals.indexOfFirst { mid >= it.x0 - 0.5f && mid <= it.x1 + 0.5f }
            }
            if (bestIdx > 0) intervalIdx = bestIdx
        }
        var usedCol: Interval? = null
        var skipBelowY: Float? = null
        while (intervalIdx < intervals.size) {
            if (endedByNewline || endedByPageBreak || restarted || skipBelowY != null) break
            val iv = intervals[intervalIdx]
            var jumpedTo = -1
            var x = iv.x0
            var pieceStartX = iv.x0
            val pieceGlyphs = ArrayList<Glyph>()

            fun flushPiece() {
                if (pieceGlyphs.isNotEmpty()) {
                    pieces.add(Piece(pieceStartX, x - pieceStartX,
                        pieceGlyphs.first().from, pieceGlyphs.last().to,
                        ArrayList(pieceGlyphs)))
                    allGlyphs.addAll(pieceGlyphs)
                    pieceGlyphs.clear()
                }
            }

            while (off < text.length) {
                val ch = text[off]
                if (ch == '\n') {
                    flushPiece()
                    usedCol = iv
                    val gaps = text.getSpans(off, (off + 1).coerceAtMost(text.length), ParagraphGapSpan::class.java)
                    for (pg in gaps) {
                        if (text.getSpanStart(pg) <= off && off < text.getSpanEnd(pg)) {
                            newlineExtra += pg.extra
                        }
                    }
                    off++
                    endedByNewline = true
                    break
                }
                if (ch == cfg.pageBreakChar) {
                    flushPiece()
                    usedCol = iv
                    off++
                    endedByPageBreak = true
                    break
                }

                // ── 流内媒体元素（图片/GIF/视频）─────────────────────────
                val elem = coveringElement(text, off)
                if (elem != null) {
                    val spanEnd = elementEnd(text, elem, off)
                    val mode = elem.flowMode()
                    if (elem.flowHasExplicitPlacement()) {
                        // 独立媒体已由 seedExplicit 固定摆放；占位符只作内容顺序/选择锚点。
                        // 遇到媒体占位符时，后面的文字应该跳到该媒体右侧的区间（不能塞进两张媒体中间的窄缝）：
                        // 例如 [大图][缝][小视频] 后打字 → 应在小视频右侧，而不是从窄缝排起。
                        flushPiece()
                        off = spanEnd
                        pieceStartX = x
                        val activeHere = live.any {
                            it.explicit && it.element === elem &&
                                it.y0 <= rowY + 0.5f && it.y1 > rowY + 0.5f
                        }
                        if (activeHere) {
                            val rightEdge = elem.flowX() + elem.flowWidthPx()
                            val target = intervals.indexOfFirst { it.x0 >= rightEdge - 0.5f }
                            if (target > intervalIdx) {
                                usedCol = intervals[target]
                                jumpedTo = target
                                break
                            } else if (target < 0) {
                                // 媒体占满到最右缘：它后面的文字不能倒回左栏/窄缝，应换到媒体下方
                                usedCol = null
                                skipBelowY = elem.flowY() + elem.flowHeightPx() + mediaVSpace(cfg)
                                jumpedTo = intervals.size
                                break
                            } else {
                                usedCol = iv
                            }
                        }
                        continue
                    }
                    if (mode != Doc.FloatMode.INLINE) {
                        val already = live.any { it.anchorOffset == off }
                        if (!already) {
                            activateFloat(text, cfg, elem, off, rowY, x, allGlyphs.isNotEmpty() || pieceGlyphs.isNotEmpty(), live, placements)
                            restarted = true
                            // 回到本行起点，用新的区间把本行重新排一遍
                            break
                        }
                        // 占位符本身不占字宽；把所在 Piece 在占位符处切开，
                        // 保证 Piece.from/to 里的文字范围不包含占位符。
                        flushPiece()
                        off = spanEnd
                        pieceStartX = x
                        continue
                    }
                    // 行内媒体：顶边对齐本行第一行文字顶（不再是中线居中大 glyph）
                    val w = elem.flowWidthPx().coerceAtLeast(1f)
                    val h = elem.flowHeightPx().coerceAtLeast(1f)
                    if (pieceGlyphs.isNotEmpty() && x + w > iv.x1 + 0.01f) {
                        flushPiece()
                        break
                    }
                    val g = Glyph(off, spanEnd, x, w, inlineBase.ascent, h + inlineBase.ascent, null, elem)
                    pieceGlyphs.add(g)
                    usedCol = iv
                    x += w
                    off = spanEnd
                    continue
                }

                // ── ReplacementSpan（公式/折叠等）────────────────────────
                val rep = coveringReplacement(text, off)
                if (rep != null) {
                    val spanEnd = replacementEnd(text, rep, off)
                    val m = measurer.measureReplacement(text, rep, off, spanEnd)
                    val w = m.width
                    if (pieceGlyphs.isNotEmpty() && x + w > iv.x1 + 0.01f) {
                        flushPiece()
                        break
                    }
                    val g = Glyph(off, spanEnd, x, w, m.ascent, m.descent, rep, null)
                    pieceGlyphs.add(g)
                    usedCol = iv
                    x += w
                    off = spanEnd
                    continue
                }

                // ── 普通文字（按 code point，避免拆坏 emoji）────────────
                val end = nextCodePoint(text, off)
                val m = measurer.measure(text, off, end)
                val w = m.width
                if (pieceGlyphs.isNotEmpty() && x + w > iv.x1 + 0.01f) {
                    flushPiece()
                    break
                }
                // 单个字比区间还宽：不能无限换行，独占放进去（会溢出但不丢字）
                val g = Glyph(off, end, x, w, m.ascent, m.descent, null, null)
                pieceGlyphs.add(g)
                usedCol = iv
                x += w
                off = end
            }
            flushPiece()
            if (jumpedTo >= 0) {
                intervalIdx = jumpedTo
            } else {
                // 一行只处理当前列：左栏文字写满后应在本列继续换行（下一行靠 activeCol 留在此列），
                // 不能在同一 y 把溢出文字挤到媒体另一边变成右栏（用户反馈“左边文字被挤到视频右边”）。
                break
            }
        }

        if (restarted) {
            return RowBuildResult(null, rowStart, true, false, false)
        }

        val base = inlineBase
        var minAscent = base.ascent
        var maxDescent = base.descent
        if (allGlyphs.isNotEmpty()) {
            // 非空行完全按本行实际字号算行高：小字号行可以变矮，塞进更多行
            minAscent = Float.MAX_VALUE
            maxDescent = -Float.MAX_VALUE
            for (g in allGlyphs) {
                minAscent = min(minAscent, g.ascent)
                maxDescent = max(maxDescent, g.descent)
            }
        }
        val baseH = lineHeight(minAscent, maxDescent, cfg)
        val minH = (maxDescent - minAscent).coerceAtLeast(1f)
        val h = (baseH + newlineExtra).coerceAtLeast(minH)
        val baseline = rowY - minAscent
        val row = Row(rowY, h, baseline, pieces, allGlyphs, intervals, rowStart, off, quoteIndent)
        return RowBuildResult(row, off, false, endedByNewline, endedByPageBreak, usedCol, skipBelowY)
    }

    private fun lineHeight(m: Measured, cfg: Config): Float =
        lineHeight(m.ascent, m.descent, cfg)

    private fun lineHeight(ascent: Float, descent: Float, cfg: Config): Float =
        ((descent - ascent) * cfg.lineSpacingMultiplier + cfg.lineSpacingExtra)
            .coerceAtLeast(1f)

    /** 媒体下方留白 = 行距额外量，使媒体上方（上一行行距）与下方文字视觉距离一致。 */
    private fun mediaVSpace(cfg: Config): Float = cfg.lineSpacingExtra.coerceAtLeast(0f)

    private fun intervalsFor(
        y: Float, live: List<LiveFloat>, cfg: Config
    ): List<Interval> {
        // 有显式媒体：文字区域统一由「媒体几何 → 左/中/右区域」算出（不再按行临时猜 + 对齐死带）
        val explicitBottom = live.filter { it.explicit }.maxOfOrNull { it.y1 } ?: -1f
        if (explicitRegions.isNotEmpty() || explicitBottom >= 0f) {
            if (y >= explicitBottom - 0.5f) return listOf(Interval(0f, cfg.contentWidth))
            val at = FlowRegions.regionsAt(explicitRegions, y)
            return at.map { Interval(it.x0, it.x1) }.sortedBy { it.x0 }
        }
        val active = live.filter { it.y0 <= y + 0.001f && it.y1 > y + 0.001f }
        if (active.isEmpty()) return listOf(Interval(0f, cfg.contentWidth))

        val occupied = ArrayList<Interval>()
        for (f in active) {
            // 显式媒体之间是真实留下的缝隙：文字安全边用较小值（≈0.25 字宽），
            // 这样 2 张图/视频之间的窄缝也可以作为窄文字列，用户可缩小字号塞 1 个字。
            val pad = if (f.explicit) cfg.textMediaGapPx.coerceAtLeast(0f) else cfg.mediaGapPx
            val a = (f.x0 - pad).coerceIn(0f, cfg.contentWidth)
            val b = (f.x1 + pad).coerceIn(0f, cfg.contentWidth)
            if (b > a + 0.01f) occupied.add(Interval(a, b))
        }
        occupied.sortBy { it.x0 }
        val merged = ArrayList<Interval>()
        for (o in occupied) {
            if (merged.isEmpty() || o.x0 > merged.last().x1 + 0.01f) {
                merged.add(Interval(o.x0, o.x1))
            } else {
                val last = merged.removeAt(merged.size - 1)
                merged.add(Interval(last.x0, max(last.x1, o.x1)))
            }
        }
        val out = ArrayList<Interval>()
        var cur = 0f
        for (m in merged) {
            if (m.x0 > cur + 1f) out.add(Interval(cur, m.x0))
            cur = max(cur, m.x1)
        }
        if (cur < cfg.contentWidth - 1f) out.add(Interval(cur, cfg.contentWidth))
        // 媒体把整行横向占满时返回空区间；排版主循环会把文字行跳到媒体下方，避免压字。
        if (out.isEmpty()) return out

        // 太窄的缝（不足约 0.7 字宽）不作为可写文字区：否则文字会被塞进几像素的窄缝里溢出、压到媒体。
        val minTextW = (cfg.baseFontPx * 0.7f).coerceAtLeast(1f)
        val usableOut = out.filter { it.x1 - it.x0 >= minTextW }
        // 并排媒体高度不同：较矮的那张结束后，它下方的文字列要和它的左/右边缘对齐，
        // 不能从较高媒体的边缘一路铺进原缝隙/压到较矮媒体的左边界以内。
        val activeExplicit = active.filter { it.explicit }
        if (activeExplicit.isNotEmpty()) {
            val band = cfg.baseFontPx * 1.2f
            val ended = live.filter { it.explicit && it.y1 <= y + 0.5f && it.y0 < y - 0.5f }
            if (ended.isNotEmpty()) {
                val adjusted = ArrayList<Interval>()
                for (iv in out) {
                    var nx0 = iv.x0
                    var nx1 = iv.x1
                    for (f in activeExplicit) {
                        if (f.x1 <= nx0 + 0.5f) {
                            // 区间在活跃媒体右侧：找同一顶带、已结束的右媒体，其下方列左缘 = 它的 x0
                            val align = ended.filter {
                                it !in activeExplicit &&
                                    kotlin.math.abs(it.y0 - f.y0) <= band &&
                                    it.x0 >= f.x1 - 0.5f &&
                                    it.x0 >= nx0 - 0.5f && it.x0 < nx1
                            }.maxOfOrNull { it.x0 }
                            if (align != null) nx0 = maxOf(nx0, align)
                        }
                        if (f.x0 >= nx1 - 0.5f) {
                            // 区间在活跃媒体左侧：找同一顶带、已结束的左媒体，其下方列右缘 = 它的 x1
                            val align = ended.filter {
                                it !in activeExplicit &&
                                    kotlin.math.abs(it.y0 - f.y0) <= band &&
                                    it.x1 <= f.x0 + 0.5f &&
                                    it.x1 > nx0 && it.x1 <= nx1 + 0.5f
                            }.minOfOrNull { it.x1 }
                            if (align != null) nx1 = minOf(nx1, align)
                        }
                    }
                    if (nx1 > nx0 + 1f) adjusted.add(Interval(nx0, nx1))
                }
                val usableAdjusted = adjusted.filter { it.x1 - it.x0 >= minTextW }
                if (usableAdjusted.isNotEmpty()) return usableAdjusted
                return emptyList()
            }
        }
        return usableOut
    }

    private fun activateFloat(
        text: Spanned,
        cfg: Config,
        elem: FlowElementSpan,
        offset: Int,
        rowY: Float,
        anchorX: Float,
        hasPrefix: Boolean,
        live: MutableList<LiveFloat>,
        placements: MutableList<Placement>
    ) {
        val rawW = elem.flowWidthPx().coerceAtLeast(1f)
        val rawH = elem.flowHeightPx().coerceAtLeast(1f)
        // 始终给文字留一条窄列（用户说过“硬缩成窄列也可以”），避免浮动块吃满整行导致死循环
        val minColumn = min(cfg.baseFontPx * 2f, cfg.contentWidth * 0.25f)
        val maxW = (cfg.contentWidth - cfg.mediaGapPx - minColumn).coerceAtLeast(1f)
        var w = rawW.coerceAtMost(maxW)
        // 左浮媒体如果插在一行文字后面（光标处已有前置文字），锚在文字右侧，
        // 而不是跳回整页最左边把前面的文字挤到右边。
        val gap = cfg.mediaGapPx
        val anchorAfterText = hasPrefix && anchorX > 0.5f && elem.flowMode() != Doc.FloatMode.INLINE
        var x0 = when (elem.flowMode()) {
            Doc.FloatMode.RIGHT -> cfg.contentWidth - w
            Doc.FloatMode.CENTER -> (cfg.contentWidth - w) / 2f
            else -> if (anchorAfterText && anchorX + gap <= cfg.contentWidth - minColumn - gap) {
                anchorX + gap
            } else 0f
        }
        if (x0 > 0f && x0 + w > cfg.contentWidth) {
            w = (cfg.contentWidth - x0).coerceAtLeast(1f)
        }
        val h = if (rawW > 0f) rawH * (w / rawW) else rawH
        // 同一行多个浮动媒体：按当前活跃浮动块的矩形做避让（可用空间不够时再退让重叠）
        val active = live.filter { it.y0 < rowY + h && it.y1 > rowY }
        fun overlaps(x: Float): Boolean = active.any {
            x < it.x1 + gap && x + w + gap > it.x0
        }
        if (active.isNotEmpty() && overlaps(x0)) {
            // 先尝试从左往右塞：放在已有块右边
            var cand = 0f
            for (f in active.sortedBy { it.x0 }) {
                if (cand + w + gap > f.x0 && cand < f.x1 + gap) cand = f.x1 + gap
            }
            if (cand + w <= cfg.contentWidth + 0.5f) {
                x0 = cand
            } else {
                // 再从右往左塞：放在已有块左边
                var candR = cfg.contentWidth - w
                for (f in active.sortedByDescending { it.x1 }) {
                    if (candR < f.x1 + gap && candR + w + gap > f.x0) candR = f.x0 - gap - w
                }
                if (candR >= -0.5f) x0 = candR.coerceAtLeast(0f)
            }
        }
        // 横向实在放不下（例如先插了一张大图，再插一个大视频）：
        // 不能回退到重叠位置，而是把新浮块换到已占浮块的下方（保留 mediaGap 间距）。
        fun defaultModeX(): Float = when (elem.flowMode()) {
            Doc.FloatMode.RIGHT -> cfg.contentWidth - w
            Doc.FloatMode.CENTER -> (cfg.contentWidth - w) / 2f
            else -> 0f
        }
        var y0 = rowY
        var wrapGuard = 0
        val wrapLimit = live.size + 2
        while (wrapGuard++ < wrapLimit) {
            val blocking = live.filter {
                it.y0 < y0 + h + 0.01f && it.y1 > y0 - 0.01f &&
                    x0 < it.x1 + gap && x0 + w + gap > it.x0
            }
            if (blocking.isEmpty()) break
            val ny = blocking.maxOf { it.y1 } + gap
            if (ny <= y0 + 0.01f) break
            y0 = ny
            // 换到新一行后，左右/居中浮动回到该模式的标准 x，不再沿用旧行的文字锚点 x
            x0 = defaultModeX()
        }
        val x1 = x0 + w
        val f = LiveFloat(offset, x0, x1, y0, y0 + h, elem.flowMode(), elem.flowKind(), elem)
        live.add(f)
        placements.add(Placement(offset, x0, y0, w, h, elem.flowMode(), elem.flowKind(), elem))
    }

    private fun coveringElement(text: Spanned, off: Int): FlowElementSpan? {
        val spans = text.getSpans(off, (off + 1).coerceAtMost(text.length), FlowElementSpan::class.java)
        return spans.firstOrNull {
            val s = text.getSpanStart(it); val e = text.getSpanEnd(it)
            s <= off && off < e
        }
    }

    private fun elementEnd(text: Spanned, elem: FlowElementSpan, off: Int): Int =
        text.getSpanEnd(elem).coerceIn(off + 1, text.length)

    private fun coveringReplacement(text: Spanned, off: Int): ReplacementSpan? {
        val spans = text.getSpans(off, (off + 1).coerceAtMost(text.length), ReplacementSpan::class.java)
        return spans.firstOrNull {
            val s = text.getSpanStart(it); val e = text.getSpanEnd(it)
            s <= off && off < e
        }
    }

    private fun replacementEnd(text: Spanned, span: ReplacementSpan, off: Int): Int =
        text.getSpanEnd(span).coerceIn(off + 1, text.length)

    private fun nextCodePoint(text: CharSequence, off: Int): Int {
        if (off + 1 < text.length) {
            val c = text[off]
            val d = text[off + 1]
            if (Character.isHighSurrogate(c) && Character.isLowSurrogate(d)) return off + 2
        }
        return off + 1
    }
}
