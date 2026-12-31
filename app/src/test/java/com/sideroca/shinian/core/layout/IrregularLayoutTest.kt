package com.sideroca.shinian.core.layout

import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.LayoutContourMode
import com.sideroca.shinian.core.model.MediaBlock
import com.sideroca.shinian.core.model.MediaKind
import com.sideroca.shinian.core.model.MediaPlacement
import com.sideroca.shinian.core.model.MediaShape
import com.sideroca.shinian.core.model.StreamAnchor
import com.sideroca.shinian.core.model.StreamId
import com.sideroca.shinian.core.model.TextBlock
import com.sideroca.shinian.core.model.TextStream
import com.sideroca.shinian.core.model.TextStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 阶段 1：纯 JVM 多边形轮廓（斜边/凹口/旋转/非法回退）与逐行绕排。 */
class IrregularLayoutTest {
    private class M : TextMeasurer {
        override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
        override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) =
            TextMetrics(10f, -10f, 3f)
    }

    private val legacyCfg = StreamLayoutConfig(
        contentWidth = 300f, baseFontPx = 10f, lineSpacingMultiplier = 1f, lineSpacingExtra = 0f,
        textMediaGapPx = 5f, minTextWidth = 7f, mediaVerticalPad = 0f
    )
    private val newCfg = legacyCfg.copy(layoutMode = LayoutMode.POLYGON_V2)
    private val measurer = M()

    private fun article(
        text: String,
        placement: MediaPlacement,
        mediaId: String = "m",
        anchorX: Float = 299f,
        anchorY: Float = 1f
    ): Article {
        val m = BlockId(mediaId); val b = BlockId("b")
        return Article(
            id = "a",
            blocks = mapOf(
                m to MediaBlock(m, MediaKind.IMAGE),
                b to TextBlock(b, text)
            ),
            logicalOrder = listOf(m, b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(anchorX, anchorY), listOf(b))),
            mediaPlacements = mapOf(m to placement)
        )
    }

    private fun assertAllTextCovered(a: Article, page: PageLayoutResult) {
        for ((id, blk) in a.blocks) {
            if (blk !is TextBlock) continue
            val len = blk.text.length
            if (len == 0) continue
            val ivs = page.streams.asSequence().flatMap { it.lines.asSequence() }
                .filter { it.blockId == id && it.endOffset > it.startOffset }
                .map { it.startOffset.coerceIn(0, len) to it.endOffset.coerceIn(0, len) }
                .toList()
            for (i in 0 until len) {
                if (blk.text[i] == '\n' || blk.text[i] == '\r') continue
                val covered = ivs.any { i >= it.first && i < it.second }
                assertTrue("文字未覆盖 ${id.value} 第 $i 字", covered)
            }
        }
    }

    /** 断言每个字形盒都不压媒体多边形（采样字形上下区间）。 */
    private fun assertNoGlyphOverContour(a: Article, page: PageLayoutResult) {
        val outlines = a.mediaPlacements.mapNotNull { (bid, pl) ->
            if (pl.layoutContour == LayoutContourMode.OCCUPANCY_SHAPE) {
                MediaOutlines.fromPlacement(pl, page.config.contentWidth)?.copy(blockId = bid)
            } else null
        }
        if (outlines.isEmpty()) return
        for (st in page.streams) for (line in st.lines) for (g in line.glyphs) {
            val gx0 = g.x + 0.5f
            val gx1 = g.x + g.width - 0.5f
            if (gx1 <= gx0) continue
            val ys = listOf(
                line.y + 0.5f,
                (line.y + line.bottom) / 2f,
                line.bottom - 0.5f
            )
            for (o in outlines) for (y in ys) {
                for (occ in o.scanlineSpans(y)) {
                    val overlap = minOf(gx1, occ.x1) - maxOf(gx0, occ.x0)
                    assertFalse(
                        "字形压到轮廓: line=${line.y} x=${g.x}..${g.x + g.width} y=$y occ=$occ",
                        overlap > 1f
                    )
                }
            }
        }
    }

    @Test
    fun slantedPolygonMakesEachLineWidthDifferent() {
        val pl = MediaPlacement(
            0, 50f, 0f, 100f, 100f,
            shape = MediaShape.CUSTOM,
            customPolygonPoints = "0,0;1,0;0.2,1",
            layoutContour = LayoutContourMode.OCCUPANCY_SHAPE
        )
        val a = article("a".repeat(180), pl, anchorX = 299f, anchorY = 1f)
        val page = ArticleLayout.layout(a, 0, newCfg, measurer)
        assertTrue(page.issues.toString(), page.issues.isEmpty())
        assertAllTextCovered(a, page)
        assertNoGlyphOverContour(a, page)
        val lines = page.streams.filter { it.streamId != StreamId("__empty_0_c0") }
            .flatMap { it.lines }.sortedBy { it.y }
        assertTrue("应产生多行", lines.size >= 3)
        // 右侧文字区随斜边从左向右下移动，行左边界应出现多个不同值（且整体变小）。
        val xs = lines.map { it.x0 }.distinct().sorted()
        assertTrue("斜边每行可用宽度应不同: $xs", xs.size >= 2)
        assertTrue("斜边下半部文字左边界应更靠左: $xs", xs.first() < xs.last())
        // 所有行不超出内容宽。
        assertTrue(lines.all { it.x1 <= 300.01f && it.x0 >= -0.01f })
    }

    @Test
    fun legacyDefaultWithSamePolygonKeepsRectangleBehavior() {
        val pl = MediaPlacement(
            0, 50f, 0f, 100f, 100f,
            shape = MediaShape.CUSTOM,
            customPolygonPoints = "0,0;1,0;0.2,1",
            layoutContour = LayoutContourMode.OCCUPANCY_RECT
        )
        val a = article("a".repeat(120), pl, anchorX = 299f, anchorY = 1f)
        val legacy = ArticleLayout.layout(a, 0, legacyCfg, measurer)
        val newRect = ArticleLayout.layout(a, 0, newCfg, measurer)
        assertAllTextCovered(a, newRect)
        val legacyLines = legacy.streams.flatMap { it.lines }.sortedBy { it.y }
        val newLines = newRect.streams.flatMap { it.lines }.sortedBy { it.y }
        assertEquals(legacyLines.size, newLines.size)
        // 未开启轮廓时仍按占位矩形：右区固定从 mediaRight+gap=155 起。
        assertTrue(newLines.all { kotlin.math.abs(it.x0 - 155f) < 0.01f || it.x0 <= 0.01f })
        assertTrue(legacyLines.all { kotlin.math.abs(it.x0 - 155f) < 0.01f || it.x0 <= 0.01f })
    }

    @Test
    fun concaveNotchLetsFollowingLinesWidenIntoNotchWithoutOverlap() {
        // 左下大块 + 右上块：右下角是凹口（x 150..200, y 50..100 为空）。
        val pl = MediaPlacement(
            0, 100f, 0f, 100f, 100f,
            shape = MediaShape.CUSTOM,
            customPolygonPoints = "0,0;1,0;1,0.5;0.5,0.5;0.5,1;0,1",
            layoutContour = LayoutContourMode.OCCUPANCY_SHAPE
        )
        val a = article("b".repeat(160), pl, anchorX = 299f, anchorY = 1f)
        val page = ArticleLayout.layout(a, 0, newCfg, measurer)
        assertTrue(page.issues.toString(), page.issues.isEmpty())
        assertAllTextCovered(a, page)
        assertNoGlyphOverContour(a, page)
        val lines = page.streams.flatMap { it.lines }.filter { it.glyphs.isNotEmpty() }
        val tight = lines.filter { it.y >= 50f && it.y < 100f }
        assertTrue("凹口高度带应有行", tight.isNotEmpty())
        assertTrue("凹口处右区应能向左扩展（x0 <= 157）", tight.any { it.x0 <= 157f })
    }

    @Test
    fun rotatedPolygonContourStaysSafeAndTextCovered() {
        val pl = MediaPlacement(
            0, 100f, 40f, 100f, 40f,
            shape = MediaShape.RECT,
            rotationDeg = 30f,
            layoutContour = LayoutContourMode.OCCUPANCY_SHAPE
        )
        val a = article("c".repeat(120), pl, anchorX = 299f, anchorY = 1f)
        val page = ArticleLayout.layout(a, 0, newCfg, measurer)
        assertTrue(page.issues.toString(), page.issues.isEmpty())
        assertAllTextCovered(a, page)
        assertNoGlyphOverContour(a, page)
    }

    @Test
    fun rotatedCustomContourStaysInsideOccupancyBox() {
        val pl = MediaPlacement(
            0, 100f, 40f, 100f, 60f,
            shape = MediaShape.CUSTOM,
            customPolygonPoints = "0,0;1,0;1,1;0.2,1",
            rotationDeg = 45f,
            layoutContour = LayoutContourMode.OCCUPANCY_SHAPE
        )
        val o = MediaOutlines.fromPlacement(pl, 300f)!!
        assertTrue("旋转轮廓不能超出占位框: ${o.bounds}", o.bounds.x0 >= 100f - 0.01f && o.bounds.x1 <= 200f + 0.01f)
        assertTrue(o.bounds.y0 >= 40f - 0.01f && o.bounds.y1 <= 100f + 0.01f)
    }

    @Test
    fun malformedPolygonFallsBackToOccupancyRect() {
        val bad = MediaPlacement(
            0, 100f, 0f, 100f, 80f,
            shape = MediaShape.CUSTOM,
            customPolygonPoints = "0,0;1,1", // 只有 2 点 → 非法
            layoutContour = LayoutContourMode.OCCUPANCY_SHAPE
        )
        val good = bad.copy(layoutContour = LayoutContourMode.OCCUPANCY_RECT)
        val aBad = article("d".repeat(100), bad, anchorX = 299f, anchorY = 1f)
        val aGood = article("d".repeat(100), good, anchorX = 299f, anchorY = 1f)
        val pBad = ArticleLayout.layout(aBad, 0, newCfg, measurer)
        val pGood = ArticleLayout.layout(aGood, 0, newCfg, measurer)
        assertTrue(pBad.issues.toString(), pBad.issues.isEmpty())
        val badLines = pBad.streams.flatMap { it.lines }.map { listOf(it.y, it.x0, it.x1) }
        val goodLines = pGood.streams.flatMap { it.lines }.map { listOf(it.y, it.x0, it.x1) }
        assertEquals(goodLines, badLines)
        assertAllTextCovered(aBad, pBad)
    }


    @Test
    fun hitTestOnShortContourLineUsesRegionKeyNotRectangleWidth() {
        // 左侧文字区：媒体左边缘从 x=150 斜到 x=170，左侧可用右界随 y 变短；
        // 区域包络 x1 取最大值 145，底部行 line.x1 小于包络，旧 lineInRegion 会失败。
        val pl = MediaPlacement(
            0, 150f, 0f, 100f, 100f,
            shape = MediaShape.CUSTOM,
            customPolygonPoints = "0,0;1,0;1,1;0.2,1",
            layoutContour = LayoutContourMode.OCCUPANCY_SHAPE
        )
        val m = BlockId("m"); val b = BlockId("b")
        val a = Article(
            id = "hit",
            blocks = mapOf(m to MediaBlock(m, MediaKind.IMAGE), b to TextBlock(b, "a".repeat(120))),
            logicalOrder = listOf(m, b),
            streams = listOf(TextStream(StreamId("left"), 0, StreamAnchor(1f, 1f), listOf(b))),
            mediaPlacements = mapOf(m to pl)
        )
        val page = ArticleLayout.layout(a, 0, newCfg, measurer)
        assertAllTextCovered(a, page)
        val left = page.streams.first { it.streamId == StreamId("left") }
        val lower = left.lines.last { it.y < 95f && it.glyphs.isNotEmpty() }
        assertTrue("底部行应比区域包络短", lower.x1 < left.region.x1 - 0.5f)
        val hit = page.hitTest((lower.x0 + lower.x1) / 2f, lower.y + lower.height / 2f)
        assertTrue("应命中文字行而不是掉到别处: $hit", hit is PageHit.Caret)
        val pos = (hit as PageHit.Caret).position
        assertEquals(StreamId("left"), pos.streamId)
        assertEquals(b, pos.blockId)
        assertNotNull(page.resolveCaret(pos))
    }

    @Test
    fun outlineScanlineHandlesConcaveAndHolesEvenOdd() {
        val outer = PolyRing(listOf(
            Point2(0f, 0f), Point2(100f, 0f), Point2(100f, 100f), Point2(0f, 100f)
        ))
        val hole = PolyRing(listOf(
            Point2(25f, 25f), Point2(75f, 25f), Point2(75f, 75f), Point2(25f, 75f)
        ))
        val outline = MediaOutline(BlockId("m"), listOf(outer, hole), RegionBounds(0f, 100f, 0f, 100f))
        val spans = outline.scanlineSpans(50f)
        assertEquals(2, spans.size)
        assertEquals(0f, spans[0].x0, 0.01f); assertEquals(25f, spans[0].x1, 0.01f)
        assertEquals(75f, spans[1].x0, 0.01f); assertEquals(100f, spans[1].x1, 0.01f)
        val obstacles = MediaObstacles(listOf(outline), gap = 0f, contentWidth = 100f)
        val free = obstacles.freeSpansAt(50f)
        assertEquals(1, free.size)
        assertEquals(25f, free[0].x0, 0.01f)
        assertEquals(75f, free[0].x1, 0.01f)
    }
}
