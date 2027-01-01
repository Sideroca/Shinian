package com.sideroca.shinian.core.flow

import com.sideroca.shinian.core.edit.EditorSession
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
            mediaPlacements = emptyMap(), flowRegions = listOf(region())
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
        val hit = s.placeCaretAt(page, 20f, 25f)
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
        assertTrue(s.placeCaretAt(page, 20f, 25f) is PageHit.Caret)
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
            mediaPlacements = emptyMap(), flowRegions = listOf(r1, r2))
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
}
