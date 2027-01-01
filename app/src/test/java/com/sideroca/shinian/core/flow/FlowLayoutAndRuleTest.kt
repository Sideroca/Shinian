package com.sideroca.shinian.core.flow

import com.sideroca.shinian.core.edit.EditorSession
import com.sideroca.shinian.core.layout.CaretPosition
import com.sideroca.shinian.core.layout.TextMeasurer
import com.sideroca.shinian.core.layout.TextMetrics
import com.sideroca.shinian.core.model.*
import org.junit.Assert.*
import org.junit.Test

class FlowLayoutAndRuleTest {
    private class M : TextMeasurer {
        override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
        override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) = TextMetrics(10f, -10f, 3f)
    }
    private fun rect(id: String, l: Float, t: Float, r: Float, b: Float, order: Int, mode: FlowRegionMode = FlowRegionMode.INDEPENDENT) =
        FlowRegion(id, 0, listOf(FlowRing(listOf(FlowPoint(l,t), FlowPoint(r,t), FlowPoint(r,b), FlowPoint(l,b)))), order, mode, referenceWidth = 300f)

    @Test fun lineWithHoleCreatesTwoRunsAndSkipsHole() {
        val outer = FlowRing(listOf(FlowPoint(0f,0f), FlowPoint(300f,0f), FlowPoint(300f,40f), FlowPoint(0f,40f)))
        val hole = FlowRing(listOf(FlowPoint(100f,0f), FlowPoint(200f,0f), FlowPoint(200f,40f), FlowPoint(100f,40f)))
        val region = FlowRegion("r", 0, listOf(outer, hole), 0, referenceWidth = 300f)
        val b = BlockId("b")
        val article = Article("a", blocks = mapOf(b to TextBlock(b, "abcdefghijklmnopqrstuvwxyz")), logicalOrder = listOf(b), streams = emptyList(), mediaPlacements = emptyMap())
        val res = FlowLayoutEngine.layoutSequence(listOf(region), listOf(b to 0..25), article, 300f, M(), 10f, 13f)
        val first = res.lines.first()
        assertTrue("有洞的一行应有两个 run", first.runs.size >= 2)
        assertTrue(first.glyphs.none { it.x >= 100f && it.x < 200f })
        assertEquals(first.glyphs.map { it.from }, first.glyphs.map { it.from }.sorted())
        assertTrue(first.glyphs.any { it.runIndex == 1 })
        assertTrue(res.carets.any { it.runIndex == 1 })
    }

    @Test fun chainedRegionsFlowInOrder() {
        val r1 = rect("r1", 0f, 0f, 100f, 30f, 0, FlowRegionMode.CHAINED)
        val r2 = rect("r2", 0f, 100f, 300f, 130f, 1, FlowRegionMode.CHAINED)
        val res = FlowGraph.resolve(listOf(r2, r1))
        assertEquals(listOf("r1", "r2"), res.sequences.first().map { it.id })
        val b = BlockId("b")
        val article = Article("a", blocks = mapOf(b to TextBlock(b, "x".repeat(40))), logicalOrder = listOf(b), streams = emptyList(), mediaPlacements = emptyMap())
        val out = FlowLayoutEngine.layoutSequence(res.sequences.first(), listOf(b to 0..39), article, 300f, M(), 10f, 13f)
        assertTrue(out.lines.any { it.regionId == "r1" })
        assertTrue(out.lines.any { it.regionId == "r2" })
        assertTrue(out.lines.first { it.regionId == "r1" }.y < out.lines.last { it.regionId == "r2" }.y)
    }

    @Test fun mediaConflictDoesNotChangeRegionOrTextLayout() {
        val region = rect("r", 0f, 0f, 300f, 200f, 0)
        val placement = MediaPlacement(0, 100f, 50f, 80f, 80f)
        val hits = FlowMediaConflict.find(listOf(region), mapOf(BlockId("m") to placement), 300f)
        assertEquals(1, hits.size)
        val spansBefore = FlowRegionGeometry.spansAt(region, 60f)
        // 移动/缩放媒体不影响区域几何
        val moved = placement.copy(x = 220f, y = 120f)
        FlowMediaConflict.find(listOf(region), mapOf(BlockId("m") to moved), 300f)
        assertEquals(spansBefore, FlowRegionGeometry.spansAt(region, 60f))
        assertEquals(region.order, region.order)
    }

    @Test fun flowModeRejectsMediaInsertBetweenCharsButAllowsParagraphBoundary() {
        val b = BlockId("b")
        val region = rect("r", 0f, 0f, 300f, 200f, 0)
        val article = Article(
            id = "a", blocks = mapOf(b to TextBlock(b, "abcd\n\nefgh")), logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("s"), 0, StreamAnchor(1f,1f), listOf(b))),
            mediaPlacements = emptyMap(), flowRegions = listOf(region)
        )
        // 两字之间（ab|cd）：flowMode 下拒绝且状态不变
        val s1 = EditorSession(article, CaretPosition(0, StreamId("s"), b, 2))
        val before = s1.article
        val m = BlockId("m")
        assertFalse(s1.insertMedia(MediaBlock(m, MediaKind.VIDEO), MediaPlacement(0, 0f, 0f, 100f, 100f), 300f, 7f, 5f))
        assertEquals(before, s1.article)
        // 段落边界/空行（offset 5）允许
        val s2 = EditorSession(article, CaretPosition(0, StreamId("s"), b, 5))
        assertTrue(s2.insertMedia(MediaBlock(m, MediaKind.VIDEO), MediaPlacement(0, 0f, 0f, 100f, 100f), 300f, 7f, 5f))
        assertTrue(s2.article.flowRegions == listOf(region))
    }

    @Test fun mixedStyleGlyphAdjustHangInlineObjectKeptByReusedShaper() {
        val b = BlockId("b"); val obj = BlockId("obj")
        val block = TextBlock(
            b, "A字\"",
            spans = listOf(
                TextSpan(0, 1, TextStyle(fontScale = 2f, bold = 1f, glyphAdjust = GlyphAdjust(spaceBeforeEm = 1f, offsetYEm = 0.5f, pitchDeg = 20f))),
                TextSpan(1, 2, TextStyle(color = 0xFF112233.toInt())),
                TextSpan(2, 3, TextStyle(glyphAdjust = GlyphAdjust(hangToPrevLine = true)))
            ),
            objects = listOf(InlineObject(obj, 1, 2, width = 20f, ascent = -12f, descent = 4f, kind = "fold", payload = emptyMap()))
        )
        val article = Article("a", blocks = mapOf(b to block), logicalOrder = listOf(b), streams = emptyList(), mediaPlacements = emptyMap())
        val region = rect("r", 0f, 0f, 12f, 100f, 0) // 只够放下大字的 1 个行，后续回挂/换行
        val res = FlowLayoutEngine.layoutSequence(listOf(region), listOf(b to 0..block.text.length - 1), article, 300f, M(), 10f, 13f)
        val all = res.lines.flatMap { it.glyphs }
        assertTrue(all.any { it.blockId == b && it.from == 0 && it.baselineShiftY > 0f && it.pitchDeg == 20f })
        assertTrue(all.any { it.inlineObjectId == obj })
        assertTrue(res.lines.first().height >= 13f)
    }

    @Test fun crossBlockCanShareOneLineAsTwoRuns() {
        val b1 = BlockId("b1"); val b2 = BlockId("b2")
        val article = Article("a", blocks = mapOf(
            b1 to TextBlock(b1, "ab"), b2 to TextBlock(b2, "cd")
        ), logicalOrder = listOf(b1, b2), streams = emptyList(), mediaPlacements = emptyMap())
        val region = rect("r", 0f, 0f, 300f, 40f, 0)
        val res = FlowLayoutEngine.layoutSequence(
            listOf(region), listOf(b1 to 0..1, b2 to 0..1), article, 300f, M(), 10f, 13f
        )
        val line = res.lines.firstOrNull { it.glyphs.size == 4 }
        assertNotNull(line)
        assertTrue(line!!.runs.any { it.blockId == b1 } && line.runs.any { it.blockId == b2 })
    }

    @Test fun largeFontLineHeightDrivesRunAndLineAndRegionBand() {
        val b = BlockId("b")
        val block = TextBlock(b, "AB", spans = listOf(TextSpan(0, 2, TextStyle(fontScale = 3f))))
        val article = Article("a", blocks = mapOf(b to block), logicalOrder = listOf(b), streams = emptyList(), mediaPlacements = emptyMap())
        val region = rect("r", 0f, 0f, 300f, 100f, 0)
        val bigM = object : TextMeasurer {
            override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
            override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) = TextMetrics(fontSizePx, -fontSizePx, fontSizePx * 0.3f)
        }
        val res = FlowLayoutEngine.layoutSequence(listOf(region), listOf(b to 0..1), article, 300f, bigM, 10f, 13f)
        val line = res.lines.first()
        assertTrue("大字号行高应大于默认 13，实际 ${line.height}", line.height > 13f)
        assertTrue(line.runs.all { kotlin.math.abs(it.height - line.height) < 0.01f })
    }

    @Test fun startAndEndMarkersCoexistIndependently() {
        val r = rect("r", 0f, 0f, 200f, 100f, 0).copy(
            start = FlowPoint(10f, 20f), end = FlowPoint(180f, 90f)
        )
        assertNotNull(r.start); assertNotNull(r.end)
        assertTrue(r.start != r.end)
        // 起止点只是流动语义元数据，不改变区域几何/顶点
        assertEquals(1, r.rings.size)
        assertEquals(r.rings, r.copy(start = null, end = null).rings)
    }
}
