package com.sideroca.shinian.core.flow

import com.sideroca.shinian.core.edit.EditorSession
import com.sideroca.shinian.core.layout.CaretPosition
import com.sideroca.shinian.core.layout.StreamLayoutConfig
import com.sideroca.shinian.core.layout.TextMeasurer
import com.sideroca.shinian.core.layout.TextMetrics
import com.sideroca.shinian.core.model.*
import org.junit.Assert.*
import org.junit.Test

class PageTransactionConsistencyTest {
    private val meas = object : TextMeasurer {
        override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
        override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) =
            TextMetrics(10f, -fontSizePx, fontSizePx * 0.3f)
    }
    private val cfg = StreamLayoutConfig(100f, 10f, 1f, 0f, simpleFlow = true)

    private fun rect(id: String, page: Int, order: Int = 0, top: Float = 0f) = FlowRegion(
        id, page, listOf(FlowRing(listOf(
            FlowPoint(0f, top), FlowPoint(100f, top), FlowPoint(100f, top + 60f), FlowPoint(0f, top + 60f)
        ))), order, referenceWidth = 100f
    )

    @Test fun remapOnSplitMapsBeforeAtAndAfterAndDropsBoundary() {
        val b = BlockId("b")
        val nb = BlockId("new")
        val other = BlockId("o")
        val breaks = listOf(
            FlowBreak(other, 2),
            FlowBreak(b, 3),
            FlowBreak(b, 10),
            FlowBreak(b, 15),
            FlowBreak(b, 20),
            FlowBreak(b, 15),
            FlowBreak(b, 10)
        )
        val out = FlowBreakMaintenance.remapOnSplit(breaks, b, nb, splitAt = 10)
        // 其他块保留；source<10 保留；==10 丢弃；>10 迁到 new 且 offset-splitAt；按 key 去重保持顺序
        assertEquals(
            listOf(FlowBreak(other, 2), FlowBreak(b, 3), FlowBreak(nb, 5), FlowBreak(nb, 10)),
            out
        )
    }

    @Test fun deleteMiddlePageRemovesRegionOwnersBreaksAndShiftsFollowingPageRegions() {
        val b0 = BlockId("b0"); val b1 = BlockId("b1"); val b2 = BlockId("b2")
        val m0 = BlockId("m0"); val m1 = BlockId("m1"); val m2 = BlockId("m2")
        val s0 = StreamId("s0"); val s1 = StreamId("s1"); val s2 = StreamId("s2")
        val r1 = rect("r1", page = 1, order = 0)
        val r2 = rect("r2", page = 2, order = 1)
        val article = Article(
            "a",
            blocks = mapOf(
                b0 to TextBlock(b0, "p0text"), m0 to MediaBlock(m0, MediaKind.IMAGE, "/tmp/m0.png"),
                b1 to TextBlock(b1, "p1text"), m1 to MediaBlock(m1, MediaKind.IMAGE, "/tmp/m1.png"),
                b2 to TextBlock(b2, "p2text"), m2 to MediaBlock(m2, MediaKind.IMAGE, "/tmp/m2.png")
            ),
            logicalOrder = listOf(b0, m0, b1, m1, b2, m2),
            streams = listOf(
                TextStream(s0, 0, StreamAnchor(1f, 1f), listOf(b0)),
                TextStream(s1, 1, StreamAnchor(1f, 1f), listOf(b1)),
                TextStream(s2, 2, StreamAnchor(1f, 1f), listOf(b2))
            ),
            mediaPlacements = mapOf(
                m0 to MediaPlacement(0, 0f, 0f, 10f, 10f),
                m1 to MediaPlacement(1, 0f, 0f, 10f, 10f),
                m2 to MediaPlacement(2, 0f, 0f, 10f, 10f)
            ),
            flowRegions = listOf(r1, r2),
            flowBreaks = listOf(FlowBreak(b0, 2), FlowBreak(b1, 2), FlowBreak(b2, 2)),
            flowBlockRegions = mapOf(b1 to "r1", b2 to "r2")
        )
        val s = EditorSession(article, CaretPosition(2, s2, b2, 2), 2)
        assertTrue(s.deletePage(1))

        assertEquals(2, s.pageCount())
        assertFalse(s.article.blocks.containsKey(b1))
        assertFalse(s.article.blocks.containsKey(m1))
        assertTrue(s.article.streams.none { it.id == s1 })
        assertEquals(1, s.article.streams.first { it.id == s2 }.pageIndex)
        assertFalse(s.article.mediaPlacements.containsKey(m1))
        assertEquals(0, s.article.mediaPlacements[m0]!!.pageIndex)
        assertEquals(1, s.article.mediaPlacements[m2]!!.pageIndex)
        assertEquals(listOf("r2"), s.article.flowRegions.map { it.id })
        assertEquals(1, s.article.flowRegions.single().pageIndex)
        assertEquals(mapOf(b2 to "r2"), s.article.flowBlockRegions)
        assertEquals(setOf(FlowBreak(b0, 2), FlowBreak(b2, 2)), s.article.flowBreaks.toSet())
        assertEquals("断点不应残留到已删块", 0, s.article.flowBreaks.count { it.blockId == b1 })
        // 当前页原本在被删页之后（2）→ 前移为 1，光标落到该页 stream
        assertEquals(1, s.pageIndex)
        assertEquals(b2, s.caret?.blockId)
        assertEquals(s2, s.caret?.streamId)
        assertTrue(s.article.validate().toString(), s.article.validate().isEmpty())

        // 删页后第 3 页（现第 2 页）的 region/归属仍参与 flow 排版
        val page = s.layout(cfg, meas)
        val fp = s.flowPageFor(page)
        assertNotNull(fp)
        assertTrue(fp!!.regions.any { it.id == "r2" && it.pageIndex == 1 })
        assertTrue(fp.flow.lines.flatMap { it.glyphs }.any { it.blockId == b2 })
        assertEquals(1, page.media.count { it.blockId == m2 })

        // Undo 完整恢复一次删页事务
        assertTrue(s.undo())
        assertEquals(article, s.article)
        assertEquals(3, s.pageCount())
        assertEquals(2, s.pageIndex)
        assertEquals(2, s.caret?.pageIndex)
        assertTrue(s.redo())
        assertEquals(1, s.pageIndex)
        assertFalse(s.article.blocks.containsKey(b1))
        assertEquals(1, s.article.flowRegions.single().pageIndex)
        assertEquals(mapOf(b2 to "r2"), s.article.flowBlockRegions)
        assertEquals(setOf(FlowBreak(b0, 2), FlowBreak(b2, 2)), s.article.flowBreaks.toSet())
    }

    private fun threePageFlowArticle(): Article {
        val t0 = BlockId("t0"); val t1 = BlockId("t1"); val t2 = BlockId("t2")
        val s0 = StreamId("s0"); val s1 = StreamId("s1"); val s2 = StreamId("s2")
        return Article(
            "a",
            blocks = mapOf(t0 to TextBlock(t0, "aaa"), t1 to TextBlock(t1, "bbb"), t2 to TextBlock(t2, "ccc")),
            logicalOrder = listOf(t0, t1, t2),
            streams = listOf(
                TextStream(s0, 0, StreamAnchor(1f, 1f), listOf(t0)),
                TextStream(s1, 1, StreamAnchor(1f, 1f), listOf(t1)),
                TextStream(s2, 2, StreamAnchor(1f, 1f), listOf(t2))
            ),
            mediaPlacements = emptyMap(),
            flowRegions = listOf(rect("r0", 0, 0), rect("r1", 1, 1), rect("r2", 2, 2)),
            flowBreaks = listOf(FlowBreak(t0, 1), FlowBreak(t1, 1), FlowBreak(t2, 1)),
            flowBlockRegions = mapOf(t0 to "r0", t1 to "r1", t2 to "r2")
        )
    }

    @Test fun deleteFirstAndLastPageBoundariesKeepPageIndexValidAndCleanFlowFields() {
        val article = threePageFlowArticle()
        val t1 = BlockId("t1")
        val s1 = StreamId("s1")
        val s = EditorSession(article, CaretPosition(1, s1, t1, 1), 1)

        // 删第 0 页（当前页在删除页之后 → 留在原逻辑页，现 index 0）
        assertTrue(s.deletePage(0))
        assertEquals(2, s.pageCount())
        assertEquals(0, s.pageIndex)
        assertEquals(t1, s.caret?.blockId)
        assertEquals(listOf("r1", "r2"), s.article.flowRegions.map { it.id })
        assertEquals(listOf(0, 1), s.article.flowRegions.map { it.pageIndex })
        assertEquals(mapOf(BlockId("t1") to "r1", BlockId("t2") to "r2"), s.article.flowBlockRegions)
        assertEquals(0, s.article.flowBreaks.count { it.blockId == BlockId("t0") })
        assertTrue(s.undo())
        assertEquals(article, s.article)
        assertEquals(1, s.pageIndex)

        // 删最后一页（当前页不变，pageIndex 仍合法）
        assertTrue(s.deletePage(2))
        assertEquals(2, s.pageCount())
        assertEquals(1, s.pageIndex)
        assertEquals(BlockId("t1"), s.caret?.blockId)
        assertEquals(listOf("r0", "r1"), s.article.flowRegions.map { it.id })
        assertEquals(mapOf(BlockId("t0") to "r0", BlockId("t1") to "r1"), s.article.flowBlockRegions)
        assertEquals(0, s.article.flowBreaks.count { it.blockId == BlockId("t2") })
        assertEquals(1, s.article.flowBreaks.count { it.blockId == BlockId("t1") })
    }

    @Test fun cannotDeleteOnlyPageWithStream() {
        val b = BlockId("b")
        val article = Article(
            "a", blocks = mapOf(b to TextBlock(b, "abc")), logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("s"), 0, StreamAnchor(1f, 1f), listOf(b))),
            mediaPlacements = emptyMap(), flowRegions = listOf(rect("r", 0)),
            flowBlockRegions = mapOf(b to "r")
        )
        val s = EditorSession(article)
        assertFalse(s.deletePage(0))
        assertEquals(article, s.article)
        assertEquals(0, s.undoDepth)
    }

    @Test fun splitOverflowRemapsFlowBreaksAndUndoRedoRestores() {
        val b = BlockId("b")
        val text = "abcdefghij".repeat(10)
        val region = rect("r1", page = 0)
        val article = Article(
            "a",
            blocks = mapOf(b to TextBlock(b, text)),
            logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("s"), 0, StreamAnchor(1f, 1f), listOf(b))),
            mediaPlacements = emptyMap(),
            flowRegions = listOf(region),
            flowBreaks = listOf(FlowBreak(b, 5), FlowBreak(b, 20), FlowBreak(b, 25), FlowBreak(b, 35)),
            flowBlockRegions = mapOf(b to "r1")
        )
        val s = EditorSession(article, CaretPosition(0, StreamId("s"), b, 45), 0)
        assertNotNull("确认走 flow 页排版路径", s.flowPageFor(s.layout(cfg, meas)))
        val newPage = s.splitOverflowToNextPage(27f, cfg, meas)
        assertEquals(1, newPage)
        assertEquals(1, s.pageIndex)

        val prefix = s.article.blocks[b] as TextBlock
        assertEquals(20, prefix.text.length)
        val suffixId = s.article.blocks.values.filterIsInstance<TextBlock>().first { it.id != b }.id
        val suffix = s.article.blocks[suffixId] as TextBlock
        assertEquals(80, suffix.text.length)
        // 5 留 source；20==splitAt 丢弃；25/35 迁到 suffix 且减 20 → 5/15
        assertEquals(
            listOf(FlowBreak(b, 5), FlowBreak(suffixId, 5), FlowBreak(suffixId, 15)),
            s.article.flowBreaks
        )
        assertTrue(s.article.flowBreaks.none { it.offset <= 0 || it.offset >= (s.article.blocks[it.blockId] as TextBlock).text.length })
        // 既有归属逻辑保持：前缀留旧页归属，跨页 suffix 不继承
        assertEquals("r1", s.article.flowBlockRegions[b])
        assertFalse(s.article.flowBlockRegions.containsKey(suffixId))

        assertTrue(s.undo())
        assertEquals(article, s.article)
        assertEquals(0, s.pageIndex)
        assertEquals(1, s.pageCount())
        assertTrue(s.redo())
        assertEquals(1, s.pageIndex)
        assertEquals(2, s.article.blocks.values.count { it is TextBlock })
        assertTrue(s.article.blocks.values.any { it is PageBreakBlock })
        assertEquals(
            listOf(FlowBreak(b, 5), FlowBreak(suffixId, 5), FlowBreak(suffixId, 15)),
            s.article.flowBreaks
        )
        assertEquals("r1", s.article.flowBlockRegions[b])
        assertFalse(s.article.flowBlockRegions.containsKey(suffixId))
    }
}
