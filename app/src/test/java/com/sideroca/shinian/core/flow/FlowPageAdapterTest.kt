package com.sideroca.shinian.core.flow

import com.sideroca.shinian.core.edit.EditorSession
import com.sideroca.shinian.core.layout.CaretAffinity
import com.sideroca.shinian.core.layout.LayoutMode
import com.sideroca.shinian.core.layout.PageHit
import com.sideroca.shinian.core.layout.StreamLayoutConfig
import com.sideroca.shinian.core.layout.TextMeasurer
import com.sideroca.shinian.core.layout.TextMetrics
import com.sideroca.shinian.core.model.*
import org.junit.Assert.*
import org.junit.Test

class FlowPageAdapterTest {
    private val meas = object : TextMeasurer {
        override fun base(fontSizePx: Float) = TextMetrics(0f, -10f, 3f)
        override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) = TextMetrics(10f, -10f, 3f)
    }
    private fun config(w: Float = 100f) = StreamLayoutConfig(
        contentWidth = w, baseFontPx = 10f, lineSpacingMultiplier = 1f, lineSpacingExtra = 0f,
        layoutMode = LayoutMode.POLYGON_V2, simpleFlow = true
    )
    private fun region(id: String = "r") = FlowRegion(id, 0, listOf(FlowRing(listOf(
        FlowPoint(0f, 0f), FlowPoint(80f, 0f), FlowPoint(80f, 40f), FlowPoint(0f, 40f)
    ))), 0, referenceWidth = 80f)

    @Test fun existingBlockFlowsIntoRegionAndHitReturnsFlowCaret() {
        val b = BlockId("b")
        val article = Article(
            "a", blocks = mapOf(b to TextBlock(b, "abcdefgh")), logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("s"), 0, StreamAnchor(1f, 1f), listOf(b))),
            mediaPlacements = emptyMap(), flowRegions = listOf(region()),
            flowBlockRegions = mapOf(b to "r")
        )
        val s = EditorSession(article)
        val page = s.layout(config(), meas)
        val fp = s.flowPageFor(page)
        assertNotNull(fp)
        assertTrue(fp!!.flow.lines.flatMap { it.glyphs }.size == 8)
        assertTrue(page.streams.flatMap { it.lines }.any { it.glyphs.size == 8 })
        val hit = FlowPageAdapter.hit(fp, 12f, 5f) as PageHit.Caret
        assertEquals(b, hit.position.blockId)
        assertEquals(1, hit.position.offsetInBlock)
        assertEquals(0, hit.position.flowLineIndex)
    }

    @Test fun emptyRegionGhostClickTypeSaveLayoutUndoRedo() {
        val article = Article("a", blocks = emptyMap(), logicalOrder = emptyList(),
            streams = emptyList(), mediaPlacements = emptyMap(), flowRegions = listOf(region()))
        val s = EditorSession(article)
        val page = s.layout(config(), meas)
        assertNotNull(s.flowPageFor(page))
        val hit = s.placeCaretAt(page, 20f, 5f)
        assertTrue("空区域应能点出光标: $hit", hit is PageHit.Caret)
        assertNull((hit as PageHit.Caret).position.blockId)
        assertTrue(s.insertText("Hi", page))
        val block = s.article.blocks.values.firstOrNull() as? TextBlock
        assertEquals("Hi", block?.text)
        assertTrue(s.article.streams.any { it.pageIndex == 0 && it.blockIds.contains(block!!.id) })
        val page2 = s.layout(config(), meas)
        val fp2 = s.flowPageFor(page2)!!
        val glyphs = fp2.flow.lines.flatMap { it.glyphs }
        assertEquals(2, glyphs.size)
        assertEquals("Hi", glyphs.joinToString("") { s.article.blocks[it.blockId]!!.let { _ -> (s.article.blocks[it.blockId] as TextBlock).text.substring(it.from, it.to) } })
        // 保存重开（codec 需要真实 org.json，这里验证 article 结构可直接重建 session）
        val reopened = EditorSession(s.article)
        val rp = reopened.layout(config(), meas)
        assertNotNull(reopened.flowPageFor(rp))
        // 撤销一次同时撤掉新块/新流/光标
        assertTrue(s.undo())
        assertTrue(s.article.blocks.isEmpty())
        assertTrue(s.article.streams.isEmpty())
        assertTrue(s.redo())
        assertEquals("Hi", (s.article.blocks.values.first() as TextBlock).text)
    }

    @Test fun addFlowRegionSwitchesPageToFlowAndUndoRestores() {
        val s = EditorSession(Article("a", blocks = emptyMap(), logicalOrder = emptyList(), streams = emptyList(), mediaPlacements = emptyMap()))
        val oldPage = s.layout(config(), meas)
        assertNull(s.flowPageFor(oldPage))
        assertTrue(s.addFlowRegion(region()))
        val newPage = s.layout(config(), meas)
        assertNotNull(s.flowPageFor(newPage))
        assertTrue(s.undo())
        val back = s.layout(config(), meas)
        assertNull(s.flowPageFor(back))
    }

    @Test fun typedFlowTextBackspaceAndUndoKeepTextConsistent() {
        val s = EditorSession(Article("a", blocks = emptyMap(), logicalOrder = emptyList(), streams = emptyList(), mediaPlacements = emptyMap(), flowRegions = listOf(region())))
        val page = s.layout(config(), meas)
        assertTrue(s.placeCaretAt(page, 20f, 5f) is PageHit.Caret)
        assertTrue(s.insertText("abc", page))
        val page2 = s.layout(config(), meas)
        assertTrue(s.deleteBackward(1))
        val b = s.article.blocks.values.first() as TextBlock
        assertEquals("ab", b.text)
        val page3 = s.layout(config(), meas)
        assertTrue(s.flowPageFor(page3)!!.flow.lines.flatMap { it.glyphs }.size == 2)
        assertTrue(s.undo())
        assertEquals("abc", (s.article.blocks.values.first() as TextBlock).text)
    }

    @Test fun independentRegionsGetSeparateStoriesAndSeparateBlocks() {
        val b1 = BlockId("b1"); val b2 = BlockId("b2")
        val r1 = FlowRegion("r1", 0, listOf(FlowRing(listOf(
            FlowPoint(0f,0f), FlowPoint(80f,0f), FlowPoint(80f,40f), FlowPoint(0f,40f)
        ))), 0, FlowRegionMode.INDEPENDENT, referenceWidth = 80f)
        val r2 = FlowRegion("r2", 0, listOf(FlowRing(listOf(
            FlowPoint(0f,60f), FlowPoint(80f,60f), FlowPoint(80f,100f), FlowPoint(0f,100f)
        ))), 1, FlowRegionMode.INDEPENDENT, referenceWidth = 80f)
        val article = Article("a",
            blocks = mapOf(b1 to TextBlock(b1, "aaa"), b2 to TextBlock(b2, "bbb")),
            logicalOrder = listOf(b1, b2),
            streams = listOf(
                TextStream(StreamId("s1"), 0, StreamAnchor(1f, 1f), listOf(b1)),
                TextStream(StreamId("s2"), 0, StreamAnchor(1f, 61f), listOf(b2))
            ),
            mediaPlacements = emptyMap(), flowRegions = listOf(r1, r2),
            flowBlockRegions = mapOf(b1 to "r1", b2 to "r2"))
        val s = EditorSession(article)
        val page = s.layout(config(), meas)
        val fp = s.flowPageFor(page)!!
        assertEquals(2, fp.stories.size)
        val st1 = fp.stories.first { it.regions.any { r -> r.id == "r1" } }
        val st2 = fp.stories.first { it.regions.any { r -> r.id == "r2" } }
        assertEquals(listOf("a","a","a"), st1.flow.lines.flatMap { it.glyphs }.map { "a" })
        assertEquals(3, st2.flow.lines.flatMap { it.glyphs }.size)
        assertEquals(b2, st2.flow.lines.flatMap { it.glyphs }.first().blockId)
        assertTrue("r2 文字不应跑进 r1", st1.flow.lines.flatMap { it.glyphs }.none { it.blockId == b2 })
        val hit2 = FlowPageAdapter.hit(fp, 12f, 65f) as PageHit.Caret
        assertEquals(b2, hit2.position.blockId)
    }

    @Test fun blankRegionClickPreservesClickXYAsVirtualCaret() {
        val article = Article("a", blocks = emptyMap(), logicalOrder = emptyList(),
            streams = emptyList(), mediaPlacements = emptyMap(), flowRegions = listOf(region()))
        val s = EditorSession(article)
        val page = s.layout(config(), meas)
        val hit = s.placeCaretAt(page, 35f, 25f) as PageHit.Caret
        val pos = hit.position
        assertNull(pos.blockId)
        assertEquals(35f, pos.virtualX!!, 0.01f)
        assertEquals(25f, pos.virtualY!!, 0.01f)
    }

    @Test fun emptyRegionGetsStreamAndRegionGeometrySoPageHeightAndCaretWork() {
        val article = Article("a", blocks = emptyMap(), logicalOrder = emptyList(),
            streams = emptyList(), mediaPlacements = emptyMap(), flowRegions = listOf(region()))
        val s = EditorSession(article)
        val page = s.layout(config(), meas)
        val fp = s.flowPageFor(page)!!
        assertTrue(fp.flow.lines.any { it.regionId == "r" && it.blockId == null })
        val sr = page.streams.firstOrNull { it.streamId.value == "__flow_r" }
        assertNotNull(sr)
        assertTrue(sr!!.region.y1 >= 40f - 0.01f)
        assertTrue(sr.region.geometry.contains(20f, 25f))
    }

    @Test fun existingFlowTextCanTypeBackspaceAndUndo() {
        val b = BlockId("b")
        val article = Article("a", blocks = mapOf(b to TextBlock(b, "abcd")), logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("s"), 0, StreamAnchor(1f, 1f), listOf(b))),
            mediaPlacements = emptyMap(), flowRegions = listOf(region()),
            flowBlockRegions = mapOf(b to "r"))
        val s = EditorSession(article)
        val page = s.layout(config(), meas)
        val hit = s.placeCaretAt(page, 12f, 5f)
        assertTrue(hit is PageHit.Caret && hit.position.blockId == b)
        assertTrue("点已有文字后输入必须成功（合成 streamId 不能阻塞）", s.insertText("X", page))
        assertEquals("aXbcd", (s.article.blocks[b] as TextBlock).text)
        val page2 = s.layout(config(), meas)
        assertTrue(s.flowPageFor(page2)!!.stories.any { st -> st.flow.lines.flatMap { it.glyphs }.size == 5 })
        assertTrue(s.deleteBackward(1))
        assertEquals("abcd", (s.article.blocks[b] as TextBlock).text)
        assertTrue(s.undo())
        assertEquals("aXbcd", (s.article.blocks[b] as TextBlock).text)
    }

    @Test fun mergedFlowLineIndexesAreGloballyUniqueAcrossStories() {
        val b1 = BlockId("b1"); val b2 = BlockId("b2")
        val r1 = FlowRegion("r1", 0, listOf(FlowRing(listOf(
            FlowPoint(0f,0f), FlowPoint(80f,0f), FlowPoint(80f,40f), FlowPoint(0f,40f)
        ))), 0, referenceWidth = 80f)
        val r2 = FlowRegion("r2", 0, listOf(FlowRing(listOf(
            FlowPoint(0f,60f), FlowPoint(80f,60f), FlowPoint(80f,100f), FlowPoint(0f,100f)
        ))), 1, referenceWidth = 80f)
        val article = Article("a",
            blocks = mapOf(b1 to TextBlock(b1, "aaaa"), b2 to TextBlock(b2, "bbbb")),
            logicalOrder = listOf(b1, b2),
            streams = listOf(
                TextStream(StreamId("s1"), 0, StreamAnchor(1f,1f), listOf(b1)),
                TextStream(StreamId("s2"), 0, StreamAnchor(1f,61f), listOf(b2))
            ),
            mediaPlacements = emptyMap(), flowRegions = listOf(r1, r2))
        val s = EditorSession(article)
        val page = s.layout(config(), meas)
        val fp = s.flowPageFor(page)!!
        val idxs = fp.flow.lines.map { it.lineIndex }
        assertEquals("合并后的 fp.flow lineIndex 必须全局唯一: $idxs", idxs.size, idxs.distinct().size)
        assertEquals(2, fp.stories.size)
        // 两个 story 的内部 flow 仍各自从 0 开始
        assertTrue(fp.stories.all { it.flow.lines.isNotEmpty() && it.flow.lines.minOf { l -> l.lineIndex } == 0 })
    }

    @Test fun clickBlankBelowExistingFlowTextThenTypeLandsNearClickedRow() {
        val b = BlockId("b")
        // inner 80px / 10px = 8 chars per row; 10 chars -> row0 8, row1 2；click y=30 ≈ row2(26)
        val r = FlowRegion("r", 0, listOf(FlowRing(listOf(
            FlowPoint(0f,0f), FlowPoint(80f,0f), FlowPoint(80f,60f), FlowPoint(0f,60f)
        ))), 0, referenceWidth = 80f)
        val article = Article("a", blocks = mapOf(b to TextBlock(b, "abcdefghij")), logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("s"), 0, StreamAnchor(1f, 1f), listOf(b))),
            mediaPlacements = emptyMap(), flowRegions = listOf(r))
        val s = EditorSession(article)
        val page = s.layout(config(80f), meas)
        val hit = s.placeCaretAt(page, 25f, 30f) as PageHit.Caret
        assertEquals(30f, hit.position.virtualY!!, 0.01f)
        assertTrue(s.insertText("Z", page))
        val page2 = s.layout(config(80f), meas)
        val fp = s.flowPageFor(page2)!!
        val lines = fp.stories.first().flow.lines.filter { it.glyphs.isNotEmpty() }
        val zLine = lines.maxByOrNull { it.y }!!
        assertEquals(26f, zLine.y, 0.01f)
        val z = zLine.glyphs.joinToString("") { g ->
            (s.article.blocks[g.blockId] as TextBlock).text.substring(g.from, g.to)
        }
        assertEquals("Z", z.trim())
        assertTrue(s.undo())
        assertEquals("abcdefghij", (s.article.blocks[b] as TextBlock).text)
    }

    @Test fun removeFlowRegionFallsBackToLegacyLayoutWithoutLosingText() {
        val s = EditorSession(Article("a", blocks = emptyMap(), logicalOrder = emptyList(),
            streams = emptyList(), mediaPlacements = emptyMap(), flowRegions = listOf(region())))
        val page = s.layout(config(), meas)
        assertTrue(s.placeCaretAt(page, 20f, 25f) is PageHit.Caret)
        assertTrue(s.insertText("Hi", page))
        val page2 = s.layout(config(), meas)
        assertNotNull(s.flowPageFor(page2))
        assertTrue(s.removeFlowRegion("r"))
        val oldPage = s.layout(config(), meas)
        assertNull(s.flowPageFor(oldPage))
        val allText = oldPage.streams.flatMap { it.lines }.flatMap { it.glyphs }.joinToString("") { g ->
            (s.article.blocks[g.blockId] as TextBlock).text.substring(g.from, g.to)
        }
        assertEquals("Hi", allText)
        assertTrue(s.undo())
        assertTrue(s.article.flowRegions.isNotEmpty())
    }

    @Test fun flowHitPrefersMediaFootprintThenFlowRegion() {
        val m = BlockId("m")
        val region = FlowRegion("r", 0, listOf(FlowRing(listOf(
            FlowPoint(0f,0f), FlowPoint(80f,0f), FlowPoint(80f,40f), FlowPoint(0f,40f)
        ))), 0, referenceWidth = 80f)
        val article = Article("a",
            blocks = mapOf(m to MediaBlock(m, MediaKind.IMAGE, "/tmp/a.png")),
            logicalOrder = listOf(m), streams = emptyList(),
            mediaPlacements = mapOf(m to MediaPlacement(0, 0f, 0f, 30f, 30f)),
            flowRegions = listOf(region))
        val s = EditorSession(article)
        val page = s.layout(config(), meas)
        val fp = s.flowPageFor(page)!!
        val mHit = FlowPageAdapter.hit(fp, 15f, 15f)
        assertTrue("媒体真实轮廓应优先于 flow 区域: $mHit", mHit is PageHit.Media)
        val cHit = FlowPageAdapter.hit(fp, 60f, 10f)
        assertTrue("媒体外仍应命中 flow 文字区域: $cHit", cHit is PageHit.Caret)
    }

    @Test fun emptyRegionClickLowerYThenTypeStartsNearClickedRow() {
        val r = FlowRegion("r", 0, listOf(FlowRing(listOf(
            FlowPoint(0f,0f), FlowPoint(80f,0f), FlowPoint(80f,60f), FlowPoint(0f,60f)
        ))), 0, referenceWidth = 80f)
        val article = Article("a", blocks = emptyMap(), logicalOrder = emptyList(),
            streams = emptyList(), mediaPlacements = emptyMap(), flowRegions = listOf(r))
        val s = EditorSession(article)
        val page = s.layout(config(80f), meas)
        val hit = s.placeCaretAt(page, 25f, 25f) as PageHit.Caret
        assertEquals(25f, hit.position.virtualY!!, 0.01f)
        assertTrue(s.insertText("Z", page))
        val page2 = s.layout(config(80f), meas)
        val zLine = s.flowPageFor(page2)!!.stories.first().flow.lines
            .firstOrNull { it.glyphs.any { g -> (s.article.blocks[g.blockId] as TextBlock).text.substring(g.from, g.to).contains("Z") } }
        assertNotNull(zLine)
        assertEquals("空区域点击 y=25 输入应落在附近行 y=26 而不是 y=0", 26f, zLine!!.y, 0.01f)
    }

    @Test fun removeFlowRegionCleansSyntheticStreamAndFlowBreaksAndReaddDoesNotReviveBreak() {
        val r = FlowRegion("r", 0, listOf(FlowRing(listOf(
            FlowPoint(0f,0f), FlowPoint(80f,0f), FlowPoint(80f,60f), FlowPoint(0f,60f)
        ))), 0, referenceWidth = 80f)
        val article = Article("a", blocks = emptyMap(), logicalOrder = emptyList(),
            streams = emptyList(), mediaPlacements = emptyMap(), flowRegions = listOf(r))
        val s = EditorSession(article)
        val page = s.layout(config(80f), meas)
        assertTrue(s.placeCaretAt(page, 20f, 5f) is PageHit.Caret)
        assertTrue(s.insertText("Hi", page))
        val bid = s.article.blocks.keys.first()
        assertTrue(s.removeFlowRegion("r"))
        assertTrue("合成流应清理", s.article.streams.none { it.id.value == "__flow_r" })
        assertTrue("文字块必须迁移保留", s.article.streams.any { bid in it.blockIds })
        assertTrue("无 flow 页不应留旧断点", s.article.flowBreaks.isEmpty())
        val legacy = s.layout(config(80f), meas)
        assertNull(s.flowPageFor(legacy))
        val all = legacy.streams.flatMap { it.lines }.flatMap { it.glyphs }.joinToString("") { g ->
            (s.article.blocks[g.blockId] as TextBlock).text.substring(g.from, g.to)
        }
        assertTrue(all.contains("Hi"))
        // 再画区域：旧文字不会被追溯吞进新区域（新语义：区域只影响之后输入），旧断点不复活
        assertTrue(s.addFlowRegion(r.copy(id = "r2", order = 2)))
        val flowPage = s.layout(config(80f), meas)
        val fp = s.flowPageFor(flowPage)!!
        assertTrue("新区域不应自动吞走旧文字", fp.stories.first().flow.lines.flatMap { it.glyphs }.isEmpty())
        assertTrue(flowPage.streams.flatMap { it.lines }.flatMap { it.glyphs }.isNotEmpty())
        assertTrue(s.article.flowBreaks.none { it.blockId == bid })
        // 显式把旧块分配给新区域后才进入 flow
        assertTrue(s.assignFlowBlockRegion(bid, "r2"))
        val assigned = s.layout(config(80f), meas)
        assertTrue(s.flowPageFor(assigned)!!.stories.first().flow.lines.flatMap { it.glyphs }.isNotEmpty())
    }

    @Test fun flowPageSelectionDeleteAndUndoWorkWithSyntheticStreamCaret() {
        val b = BlockId("b")
        val article = Article("a", blocks = mapOf(b to TextBlock(b, "abcdef")), logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("s"), 0, StreamAnchor(1f,1f), listOf(b))),
            mediaPlacements = emptyMap(), flowRegions = listOf(region()),
            flowBlockRegions = mapOf(b to "r"))
        val s = EditorSession(article)
        val page = s.layout(config(), meas)
        val hit = s.placeCaretAt(page, 22f, 5f) as PageHit.Caret
        val pos = hit.position
        assertEquals(b, pos.blockId)
        val a = pos.copy(offsetInBlock = 1, affinity = CaretAffinity.UPSTREAM)
        val c = pos.copy(offsetInBlock = 4, affinity = CaretAffinity.DOWNSTREAM)
        s.setSelection(a, c)
        assertEquals("bcd", s.selectedTextForCopy())
        assertTrue(s.deleteSelection())
        assertEquals("aef", (s.article.blocks[b] as TextBlock).text)
        val page2 = s.layout(config(), meas)
        assertTrue(s.flowPageFor(page2)!!.stories.first().flow.lines.flatMap { it.glyphs }.size == 3)
        assertTrue(s.undo())
        assertEquals("abcdef", (s.article.blocks[b] as TextBlock).text)
    }

    @Test fun explicitBlockRegionOwnershipOverridesSingleStreamOrder() {
        val b1 = BlockId("b1"); val b2 = BlockId("b2")
        val r1 = FlowRegion("r1", 0, listOf(FlowRing(listOf(
            FlowPoint(0f,0f), FlowPoint(80f,0f), FlowPoint(80f,40f), FlowPoint(0f,40f)
        ))), 0, referenceWidth = 80f)
        val r2 = FlowRegion("r2", 0, listOf(FlowRing(listOf(
            FlowPoint(0f,60f), FlowPoint(80f,60f), FlowPoint(80f,100f), FlowPoint(0f,100f)
        ))), 1, referenceWidth = 80f)
        val article = Article("a",
            blocks = mapOf(b1 to TextBlock(b1, "aaa"), b2 to TextBlock(b2, "bbb")),
            logicalOrder = listOf(b1, b2),
            streams = listOf(TextStream(StreamId("s"), 0, StreamAnchor(1f,1f), listOf(b1, b2))),
            mediaPlacements = emptyMap(), flowRegions = listOf(r1, r2),
            flowBlockRegions = mapOf(b1 to "r2", b2 to "r1"))
        val s = EditorSession(article)
        val page = s.layout(config(), meas)
        val fp = s.flowPageFor(page)!!
        assertEquals(2, fp.stories.size)
        val stR1 = fp.stories.first { st -> st.regions.any { it.id == "r1" } }
        val stR2 = fp.stories.first { st -> st.regions.any { it.id == "r2" } }
        assertEquals(setOf(b2), stR1.blockIds.toSet())
        assertEquals(setOf(b1), stR2.blockIds.toSet())
        // 改归属表后下一次排版即换 story，且可撤销
        assertTrue(s.assignFlowBlockRegion(b1, "r1"))
        val page2 = s.layout(config(), meas)
        val fp2 = s.flowPageFor(page2)!!
        assertTrue(fp2.stories.first { it.regions.any { r -> r.id == "r1" } }.blockIds.contains(b1))
        assertTrue(s.undo())
    }

    @Test fun multiRunFlowCaretResolvesCorrectRunAndSelectionHighlightsBothRuns() {
        val b = BlockId("b")
        val outer = FlowRing(listOf(FlowPoint(0f,0f), FlowPoint(90f,0f), FlowPoint(90f,26f), FlowPoint(0f,26f)))
        val hole = FlowRing(listOf(FlowPoint(25f,0f), FlowPoint(70f,0f), FlowPoint(70f,26f), FlowPoint(25f,26f)))
        val r = FlowRegion("r", 0, listOf(outer, hole), 0, referenceWidth = 90f)
        val article = Article("a", blocks = mapOf(b to TextBlock(b, "abcdefgh")), logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("s"), 0, StreamAnchor(1f,1f), listOf(b))),
            mediaPlacements = emptyMap(), flowRegions = listOf(r),
            flowBlockRegions = mapOf(b to "r"))
        val s = EditorSession(article)
        val page = s.layout(config(90f), meas)
        val fp = s.flowPageFor(page)!!
        val line0 = fp.stories.first().flow.lines.first { it.y == 0f }
        assertEquals(2, line0.runs.size)
        // 点第二段（x=75）→ 光标 runIndex=1；page.resolveCaret 必须选回第二 run 的 x 而不是第一 run
        val hit = s.placeCaretAt(page, 72f, 5f) as PageHit.Caret
        val pos = hit.position
        assertEquals(1, pos.flowRunIndex)
        val geo = page.resolveCaret(pos)
        assertNotNull(geo)
        assertTrue("resolveCaret 应落在第二 span x≥70，实际=${geo!!.x}", geo.x >= 69f)
        // 点第一段末尾到第二段开头跨 run 选区，高亮应出现两段矩形
        val p0 = pos.copy(offsetInBlock = 1, flowRunIndex = 0, affinity = CaretAffinity.UPSTREAM, rowHint = 0)
        val p1 = pos.copy(offsetInBlock = 3, flowRunIndex = 1, affinity = CaretAffinity.DOWNSTREAM, rowHint = 0)
        s.setSelection(p0, p1)
        val rects = com.sideroca.shinian.core.edit.SelectionHighlight.rects(s.article, page, s.selectedTextRanges())
        assertTrue("跨 run 选区应有至少两段高亮: $rects", rects.size >= 2)
    }

    @Test fun drawingNewRegionDoesNotTeleportExistingTextAndOnlyNewTypingFlows() {
        val b = BlockId("b")
        val m = BlockId("m")
        val r = FlowRegion("r", 0, listOf(FlowRing(listOf(
            FlowPoint(0f, 120f), FlowPoint(80f, 120f), FlowPoint(80f, 180f), FlowPoint(0f, 180f)
        ))), 0, referenceWidth = 80f)
        val article = Article("a",
            blocks = mapOf(
                b to TextBlock(b, "oldtext"),
                m to MediaBlock(m, MediaKind.IMAGE, "/tmp/x.png")
            ),
            logicalOrder = listOf(b, m),
            streams = listOf(TextStream(StreamId("s"), 0, StreamAnchor(1f, 1f), listOf(b))),
            mediaPlacements = mapOf(m to MediaPlacement(0, 0f, 0f, 40f, 40f)),
            flowRegions = listOf(r))
        val s = EditorSession(article)
        // 首次排版：旧文字仍在旧布局原位（y=0 附近），不会被吞进 y=120 的新区域
        val page = s.layout(config(80f), meas)
        val fp = s.flowPageFor(page)!!
        val oldLine = page.streams.flatMap { it.lines }.firstOrNull { ln ->
            ln.glyphs.any { it.blockId == b }
        }
        assertNotNull("旧文字应仍在页面旧排版中显示", oldLine)
        assertTrue("旧文字不能瞬移到区域 y=120", oldLine!!.y < 60f)
        assertTrue("旧块未被自动归属", s.article.flowBlockRegions[b] == null)
        assertTrue("flow 区域初始没有旧文字", fp.stories.first().flow.lines.flatMap { it.glyphs }.isEmpty())
        // 点击区域空白输入：新块归属到 r，旧文字保持原位
        val hit = s.placeCaretAt(page, 20f, 130f) as PageHit.Caret
        assertNull(hit.position.blockId)
        assertTrue(s.insertText("NEW", page))
        val newBlock = s.article.blocks.values.filterIsInstance<TextBlock>().firstOrNull { it.text == "NEW" }
        assertNotNull(newBlock)
        assertEquals("r", s.article.flowBlockRegions[newBlock!!.id])
        val page2 = s.layout(config(80f), meas)
        val fp2 = s.flowPageFor(page2)!!
        val newGlyphs = fp2.stories.first().flow.lines.flatMap { it.glyphs }
        assertEquals(listOf("N","E","W"), newGlyphs.map { (s.article.blocks[it.blockId] as TextBlock).text.substring(it.from, it.to) })
        // 旧文字仍在旧布局，不消失也不被搬进区域
        val oldLine2 = page2.streams.flatMap { it.lines }.firstOrNull { ln -> ln.glyphs.any { it.blockId == b } }
        assertNotNull(oldLine2)
        assertEquals(oldLine.y, oldLine2!!.y, 0.01f)
    }
}
