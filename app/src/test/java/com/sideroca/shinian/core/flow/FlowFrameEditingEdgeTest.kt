package com.sideroca.shinian.core.flow

import com.sideroca.shinian.core.edit.EditorSession
import com.sideroca.shinian.core.layout.CaretAffinity
import com.sideroca.shinian.core.layout.CaretPosition
import com.sideroca.shinian.core.layout.LayoutMode
import com.sideroca.shinian.core.layout.PageHit
import com.sideroca.shinian.core.layout.StreamLayoutConfig
import com.sideroca.shinian.core.layout.TextMeasurer
import com.sideroca.shinian.core.layout.TextMetrics
import com.sideroca.shinian.core.model.*
import org.junit.Assert.*
import org.junit.Test

class FlowFrameEditingEdgeTest {
    private val meas = object : TextMeasurer {
        override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
        override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) = TextMetrics(10f, -10f, 3f)
    }
    private val cfg = StreamLayoutConfig(
        contentWidth = 40f, baseFontPx = 10f, lineSpacingMultiplier = 1f, lineSpacingExtra = 0f,
        layoutMode = LayoutMode.POLYGON_V2, simpleFlow = true
    )

    private fun verticalRegion(id: String = "r", width: Float = 40f, height: Float = 100f, hole: FlowRing? = null): FlowRegion {
        val rings = ArrayList<FlowRing>()
        rings.add(FlowRing(listOf(
            FlowPoint(0f, 0f), FlowPoint(width, 0f), FlowPoint(width, height), FlowPoint(0f, height)
        )))
        if (hole != null) rings.add(hole)
        return FlowRegion(id, 0, rings, 0, referenceWidth = width, flowFrame = FlowFrameSpec.verticalLtr())
    }

    private fun verticalArticle(region: FlowRegion, blockId: BlockId, text: String, breaks: List<FlowBreak> = emptyList()): Article {
        return Article(
            "a", blocks = mapOf(blockId to TextBlock(blockId, text)), logicalOrder = listOf(blockId),
            streams = listOf(TextStream(StreamId("s"), 0, StreamAnchor(1f, 1f), listOf(blockId))),
            mediaPlacements = emptyMap(), flowRegions = listOf(region),
            flowBreaks = breaks, flowBlockRegions = mapOf(blockId to region.id)
        )
    }

    @Test fun verticalHitPlaceCaretImePairCommitAndUndoRedoKeepFrame() {
        val b = BlockId("b")
        val r = verticalRegion()
        val s = EditorSession(verticalArticle(r, b, "ABCDEFGHIJ"))
        val page = s.layout(cfg, meas)
        val fp = s.flowPageFor(page)!!
        val story = fp.stories.first()
        val line = story.flow.lines.first()
        val gB = line.glyphs[1]
        val hit = s.placeCaretAt(page, gB.pageCenterX, gB.pageY + gB.pageHeight - 1f)
        assertTrue(hit is PageHit.Caret)
        val pos = (hit as PageHit.Caret).position
        assertEquals(b, pos.blockId)
        assertEquals(2, pos.offsetInBlock)
        assertTrue(pos.flowLineIndex >= 0)
        // IME 成对提交：插入 "()" 后光标回括号中间（offset 3）
        assertTrue(s.insertAutoPairedText("(", page))
        assertEquals("AB()CDEFGHIJ", (s.article.blocks[b] as TextBlock).text)
        assertEquals(3, s.caret!!.offsetInBlock)
        val page2 = s.layout(cfg, meas)
        val fp2 = s.flowPageFor(page2)!!
        assertEquals("竖排方向保持", 90f, fp2.stories.first().flow.lines.first().directionDeg, 0.01f)
        assertEquals(12, fp2.stories.first().flow.lines.sumOf { it.glyphs.size })
        // 新括号应在竖排页面坐标中可见且可命中
        val paren = fp2.stories.first().flow.lines.flatMap { it.glyphs }.first { it.from == 2 }
        val hit2 = FlowPageAdapter.hit(fp2, paren.pageCenterX, paren.pageCenterY)
        assertTrue(hit2 is PageHit.Caret && (hit2 as PageHit.Caret).position.blockId == b)
        // undo/redo 恢复原文与竖排布局
        val afterIme = s.article
        assertTrue(s.undo())
        assertEquals("ABCDEFGHIJ", (s.article.blocks[b] as TextBlock).text)
        assertTrue(s.redo())
        assertEquals(afterIme, s.article)
        assertEquals("AB()CDEFGHIJ", (s.article.blocks[b] as TextBlock).text)
    }

    @Test fun verticalMultiRunInsertAtRunStartStaysInRunWithFlowBreak() {
        val b = BlockId("b")
        val hole = FlowRing(listOf(
            FlowPoint(1f, 30f), FlowPoint(13f, 30f), FlowPoint(13f, 50f), FlowPoint(1f, 50f)
        ))
        val r = verticalRegion(hole = hole)
        val s = EditorSession(verticalArticle(r, b, "abcdef"))
        val page = s.layout(cfg, meas)
        val fp = s.flowPageFor(page)!!
        val story = fp.stories.first()
        val line = story.flow.lines.first()
        assertEquals(2, line.runs.size)
        val run1 = line.runs.first { it.runIndex == 1 }
        assertEquals(2, run1.startOffset)
        val space = story.flow.regionFrames["r"]!!
        // 点在 run1 首字左侧 → offset=2 属于 run1 开头
        val p = space.flowToPage(run1.x0 + 1f, line.y + line.height / 2f)
        val hit = s.placeCaretAt(page, p.x, p.y)
        assertTrue(hit is PageHit.Caret)
        val pos = (hit as PageHit.Caret).position
        assertEquals(2, pos.offsetInBlock)
        assertEquals(1, pos.flowRunIndex)
        assertEquals(2, pos.flowRunStartOffset)
        assertTrue(s.insertText("X", page))
        assertTrue("run 开头输入应建立 FlowBreak 防回流", s.article.flowBreaks.any { it.blockId == b && it.offset == 2 })
        assertEquals("abXcdef", (s.article.blocks[b] as TextBlock).text)
        val page2 = s.layout(cfg, meas)
        val fp2 = s.flowPageFor(page2)!!
        val xGlyph = fp2.stories.first().flow.lines.flatMap { it.glyphs }.first { it.from == 2 }
        assertTrue("新字必须留在洞后的 run1，不回流到 run0/洞内: y=${xGlyph.pageY}", xGlyph.pageY >= 49f)
        assertTrue(s.undo())
        assertEquals("abcdef", (s.article.blocks[b] as TextBlock).text)
        assertTrue(s.article.flowBreaks.isEmpty())
        assertTrue(s.redo())
        assertEquals("abXcdef", (s.article.blocks[b] as TextBlock).text)
        assertTrue(s.article.flowBreaks.any { it.blockId == b && it.offset == 2 })
    }

    @Test fun flowPageCrossBlockSelectionDeleteMergesOwnerAndBreaks() {
        val b1 = BlockId("b1"); val b2 = BlockId("b2")
        val r = verticalRegion()
        val article = Article(
            "a",
            blocks = mapOf(b1 to TextBlock(b1, "abc"), b2 to TextBlock(b2, "def")),
            logicalOrder = listOf(b1, b2),
            streams = listOf(TextStream(StreamId("s"), 0, StreamAnchor(1f, 1f), listOf(b1, b2))),
            mediaPlacements = emptyMap(), flowRegions = listOf(r),
            flowBreaks = listOf(FlowBreak(b1, 1), FlowBreak(b2, 1)),
            flowBlockRegions = mapOf(b1 to "r", b2 to "r")
        )
        val s = EditorSession(article)
        val page = s.layout(cfg, meas)
        assertNotNull(s.flowPageFor(page))
        s.setSelection(
            CaretPosition(0, StreamId("s"), b1, 1, CaretAffinity.UPSTREAM),
            CaretPosition(0, StreamId("s"), b2, 2, CaretAffinity.DOWNSTREAM)
        )
        assertEquals("bcde", s.selectedTextForCopy())
        assertTrue(s.deleteSelection())
        assertFalse(s.article.blocks.containsKey(b2))
        assertEquals("af", (s.article.blocks[b1] as TextBlock).text)
        assertEquals("r", s.article.flowBlockRegions[b1])
        assertFalse(s.article.flowBlockRegions.containsKey(b2))
        // b2@1 位于删除范围内丢弃；b1@1 位于 firstStart 保留
        assertEquals(listOf(FlowBreak(b1, 1)), s.article.flowBreaks)
        val page2 = s.layout(cfg, meas)
        val fp2 = s.flowPageFor(page2)!!
        val line2 = fp2.stories.first().flow.lines.first()
        val gF = line2.glyphs.first { it.from == 1 }
        val hit = FlowPageAdapter.hit(fp2, gF.pageCenterX, gF.pageCenterY)
        assertTrue(hit is PageHit.Caret)
        assertEquals(b1, (hit as PageHit.Caret).position.blockId)
        assertEquals(2, hit.position.offsetInBlock)
        assertTrue(s.undo())
        assertEquals(article, s.article)
        assertTrue(s.redo())
        assertEquals("af", (s.article.blocks[b1] as TextBlock).text)
    }

    @Test fun verticalAnchoredRegionFixedCapacityStillWorks() {
        val b = BlockId("b")
        val r = verticalRegion(height = 60f).copy(
            anchors = listOf(FlowAnchor("a1", "r", 0f, 0f, 1))
        )
        val article = Article(
            "a", blocks = mapOf(b to TextBlock(b, "a".repeat(20))), logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("s"), 0, StreamAnchor(1f, 1f), listOf(b))),
            mediaPlacements = emptyMap(), flowRegions = listOf(r),
            flowBlockRegions = mapOf(b to "r")
        )
        val s = EditorSession(article)
        val page = s.layout(cfg.copy(contentWidth = 40f), meas)
        val fp = s.flowPageFor(page)!!
        assertTrue(fp.flow.anchorErrors.toString(), fp.flow.anchorErrors.isEmpty())
        val lines = fp.stories.first().flow.lines
        assertTrue(lines.isNotEmpty())
        assertTrue("锚点竖排也固定区域不延长", fp.flow.extensions.isEmpty())
        assertNull(fp.flow.autoExtendedBottom)
        assertTrue(lines.all { it.pageStartY >= -0.5f && it.pageStartY <= 60.5f })
        val visible = lines.sumOf { it.glyphs.size }
        assertTrue(visible in 1 until 20)
        assertEquals(20, visible + fp.flow.pending.sumOf { it.end - it.start })
        val g = lines.first().glyphs.first()
        val hit = FlowPageAdapter.hit(fp, g.pageCenterX, g.pageCenterY)
        assertTrue(hit is PageHit.Caret && (hit as PageHit.Caret).position.blockId == b)
    }
}
