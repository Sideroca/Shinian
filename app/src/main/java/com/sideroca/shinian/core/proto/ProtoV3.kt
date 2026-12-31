package com.sideroca.shinian.core.proto

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

// ───────────────────────── 数据模型（原型） ─────────────────────────

data class BlockId(val v: String)
data class Point(val x: Float, val y: Float)
data class XSpan(val x0: Float, val x1: Float) {
    val width: Float get() = x1 - x0
    val center: Float get() = (x0 + x1) / 2f
}

data class ScaleRun(val start: Int, val end: Int, val scale: Float)

/** 段落：内容连续，不因媒体插入拆分。hint 是列偏好（页内点），不是持久流归属。 */
data class Paragraph(
    val id: BlockId,
    val text: String,
    val scales: List<ScaleRun> = emptyList(),
    val hint: Point? = null
)

/** 媒体在文中的逻辑锚点：media 位于 text 的 offset 位置（前为 0..offset，后为 offset..末尾）。 */
data class MediaAnchor(val paragraphId: BlockId, val offset: Int)

enum class ShapeKind { RECT, POLYGON }
enum class TextFlow { RECT, CONTOUR }

/** 单一面积矩形；shape 只决定裁剪/轮廓，不另设显示尺寸。 */
data class MediaPlacement(
    val x: Float, val y: Float, val w: Float, val h: Float,
    val shape: ShapeKind = ShapeKind.RECT,
    val polygon: List<Point> = emptyList(), // 归一化 0..1
    val textFlow: TextFlow = TextFlow.RECT,
    val rotationDeg: Float = 0f
)

data class MediaBlock(val id: BlockId, val placement: MediaPlacement, val anchor: MediaAnchor? = null)

data class Article(val paragraphs: List<Paragraph>, val media: List<MediaBlock> = emptyList()) {
    fun paragraphIndex(id: BlockId): Int = paragraphs.indexOfFirst { it.id == id }
}

data class LayoutConfig(
    val contentWidth: Float,
    val baseFontPx: Float = 20f,
    val textGap: Float = 4f,
    val minTextWidth: Float = 16f,
    val lineSpacing: Float = 0f,
    /** Android 宿主可注入真实 Paint 测量；纯 JVM 原型默认走内置公式。 */
    val measureChar: ((Char, Float) -> Float)? = null,
    /** 返回 (正值 ascent, 正值 descent)，与绘制同一字体。 */
    val measureVertical: ((Float) -> Pair<Float, Float>)? = null
)

// ───────────────────────── 几何/障碍并集 ─────────────────────────

data class RectF(val left: Float, val top: Float, val right: Float, val bottom: Float)

fun rotatePoint(p: Point, cx: Float, cy: Float, deg: Float): Point {
    if (abs(deg) < 0.001f) return p
    val rad = Math.toRadians(deg.toDouble())
    val c = Math.cos(rad).toFloat()
    val s = Math.sin(rad).toFloat()
    val dx = p.x - cx
    val dy = p.y - cy
    return Point(cx + dx * c - dy * s, cy + dx * s + dy * c)
}

fun mediaPolygon(m: MediaPlacement): List<Point> {
    val base = when {
        m.shape == ShapeKind.POLYGON && m.textFlow == TextFlow.CONTOUR && m.polygon.size >= 3 ->
            m.polygon.map { Point(m.x + it.x.coerceIn(0f, 1f) * m.w, m.y + it.y.coerceIn(0f, 1f) * m.h) }
        else -> listOf(
            Point(m.x, m.y), Point(m.x + m.w, m.y),
            Point(m.x + m.w, m.y + m.h), Point(m.x, m.y + m.h)
        )
    }
    val cx = m.x + m.w / 2f
    val cy = m.y + m.h / 2f
    return base.map { rotatePoint(it, cx, cy, m.rotationDeg) }
}

fun polygonBounds(pts: List<Point>): RectF {
    var l = Float.MAX_VALUE; var t = Float.MAX_VALUE
    var r = -Float.MAX_VALUE; var b = -Float.MAX_VALUE
    for (p in pts) {
        if (p.x < l) l = p.x; if (p.x > r) r = p.x
        if (p.y < t) t = p.y; if (p.y > b) b = p.y
    }
    return RectF(l, t, r, b)
}

/** 单扫描线多边形占用（even-odd，凹多边形/多环都可）。 */
fun polygonSpansAt(poly: List<Point>, y: Float): List<XSpan> {
    if (poly.size < 3) return emptyList()
    val xs = ArrayList<Float>()
    var j = poly.size - 1
    for (i in poly.indices) {
        val a = poly[j]; val b = poly[i]
        if ((a.y <= y && b.y > y) || (b.y <= y && a.y > y)) {
            val t = (y - a.y) / (b.y - a.y)
            xs.add(a.x + t * (b.x - a.x))
        }
        j = i
    }
    if (xs.size < 2) return emptyList()
    xs.sort()
    val out = ArrayList<XSpan>()
    var i = 0
    while (i + 1 < xs.size) {
        val l = xs[i]; val r = xs[i + 1]
        if (r > l + 0.01f) out.add(XSpan(l, r))
        i += 2
    }
    return out
}

fun mergeSpans(spans: List<XSpan>, cw: Float): List<XSpan> {
    if (spans.isEmpty()) return emptyList()
    val sorted = spans.map { XSpan(it.x0.coerceIn(0f, cw), it.x1.coerceIn(0f, cw)) }
        .filter { it.x1 > it.x0 + 0.001f }.sortedBy { it.x0 }
    val out = ArrayList<XSpan>()
    for (s in sorted) {
        val last = out.lastOrNull()
        if (last != null && s.x0 <= last.x1 + 0.01f) {
            out[out.size - 1] = XSpan(last.x0, max(last.x1, s.x1))
        } else out.add(s)
    }
    return out
}

fun complementSpans(occupied: List<XSpan>, cw: Float): List<XSpan> {
    val merged = mergeSpans(occupied, cw)
    val out = ArrayList<XSpan>()
    var cur = 0f
    for (s in merged) {
        if (s.x0 > cur + 0.01f) out.add(XSpan(cur, s.x0))
        cur = max(cur, s.x1)
    }
    if (cw > cur + 0.01f) out.add(XSpan(cur, cw))
    return out
}

fun pointInPolygon(poly: List<Point>, x: Float, y: Float): Boolean {
    var inside = false
    var j = poly.size - 1
    for (i in poly.indices) {
        val a = poly[j]; val b = poly[i]
        if (((a.y > y) != (b.y > y)) &&
            (x < (b.x - a.x) * (y - a.y) / (b.y - a.y) + a.x)) inside = !inside
        j = i
    }
    return inside
}

class PlacedMedia(val block: MediaBlock, val polygon: List<Point>, val bounds: RectF)

class ObstacleField(val placed: List<PlacedMedia>, val config: LayoutConfig) {
    private val cw = config.contentWidth
    private val gap = config.textGap
    private val vertexYs: List<Float> = placed.flatMap { p -> p.polygon.map { it.y } }.distinct().sorted()

    /** 某扫描线所有媒体占用区间先合并：重叠只算一次；可带文字-媒体 gap。 */
    fun occupiedAt(y: Float, expandGap: Boolean = true): List<XSpan> {
        val raw = ArrayList<XSpan>()
        for (pm in placed) {
            for (s in polygonSpansAt(pm.polygon, y)) {
                val l = if (expandGap) s.x0 - gap else s.x0
                val r = if (expandGap) s.x1 + gap else s.x1
                raw.add(XSpan(l.coerceIn(0f, cw), r.coerceIn(0f, cw)))
            }
        }
        return mergeSpans(raw, cw)
    }

    /** 整个行带 y0 到 y1 都要避开媒体（用顶点+端点采样取并集）。 */
    fun freeSpans(y0: Float, y1: Float, allowCaretOnly: Boolean = false): List<XSpan> {
        val ys = sortedSetOf(y0, y1, (y0 + y1) / 2f)
        for (v in vertexYs) if (v > y0 + 0.01f && v < y1 - 0.01f) ys.add(v)
        val occupied = ArrayList<XSpan>()
        for (y in ys) occupied.addAll(occupiedAt(y, expandGap = true).map { XSpan(it.x0, it.x1) })
        val free = complementSpans(occupied, cw)
        return if (allowCaretOnly) free.filter { it.width > 0.01f }
        else free.filter { it.width >= config.minTextWidth - 0.01f }
    }

    /** 媒体完全重叠时，被完全盖住的媒体 id（前端叠放提示用；排版不关心）。 */
    fun fullyCoveredIds(): List<BlockId> {
        val out = ArrayList<BlockId>()
        for (i in placed.indices) {
            val a = placed[i]
            for (j in placed.indices) {
                if (i == j) continue
                val b = placed[j]
                val ab = polygonBounds(a.polygon); val bb = polygonBounds(b.polygon)
                val covered = ab.left >= bb.left - 0.01f && ab.top >= bb.top - 0.01f &&
                    ab.right <= bb.right + 0.01f && ab.bottom <= bb.bottom + 0.01f
                if (covered && j > i) { out.add(a.block.id); break }
            }
        }
        return out
    }
}

// ───────────────────────── 排版结果 ─────────────────────────

data class Glyph(
    val blockId: BlockId, val from: Int, val to: Int,
    val x: Float, val width: Float, val ascent: Float, val descent: Float,
    val scale: Float, val hang: Boolean = false
)

data class LineSegment(
    val blockId: BlockId, val start: Int, val end: Int,
    val x0: Float, val x1: Float, val glyphs: List<Glyph>
)

data class VisualLine(
    val index: Int, val y: Float, val height: Float, val baseline: Float,
    val segments: List<LineSegment>
) {
    val bottom: Float get() = y + height
}

enum class Affinity { UPSTREAM, DOWNSTREAM }
data class CaretPos(val blockId: BlockId, val offset: Int, val affinity: Affinity = Affinity.DOWNSTREAM)
data class CaretSlot(val lineIndex: Int, val segmentIndex: Int, val x: Float, val top: Float, val bottom: Float)
data class VirtualCaret(val point: Point, val insertAfterParagraph: Int)

sealed interface Hit {
    data class Content(val caret: CaretPos, val slot: CaretSlot?) : Hit
    data class Media(val id: BlockId) : Hit
    data class Blank(val virtual: VirtualCaret) : Hit
}

data class Layout(
    val article: Article,
    val config: LayoutConfig,
    val lines: List<VisualLine>,
    val media: List<PlacedMedia>,
    val obstacles: ObstacleField
) {
    fun paragraphIndex(id: BlockId): Int = article.paragraphs.indexOfFirst { it.id == id }

    /** 某内容位置的全部视觉槽（可能多个：换行边界、行内段边界、悬挂标点）。 */
    fun caretSlots(blockId: BlockId, offset: Int): List<CaretSlot> {
        val out = ArrayList<CaretSlot>()
        for ((li, line) in lines.withIndex()) {
            for ((si, seg) in line.segments.withIndex()) {
                if (seg.blockId != blockId) continue
                if (offset < seg.start || offset > seg.end) continue
                var x = seg.x0
                if (seg.glyphs.isNotEmpty()) {
                    val first = seg.glyphs.first()
                    val last = seg.glyphs.last()
                    x = when {
                        offset <= first.from -> first.x
                        offset >= last.to -> if (last.hang) seg.x1 else last.x + last.width
                        else -> {
                            var found = false
                            var computed = last.x + last.width
                            for (g in seg.glyphs) {
                                if (offset in g.from..g.to) {
                                    computed = when {
                                        g.hang -> min(seg.x1, g.x)
                                        offset <= g.from -> g.x
                                        offset >= g.to -> g.x + g.width
                                        else -> g.x + g.width * (offset - g.from) / max(1, g.to - g.from)
                                    }
                                    found = true; break
                                }
                            }
                            computed
                        }
                    }
                    x = x.coerceIn(seg.x0, seg.x1)
                }
                out.add(CaretSlot(li, si, x, line.y, line.bottom))
            }
        }
        return out
    }

    fun resolveCaret(pos: CaretPos, preferred: Pair<Int, Int>? = null): CaretSlot? {
        val slots = caretSlots(pos.blockId, pos.offset)
        if (slots.isEmpty()) return null
        if (preferred != null) {
            slots.firstOrNull { it.lineIndex == preferred.first && it.segmentIndex == preferred.second }?.let { return it }
        }
        return if (pos.affinity == Affinity.UPSTREAM) slots.first() else slots.last()
    }

    fun hitTest(rawX: Float, rawY: Float): Hit {
        val x = rawX.coerceIn(0f, config.contentWidth)
        val y = rawY.coerceAtLeast(0f)
        // 媒体优先（后画的在上）
        for (pm in media.asReversed()) {
            if (pointInPolygon(pm.polygon, x, y)) return Hit.Media(pm.block.id)
        }
        // 行带内：只有在某个 segment 的横向范围内（或悬挂 glyph 视觉盒内）才算命中内容
        val candidates = lines.filter { y >= it.y - 0.01f && y < it.bottom }
        // 点在文字上方：落到第 1 行最左（交互规则），不是任意虚拟光标
        val firstLine = lines.minByOrNull { it.y }
        if (candidates.isEmpty() && firstLine != null && y < firstLine.y - 0.01f) {
            val seg = firstLine.segments.firstOrNull() ?: return Hit.Blank(VirtualCaret(Point(x, y), -1))
            val caret = CaretPos(seg.blockId, seg.start, Affinity.UPSTREAM)
            return Hit.Content(caret, slotAt(seg, seg.start))
        }
        for (line in candidates) {
            val seg = line.segments.firstOrNull { s ->
                x >= s.x0 - 0.01f && x <= s.x1 + 0.01f ||
                    (s.glyphs.isNotEmpty() && s.glyphs.any { g -> g.hang && x >= g.x - 0.01f && x <= g.x + g.width + 0.01f })
            } ?: continue
            var offset = seg.start
            var aff = Affinity.UPSTREAM
            if (seg.glyphs.isEmpty()) {
                offset = seg.start
            } else {
                var hit: Pair<Int, Affinity>? = null
                for (g in seg.glyphs) {
                    if (x >= g.x - 0.01f && x <= g.x + g.width + 0.01f) {
                        hit = if (x < g.x + g.width / 2f) g.from to Affinity.UPSTREAM
                        else g.to to Affinity.DOWNSTREAM
                        break
                    }
                }
                if (hit == null) {
                    hit = if (x < seg.glyphs.first().x) seg.glyphs.first().from to Affinity.UPSTREAM
                    else seg.glyphs.last().to to Affinity.DOWNSTREAM
                }
                offset = hit.first; aff = hit.second
            }
            val caret = CaretPos(seg.blockId, offset, aff)
            val slot = slotAt(seg, offset)
            return Hit.Content(caret, slot)
        }
        // 空白：给出虚拟光标 + 确定的插入段落位置
        var insertAfter = -1
        for ((pi, p) in article.paragraphs.withIndex()) {
            val linesOf = lines.filter { l -> l.segments.any { it.blockId == p.id } }
            val leftOverlap = linesOf.any { l ->
                y >= l.y - 0.01f && y <= l.bottom + 0.01f &&
                    l.segments.any { s -> s.x0 < x - 0.01f && s.blockId == p.id }
            }
            if (leftOverlap) insertAfter = max(insertAfter, pi)
        }
        if (insertAfter < 0) {
            for ((pi, p) in article.paragraphs.withIndex()) {
                if (lines.any { l -> l.segments.any { it.blockId == p.id } && l.bottom <= y + 0.01f })
                    insertAfter = max(insertAfter, pi)
            }
        }
        // 空白处虚拟光标：吸附到该行带可用 span 的左缘，保证落点一定能输入
        val probeH = config.baseFontPx.coerceAtLeast(8f)
        val spans = obstacles.freeSpans(y, y + probeH).ifEmpty { obstacles.freeSpans(y, y + 1f) }
        val span = spans.minByOrNull { s ->
            when {
                x < s.x0 -> s.x0 - x
                x > s.x1 -> x - s.x1
                else -> 0f
            }
        }
        val snapX = span?.x0 ?: x
        return Hit.Blank(VirtualCaret(Point(snapX, y), insertAfter))
    }

    private fun segDistance(seg: LineSegment, x: Float): Float = when {
        x < seg.x0 -> seg.x0 - x
        x > seg.x1 -> x - seg.x1
        else -> 0f
    }

    private fun slotAt(seg: LineSegment, offset: Int): CaretSlot? {
        for ((li, line) in lines.withIndex()) {
            for ((si, s) in line.segments.withIndex()) {
                if (s === seg) {
                    val slots = caretSlots(seg.blockId, offset)
                    return slots.firstOrNull { it.lineIndex == li && it.segmentIndex == si } ?: slots.firstOrNull()
                }
            }
        }
        return null
    }
}

// ───────────────────────── 排版引擎 ─────────────────────────

class LayoutEngine(val config: LayoutConfig) {
    private val hangables = "。，、；：？！".toSet()

    fun layout(article: Article): Layout {
        val placed = article.media.map {
            val poly = mediaPolygon(it.placement)
            PlacedMedia(it, poly, polygonBounds(poly))
        }
        val obstacles = ObstacleField(placed, config)
        val lines = ArrayList<VisualLine>()
        var lastSpan: XSpan? = null

        for (p in article.paragraphs) {
            val hint = p.hint
            var y = hint?.y?.coerceAtLeast(0f) ?: (lines.maxOfOrNull { it.bottom } ?: 0f)
            val xPref = hint?.x ?: lastSpan?.x0 ?: 0f
            if (p.text.isEmpty()) {
                val fs = fontSize(p, 0)
                val (a, d) = metricsFor(fs)
                val h = a + d + config.lineSpacing
                val span = chooseSpan(obstacles.freeSpans(y, y + h), xPref)
                    ?: XSpan(0f, config.contentWidth)
                lines.add(
                    VisualLine(
                        lines.size, y, h, y + a,
                        listOf(LineSegment(p.id, 0, 0, span.x0, span.x1, emptyList()))
                    )
                )
                lastSpan = span
                continue
            }
            var off = 0
            var guard = 0
            while (off < p.text.length && guard++ < 10000) {
                val fs0 = fontSize(p, off)
                val (a0, d0) = metricsFor(fs0)
                val h0 = a0 + d0 + config.lineSpacing
                var span = chooseSpan(obstacles.freeSpans(y, y + h0), xPref)
                var tries = 0
                while (span == null && tries++ < 20000) {
                    y += 1f
                    span = chooseSpan(obstacles.freeSpans(y, y + h0), xPref)
                }
                val firstSpan = span ?: break
                var shaped = shape(p, off, p.text.length, firstSpan)
                var lineH = max(1f, shaped.maxAscent + shaped.maxDescent + config.lineSpacing)
                // 用真实行高重查 span
                val span2 = chooseSpan(obstacles.freeSpans(y, y + lineH), xPref)
                if (span2 != null && (span2.x0 != firstSpan.x0 || span2.x1 != firstSpan.x1)) {
                    shaped = shape(p, off, p.text.length, span2)
                    lineH = max(1f, shaped.maxAscent + shaped.maxDescent + config.lineSpacing)
                }
                val chosen = span2 ?: firstSpan
                val fullWidthSpan = chosen.x0 <= 0.5f && chosen.x1 >= config.contentWidth - 0.5f
                val anchorAtEnd = article.media.any { m ->
                    val a = m.anchor
                    a != null && a.paragraphId == p.id && a.offset == shaped.next
                }
                // 右列文字进入媒体下方整行区时保持右对齐，不能掉到最左边
                val rightAligned = hint != null && hint.x > config.contentWidth * 0.55f &&
                    fullWidthSpan && !anchorAtEnd
                var glyphs = shaped.glyphs
                if (rightAligned && glyphs.isNotEmpty()) {
                    val use = glyphs.filter { !it.hang }.ifEmpty { glyphs }
                    val rightEdge = use.maxOf { it.x + it.width }
                    val shift = chosen.x1 - rightEdge
                    if (shift > 0.01f) glyphs = glyphs.map { it.copy(x = it.x + shift) }
                }
                val segments = ArrayList<LineSegment>()
                segments.add(LineSegment(p.id, off, shaped.next, chosen.x0, chosen.x1, glyphs))

                // 同一段落在媒体锚点处：只允许继续到“这个锚点媒体正右侧”的 span（同一列内），
                // 不能跨过已有媒体跳到另一列（否则左边文字会跑到最右边去）。
                var lineEnd = shaped.next
                var maxAsc = shaped.maxAscent
                var maxDesc = shaped.maxDescent
                val anchorMedia = article.media.firstOrNull { m ->
                    val a = m.anchor
                    a != null && a.paragraphId == p.id && a.offset == lineEnd &&
                        m.placement.y < y + lineH && m.placement.y + m.placement.h > y
                }
                if (anchorMedia != null && lineEnd < p.text.length) {
                    val mediaRight = anchorMedia.placement.x + anchorMedia.placement.w + config.textGap
                    val rightSpans = obstacles.freeSpans(y, y + lineH)
                        .filter { it.x0 >= chosen.x1 - 0.5f && it.x1 > it.x0 + 0.01f }
                    val right = rightSpans.firstOrNull { abs(it.x0 - mediaRight) <= 2f }
                    if (right != null) {
                        val shaped2 = shape(p, lineEnd, p.text.length, right)
                        if (shaped2.glyphs.isNotEmpty()) {
                            segments.add(LineSegment(p.id, lineEnd, shaped2.next, right.x0, right.x1, shaped2.glyphs))
                            lineEnd = shaped2.next
                            maxAsc = max(maxAsc, shaped2.maxAscent)
                            maxDesc = max(maxDesc, shaped2.maxDescent)
                        }
                    }
                }
                val height = max(1f, maxAsc + maxDesc + config.lineSpacing)
                // 冲突只按实际字形范围算：左右两列短行可以在同一 y 带共存（左左对齐、右右对齐）
                val conflict = lines.firstOrNull { l ->
                    l.bottom > y + 0.01f && l.y < y + height - 0.01f &&
                        segmentsConflict(segments, l.segments)
                }
                if (conflict != null) {
                    y = conflict.bottom + config.lineSpacing
                    continue
                }
                val baseline = y + maxAsc
                lines.add(VisualLine(lines.size, y, height, baseline, segments))
                lastSpan = segments.last().let { XSpan(it.x0, it.x1) }
                y += height
                off = lineEnd
                if (off <= segments.first().start) break // safety
            }
        }
        return Layout(article, config, lines, placed, obstacles)
    }

    private fun glyphExtent(seg: LineSegment): Pair<Float, Float> {
        val gs = seg.glyphs.filter { !it.hang }.ifEmpty { seg.glyphs }
        if (gs.isEmpty()) return seg.x0 to seg.x1
        return gs.minOf { it.x } to gs.maxOf { it.x + it.width }
    }

    private fun segmentsConflict(a: List<LineSegment>, b: List<LineSegment>): Boolean {
        for (sa in a) {
            val ea = glyphExtent(sa)
            for (sb in b) {
                val eb = glyphExtent(sb)
                if (ea.second > eb.first + 0.5f && ea.first < eb.second - 0.5f) return true
            }
        }
        return false
    }

    private fun chooseSpan(spans: List<XSpan>, xPref: Float): XSpan? {
        if (spans.isEmpty()) return null
        return spans.minWithOrNull(compareBy<XSpan>(
            { if (xPref >= it.x0 - 0.01f && xPref <= it.x1 + 0.01f) 0f else min(abs(xPref - it.x0), abs(xPref - it.x1)) },
            { -it.width }
        ))
    }

    private fun fontSize(p: Paragraph, offset: Int): Float {
        var scale = 1f
        for (r in p.scales) if (offset >= r.start && offset < r.end) scale = r.scale
        return config.baseFontPx * scale
    }

    private fun charWidth(ch: Char, fs: Float): Float =
        config.measureChar?.invoke(ch, fs) ?: if (ch.code < 128) fs * 0.55f else fs

    private fun metricsFor(fs: Float): Pair<Float, Float> =
        config.measureVertical?.invoke(fs) ?: (fs * 0.8f to fs * 0.2f)

    private data class ShapeResult(
        val glyphs: List<Glyph>, val next: Int, val maxAscent: Float, val maxDescent: Float, val xEnd: Float
    )

    private fun shape(p: Paragraph, start: Int, end: Int, span: XSpan): ShapeResult {
        val glyphs = ArrayList<Glyph>()
        var x = span.x0
        var off = start
        var hangTotal = 0f
        var hangLimit: Float? = null
        var maxAsc = 0f; var maxDesc = 0f
        while (off < end) {
            val ch = p.text[off]
            val fs = fontSize(p, off)
            val w = charWidth(ch, fs)
            val (asc, desc) = metricsFor(fs)
            if (x + w > span.x1 + 0.01f && glyphs.isNotEmpty()) {
                if (ch in hangables) {
                    val limit = hangLimit ?: w
                    if (hangTotal + w <= limit + 0.01f) {
                        glyphs.add(Glyph(p.id, off, off + 1, x, w, asc, desc, fs / config.baseFontPx, hang = true))
                        hangTotal += w
                        off++
                        continue
                    }
                }
                break
            }
            glyphs.add(Glyph(p.id, off, off + 1, x, w, asc, desc, fs / config.baseFontPx))
            x += w
            maxAsc = max(maxAsc, asc)
            maxDesc = max(maxDesc, desc)
            off++
        }
        if (glyphs.isNotEmpty() && maxAsc == 0f) {
            // 只有悬挂标点的极端情况
            maxAsc = config.baseFontPx * 0.8f
            maxDesc = config.baseFontPx * 0.2f
        }
        return ShapeResult(glyphs, off, maxAsc, maxDesc, x)
    }
}

// ───────────────────────── 编辑会话（内容命令） ─────────────────────────

data class Selection(val anchor: CaretPos, val focus: CaretPos)

class EditorSession(article: Article, val config: LayoutConfig, initialCaret: CaretPos? = null) {
    var article: Article = article
    var caret: CaretPos? = initialCaret
    var virtualCaret: VirtualCaret? = null
    var selection: Selection? = null
    var layout: Layout = LayoutEngine(config).layout(article)
        private set

    private data class Snap(val article: Article, val caret: CaretPos?, val virtual: VirtualCaret?, val selection: Selection?)
    private val undoStack = ArrayDeque<Snap>()
    private val redoStack = ArrayDeque<Snap>()
    private var idSeq = 0

    fun relayout() { layout = LayoutEngine(config).layout(article) }
    private fun pushUndo() {
        undoStack.addLast(Snap(article, caret, virtualCaret, selection))
        if (undoStack.size > 100) undoStack.removeFirst()
        redoStack.clear()
    }
    fun undo(): Boolean {
        val s = undoStack.removeLastOrNull() ?: return false
        redoStack.addLast(Snap(article, caret, virtualCaret, selection))
        article = s.article; caret = s.caret; virtualCaret = s.virtual; selection = s.selection
        relayout(); return true
    }
    fun redo(): Boolean {
        val s = redoStack.removeLastOrNull() ?: return false
        undoStack.addLast(Snap(article, caret, virtualCaret, selection))
        article = s.article; caret = s.caret; virtualCaret = s.virtual; selection = s.selection
        relayout(); return true
    }

    fun click(x: Float, y: Float): Hit {
        val hit = layout.hitTest(x, y)
        when (hit) {
            is Hit.Content -> { caret = hit.caret; virtualCaret = null }
            is Hit.Media -> { /* 媒体选中：原型不实现 */ }
            is Hit.Blank -> { caret = null; virtualCaret = hit.virtual }
        }
        selection = null
        return hit
    }

    fun selectText(anchor: CaretPos, focus: CaretPos) {
        selection = Selection(anchor, focus)
        caret = focus
        virtualCaret = null
    }
    fun clearSelection() { selection = null }

    fun copyAllText(): String = article.paragraphs.joinToString("\n") { it.text }

    fun selectedText(): String {
        val sel = selection ?: return ""
        var a = sel.anchor; var b = sel.focus
        var ai = article.paragraphIndex(a.blockId)
        var bi = article.paragraphIndex(b.blockId)
        if (ai < 0 || bi < 0) return ""
        if (ai > bi || (ai == bi && a.offset > b.offset)) { val t = a; a = b; b = t; val ti = ai; ai = bi; bi = ti }
        val sb = StringBuilder()
        for (i in ai..bi) {
            val p = article.paragraphs[i]
            val s = if (i == ai) a.offset.coerceIn(0, p.text.length) else 0
            val e = if (i == bi) b.offset.coerceIn(0, p.text.length) else p.text.length
            if (i > ai) sb.append('\n')
            sb.append(p.text.substring(s, e))
        }
        return sb.toString()
    }

    private fun nextBlockId(prefix: String) = BlockId("${prefix}_${idSeq++}")

    /** 光标右/左插入文本；插入到 anchor 同偏移时媒体保持在文字前（右侧输入）。 */
    fun insertText(text: String) {
        if (text.isEmpty()) return
        val v = virtualCaret
        if (v != null) {
            pushUndo()
            val insertAt = (v.insertAfterParagraph + 1).coerceIn(0, article.paragraphs.size)
            val p = Paragraph(nextBlockId("p"), text, hint = v.point)
            val ps = article.paragraphs.toMutableList().apply { add(insertAt, p) }
            article = article.copy(paragraphs = ps)
            caret = CaretPos(p.id, text.length)
            virtualCaret = null; selection = null
            relayout(); return
        }
        val pos = caret ?: return
        val idx = article.paragraphIndex(pos.blockId)
        if (idx < 0) return
        val p = article.paragraphs[idx]
        val at = pos.offset.coerceIn(0, p.text.length)
        pushUndo()
        val newText = p.text.substring(0, at) + text + p.text.substring(at)
        val newP = p.copy(text = newText)
        val ps = article.paragraphs.toMutableList().apply { set(idx, newP) }
        val newMedia = article.media.map { m ->
            val a = m.anchor
            if (a != null && a.paragraphId == p.id && a.offset > at) m.copy(anchor = a.copy(offset = a.offset + text.length))
            else m
        }
        article = article.copy(paragraphs = ps, media = newMedia)
        caret = pos.copy(offset = at + text.length, affinity = Affinity.DOWNSTREAM)
        selection = null
        relayout()
    }

    fun deleteBackward() {
        // 虚拟光标在空白行：退格先回上一视觉行末尾（只导航，不删字）
        val v = virtualCaret
        if (v != null) {
            val above = layout.lines.filter { it.bottom <= v.point.y + 0.5f }
                .minWithOrNull(compareBy<VisualLine>(
                    { line ->
                        line.segments.minOfOrNull { s ->
                            when {
                                v.point.x < s.x0 -> s.x0 - v.point.x
                                v.point.x > s.x1 -> v.point.x - s.x1
                                else -> 0f
                            }
                        } ?: Float.MAX_VALUE
                    },
                    { v.point.y - it.bottom }
                ))
            val seg = above?.segments?.lastOrNull() ?: return
            val block = article.paragraphs.firstOrNull { it.id == seg.blockId } ?: return
            caret = CaretPos(seg.blockId, seg.end.coerceIn(0, block.text.length), Affinity.DOWNSTREAM)
            virtualCaret = null
            selection = null
            return
        }
        val pos = caret ?: return
        val idx = article.paragraphIndex(pos.blockId)
        if (idx < 0) return
        val p = article.paragraphs[idx]
        val at = pos.offset.coerceIn(0, p.text.length)
        if (at <= 0) {
            // 空段落：退格移除该空段并回到上一段末尾
            if (p.text.isEmpty() && idx > 0) {
                val prev = article.paragraphs[idx - 1]
                pushUndo()
                val ps = article.paragraphs.toMutableList().apply { removeAt(idx) }
                val newMedia = article.media.map { m ->
                    val a = m.anchor
                    if (a != null && a.paragraphId == p.id) m.copy(anchor = MediaAnchor(prev.id, prev.text.length))
                    else m
                }
                article = article.copy(paragraphs = ps, media = newMedia)
                caret = CaretPos(prev.id, prev.text.length, Affinity.DOWNSTREAM)
                selection = null
                relayout()
                return
            }
            // 段首退格：同列上一段则合并；不同列则先导航到上方最近行末尾
            if (idx > 0) {
                val prev = article.paragraphs[idx - 1]
                val sameLane = abs((prev.hint?.x ?: 0f) - (p.hint?.x ?: 0f)) <= 1f
                if (sameLane) {
                    pushUndo()
                    val prevLen = prev.text.length
                    val merged = prev.copy(text = prev.text + p.text)
                    val ps = article.paragraphs.toMutableList()
                    ps[idx - 1] = merged
                    ps.removeAt(idx)
                    val newMedia = article.media.map { m ->
                        val a = m.anchor
                        if (a != null && a.paragraphId == p.id)
                            m.copy(anchor = MediaAnchor(prev.id, prevLen + a.offset))
                        else m
                    }
                    article = article.copy(paragraphs = ps, media = newMedia)
                    caret = CaretPos(prev.id, prevLen, Affinity.DOWNSTREAM)
                    selection = null
                    relayout()
                } else {
                    val line = layout.lines.filter { l -> l.segments.any { it.blockId == p.id } }
                        .minByOrNull { it.y }
                    val aboveSeg = line?.let { l ->
                        layout.lines.filter { it.bottom <= l.y + 0.5f }.maxByOrNull { it.bottom }
                            ?.segments?.lastOrNull()
                    }
                    if (aboveSeg != null) {
                        val blk = article.paragraphs.firstOrNull { it.id == aboveSeg.blockId }
                        if (blk != null) {
                            caret = CaretPos(aboveSeg.blockId, aboveSeg.end.coerceIn(0, blk.text.length), Affinity.DOWNSTREAM)
                            selection = null
                        }
                    }
                }
                return
            }
            return
        }
        pushUndo()
        val start = at - 1
        val newP = p.copy(text = p.text.removeRange(start, at))
        val ps = article.paragraphs.toMutableList().apply { set(idx, newP) }
        val newMedia = article.media.map { m ->
            val a = m.anchor
            if (a != null && a.paragraphId == p.id && a.offset > start) m.copy(anchor = a.copy(offset = a.offset - 1))
            else m
        }
        article = article.copy(paragraphs = ps, media = newMedia)
        caret = pos.copy(offset = start, affinity = Affinity.DOWNSTREAM)
        selection = null
        relayout()
    }

    fun deleteMedia(id: BlockId): Boolean {
        if (article.media.none { it.id == id }) return false
        pushUndo()
        article = article.copy(media = article.media.filter { it.id != id })
        relayout()
        return true
    }

    fun scaleMedia(id: BlockId, factor: Float): Boolean {
        val m = article.media.firstOrNull { it.id == id } ?: return false
        pushUndo()
        val np = m.placement.copy(w = m.placement.w * factor, h = m.placement.h * factor)
        article = article.copy(media = article.media.map { if (it.id == id) it.copy(placement = np) else it })
        relayout()
        return true
    }

    /**
     * 插入媒体：只新增媒体+anchor，不改段落文本。
     * 规则：自然尺寸上限；右侧剩余宽度优先；右区优先不得越出右边界；可缩到字形面积以下；只向下。
     */
    fun insertMedia(
        id: BlockId, naturalW: Float, naturalH: Float,
        shape: ShapeKind = ShapeKind.RECT, polygon: List<Point> = emptyList(),
        textFlow: TextFlow = TextFlow.RECT
    ): Boolean {
        var pos = caret
        var v = virtualCaret
        if (pos == null && v == null) return false

        val line: VisualLine
        val slot: CaretSlot
        val seg: LineSegment
        if (pos != null) {
            val s = layout.resolveCaret(pos) ?: return false
            slot = s
            line = layout.lines[s.lineIndex]
            seg = line.segments[s.segmentIndex]
        } else {
            // 虚拟插入点：先在点击处建一个空段落作为锚点
            val insertAt = (v!!.insertAfterParagraph + 1).coerceIn(0, article.paragraphs.size)
            val p = Paragraph(nextBlockId("p"), "", hint = v.point)
            pushUndo()
            val ps = article.paragraphs.toMutableList().apply { add(insertAt, p) }
            article = article.copy(paragraphs = ps)
            pos = CaretPos(p.id, 0)
            caret = pos; virtualCaret = null
            relayout()
            val s = layout.resolveCaret(pos) ?: return false
            slot = s; line = layout.lines[s.lineIndex]; seg = line.segments[s.segmentIndex]
        }

        val gap = config.textGap
        var y = line.y
        var mediaX: Float
        var maxW: Float
        val atLineStart = abs(slot.x - seg.x0) <= 0.5f
        if (atLineStart) {
            mediaX = seg.x0
            maxW = seg.x1 - seg.x0 - gap
        } else {
            mediaX = slot.x + gap
            maxW = seg.x1 - mediaX - gap
        }
        if (maxW < 1f) {
            // 右侧没有可用空间：只向下找（用全宽下方区域）
            y = (layout.lines.maxOfOrNull { it.bottom } ?: line.bottom) + config.lineSpacing
            mediaX = 0f
            maxW = config.contentWidth - gap
        }
        val scale = min(1f, maxW / naturalW.coerceAtLeast(0.01f))
        if (scale <= 0.001f) return false
        val w = naturalW * scale
        val h = naturalH * scale
        val placement = MediaPlacement(mediaX, y, w, h, shape, polygon, textFlow)
        val media = MediaBlock(id, placement, MediaAnchor(pos.blockId, pos.offset))
        val trial = article.copy(media = article.media + media)
        val tl = LayoutEngine(config).layout(trial)
        // 校验：不越过原右区
        val rightEdge = mediaX + w + gap
        if (rightEdge > seg.x1 + 0.5f && maxW + gap > seg.x1 - seg.x0 + 0.5f && seg.x1 < config.contentWidth - 0.5f) {
            return false
        }
        if (tl.lines.isEmpty() && tl.article.paragraphs.any { it.text.isNotEmpty() }) return false
        pushUndo()
        article = trial
        relayout()
        return true
    }

    /** 选中整段横向区域文字按回车：旧段移除，新空段落到区域外下一个可用区域。 */
    private fun wholeParagraphSelected(idx: Int): Boolean {
        val sel = selection ?: return false
        val p = article.paragraphs[idx]
        return sel.anchor.blockId == p.id && sel.focus.blockId == p.id &&
            min(sel.anchor.offset, sel.focus.offset) == 0 && max(sel.anchor.offset, sel.focus.offset) == p.text.length
    }

    fun enter(): Boolean {
        val v = virtualCaret
        if (v != null) {
            // 虚拟写入位按回车：就地在点击处生成一个空段落，不写入 '\n' 字符
            pushUndo()
            val insertAt = (v.insertAfterParagraph + 1).coerceIn(0, article.paragraphs.size)
            val p = Paragraph(nextBlockId("p"), "", hint = v.point)
            val ps = article.paragraphs.toMutableList().apply { add(insertAt, p) }
            article = article.copy(paragraphs = ps)
            caret = CaretPos(p.id, 0)
            virtualCaret = null; selection = null
            relayout(); return true
        }
        val pos = caret ?: return false
        val idx = article.paragraphIndex(pos.blockId)
        if (idx < 0) return false
        val p = article.paragraphs[idx]
        val off = pos.offset.coerceIn(0, p.text.length)
        pushUndo()

        if (wholeParagraphSelected(idx) && p.text.isNotEmpty()) {
            // 新段落到区域外下一个可用区域（原型：媒体底部之后或当前行底部）
            val line = layout.lines.filter { l -> l.segments.any { it.blockId == p.id } }.maxByOrNull { it.bottom }
            val curY = line?.y ?: 0f
            val mediaBottom = layout.media.filter { it.bounds.bottom > curY + 0.01f }
                .maxOfOrNull { it.bounds.bottom } ?: curY
            val nextY = max(mediaBottom + config.textGap, (line?.bottom ?: 0f) + config.lineSpacing)
            val newP = Paragraph(nextBlockId("p"), "", hint = Point(0f, nextY))
            val ps = article.paragraphs.toMutableList()
            ps.removeAt(idx); ps.add(idx, newP)
            val newMedia = article.media.map { m ->
                val a = m.anchor
                if (a != null && a.paragraphId == p.id) m.copy(anchor = a.copy(paragraphId = newP.id, offset = 0))
                else m
            }
            article = article.copy(paragraphs = ps, media = newMedia)
            caret = CaretPos(newP.id, 0); selection = null
            relayout(); return true
        }

        val firstText = p.text.substring(0, off)
        val secondText = p.text.substring(off, p.text.length)
        val secondId = nextBlockId("p")
        val caretSlot = layout.resolveCaret(pos)
        val caretLine = caretSlot?.let { layout.lines[it.lineIndex] }
        val paraLineIdx = caretLine?.let { cl ->
            layout.lines.filter { l -> l.segments.any { it.blockId == p.id } }.indexOfFirst { it.index == cl.index }
        } ?: -1
        val atLineStart = caretSlot != null && caretLine != null &&
            caretSlot.segmentIndex == 0 &&
            off == caretLine.segments.firstOrNull()?.start &&
            paraLineIdx > 0
        val secondHint = Point(
            caretSlot?.let { layout.lines[it.lineIndex].segments[it.segmentIndex].x0 } ?: (p.hint?.x ?: 0f),
            if (atLineStart) caretLine!!.y else (caretLine?.bottom ?: (p.hint?.y ?: 0f))
        )
        val first = p.copy(text = firstText)
        val second = Paragraph(secondId, secondText, hint = secondHint)
        val ps = article.paragraphs.toMutableList()
        ps[idx] = first
        ps.add(idx + 1, second)
        val newMedia = article.media.map { m ->
            val a = m.anchor
            if (a != null && a.paragraphId == p.id && a.offset > off) {
                m.copy(anchor = MediaAnchor(secondId, a.offset - off))
            } else m
        }
        article = article.copy(paragraphs = ps, media = newMedia)
        caret = CaretPos(secondId, 0); selection = null
        relayout()
        return true
    }
}

