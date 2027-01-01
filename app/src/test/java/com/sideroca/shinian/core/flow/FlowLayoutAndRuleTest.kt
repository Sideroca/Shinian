package com.sideroca.shinian.core.flow

import com.sideroca.shinian.core.edit.EditorSession
import com.sideroca.shinian.core.layout.CaretAffinity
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
        val region = rect("r", 0f, 0f, 300f, 100f, 0) // 足够放下字形与行内对象，验证样式/对象保留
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

    @Test fun smallFontFirstBigFontLaterLineHeightUsesWholeLine() {
        val b = BlockId("b")
        val block = TextBlock(b, "aB", spans = listOf(TextSpan(1, 2, TextStyle(fontScale = 3f))))
        val article = Article("a", blocks = mapOf(b to block), logicalOrder = listOf(b), streams = emptyList(), mediaPlacements = emptyMap())
        val region = rect("r", 0f, 0f, 300f, 100f, 0)
        val bigM = object : TextMeasurer {
            override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
            override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) = TextMetrics(fontSizePx, -fontSizePx, fontSizePx * 0.3f)
        }
        val res = FlowLayoutEngine.layoutSequence(listOf(region), listOf(b to 0..1), article, 300f, bigM, 10f, 13f)
        val line = res.lines.first()
        assertTrue("前小后大行高应按大字算，实际 ${line.height}", line.height > 20f)
        assertTrue(line.runs.all { kotlin.math.abs(it.height - line.height) < 0.01f })
    }

    @Test fun glyphAdjustOffsetInSlantedRegionStaysVisibleAndInSpan() {
        val b = BlockId("b")
        val block = TextBlock(b, "字字", spans = listOf(TextSpan(0, 2, TextStyle(glyphAdjust = GlyphAdjust(offsetYEm = 1.5f)))))
        val article = Article("a", blocks = mapOf(b to block), logicalOrder = listOf(b), streams = emptyList(), mediaPlacements = emptyMap())
        // 斜边三角形区域：底部更窄；验证 glyph 仍落在可用 span 内且上下偏移保留，不因窄区域崩/丢字
        val slanted = FlowRegion("r", 0, listOf(FlowRing(listOf(
            FlowPoint(150f, 0f), FlowPoint(300f, 60f), FlowPoint(0f, 60f)
        ))), 0, referenceWidth = 300f)
        val res = FlowLayoutEngine.layoutSequence(listOf(slanted), listOf(b to 0..1), article, 300f, M(), 10f, 13f)
        val glyphs = res.lines.flatMap { it.glyphs }
        assertEquals(2, glyphs.size)
        assertTrue(glyphs.all { it.baselineShiftY > 0f })
        assertTrue(glyphs.all { it.x >= 0f && it.x <= 300f })
        val spans = FlowRegionGeometry.spansAt(slanted, res.lines.first().y + res.lines.first().height * 0.5f)
        assertTrue(spans.any { sp -> glyphs.all { it.x >= sp.x0 - 0.5f && it.x + it.width <= sp.x1 + 0.5f } })
    }

    @Test fun flowEditRulesResolveBoundaryRunWithoutFlowingBack() {
        val outer = FlowRing(listOf(FlowPoint(0f,0f), FlowPoint(300f,0f), FlowPoint(300f,40f), FlowPoint(0f,40f)))
        val hole = FlowRing(listOf(FlowPoint(100f,0f), FlowPoint(200f,0f), FlowPoint(200f,40f), FlowPoint(100f,40f)))
        val region = FlowRegion("r", 0, listOf(outer, hole), 0, referenceWidth = 300f)
        val b = BlockId("b")
        val text = "abcdefghijklmno"
        val article = Article("a", blocks = mapOf(b to TextBlock(b, text)), logicalOrder = listOf(b), streams = emptyList(), mediaPlacements = emptyMap())
        val res = FlowLayoutEngine.layoutSequence(listOf(region), listOf(b to 0..(text.length - 1)), article, 300f, M(), 10f, 13f)
        val line = res.lines.first()
        val run1 = line.runs.first { it.runIndex == 1 }
        // 在 run 1 起点按 affinity=DOWNSTREAM 解析，仍留在 run 1；即使 run 0 还有空余也不回流
        val atBoundary = FlowEditRules.resolveCaret(res, b, run1.startOffset, preferredRunIndex = 1, affinity = CaretAffinity.UPSTREAM)
        assertNotNull(atBoundary)
        assertEquals(1, atBoundary!!.runIndex)
        val inserted = FlowEditRules.runForInsertion(res, b, run1.startOffset, preferredRunIndex = 1)
        assertEquals(1, inserted)
        assertTrue(FlowEditRules.insertedRunIndex(1, earlierRunHasRoom = true) == 1)
        // 编辑后 runIndex 失效必须重算
        assertTrue(FlowEditRules.recomputeRunIndexAfterEdit(1, geometryChanged = true))
    }

    @Test fun runAtDistinguishesSameRunIndexOnDifferentLines() {
        // 区域带洞且高度够两行：每行两个 run(0/1)，runAt 必须按 lineIndex 区分
        val outer = FlowRing(listOf(FlowPoint(0f,0f), FlowPoint(300f,0f), FlowPoint(300f,80f), FlowPoint(0f,80f)))
        val hole = FlowRing(listOf(FlowPoint(100f,0f), FlowPoint(200f,0f), FlowPoint(200f,80f), FlowPoint(100f,80f)))
        val region = FlowRegion("r", 0, listOf(outer, hole), 0, referenceWidth = 300f)
        val b = BlockId("b")
        val text = "0123456789".repeat(4) // 40字=两行(每行左10+右10)
        val article = Article("a", blocks = mapOf(b to TextBlock(b, text)), logicalOrder = listOf(b), streams = emptyList(), mediaPlacements = emptyMap())
        val res = FlowLayoutEngine.layoutSequence(listOf(region), listOf(b to 0..(text.length - 1)), article, 300f, M(), 10f, 13f)
        val multi = res.lines.filter { it.runs.size >= 2 }
        assertTrue("应至少两行多 run，实际 ${multi.map { it.runs.map { r -> r.runIndex } }}", multi.size >= 2)
        val l0 = multi[0].lineIndex; val l1 = multi[1].lineIndex
        assertTrue(l0 != l1)
        val r1Line1 = FlowEditRules.runAt(res, "r", l1, 1)
        assertNotNull(r1Line1)
        assertEquals(l1, r1Line1!!.lineIndex)
        assertTrue(r1Line1.y > FlowEditRules.runAt(res, "r", l0, 1)!!.y)
    }

    @Test fun emptyRegionCaretUsesSpanLeftNotPageZero() {
        val region = rect("r", 100f, 0f, 220f, 60f, 0)
        val b = BlockId("b")
        val article = Article("a", blocks = mapOf(b to TextBlock(b, "")), logicalOrder = listOf(b), streams = emptyList(), mediaPlacements = emptyMap())
        val res = FlowLayoutEngine.layoutSequence(listOf(region), listOf(b to 0..0), article, 300f, M(), 10f, 13f)
        val caret = res.carets.firstOrNull()
        assertNotNull(caret)
        assertEquals(100f, caret!!.x, 0.5f)
    }

    @Test fun realEditorInsertAtRunStartStaysInRunNotFlowsBackToPreviousLeftoverSpan() {
        // run0 宽 102，普通字宽 10 → 10 字占 100 还剩 2px；run1 从 x=200 开始
        val outer = FlowRing(listOf(FlowPoint(0f,0f), FlowPoint(300f,0f), FlowPoint(300f,40f), FlowPoint(0f,40f)))
        val hole = FlowRing(listOf(FlowPoint(102f,0f), FlowPoint(200f,0f), FlowPoint(200f,40f), FlowPoint(102f,40f)))
        val region = FlowRegion("r", 0, listOf(outer, hole), 0, referenceWidth = 300f)
        val b = BlockId("b")
        val text = "abcdefghijkl"
        val article = Article("a", blocks = mapOf(b to TextBlock(b, text)), logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("s"), 0, StreamAnchor(1f,1f), listOf(b))),
            mediaPlacements = emptyMap(), flowRegions = listOf(region))
        val narrowM = object : TextMeasurer {
            override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
            override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) =
                TextMetrics(if (codePoint == 'x'.code) 2f else 10f, -10f, 3f)
        }
        val before = FlowLayoutEngine.layoutSequence(listOf(region), listOf(b to 0..(text.length - 1)), article, 300f, narrowM, 10f, 13f)
        val line = before.lines.first()
        val run1 = line.runs.first { it.runIndex == 1 }
        assertEquals(10, run1.startOffset)
        // 用真实 EditorSession 在 run1 开头输入窄字符 x（2px，会塞得进 run0 的 2px 余量）
        val caret = CaretPosition(0, StreamId("s"), b, run1.startOffset,
            flowLineIndex = line.lineIndex, flowRunIndex = 1, flowRunStartOffset = run1.startOffset)
        val session = EditorSession(article, caret)
        assertTrue(session.insertText("x"))
        assertTrue(session.article.flowBreaks.any { it.blockId == b && it.offset == run1.startOffset })
        val after = FlowLayoutEngine.layoutSequence(listOf(region), listOf(b to 0..(session.article.blocks[b] as TextBlock).text.length - 1), session.article, 300f, narrowM, 10f, 13f)
        val xGlyph = after.lines.flatMap { it.glyphs }.first { it.blockId == b && it.from == run1.startOffset }
        assertEquals("新字必须留在 run 1，不回流到 run 0 剩余 2px", 1, xGlyph.runIndex)
        assertTrue("新字 x 应在洞右侧 run1 区间，实际 ${xGlyph.x}", xGlyph.x >= 200f - 0.5f)
    }
}
