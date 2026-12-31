package com.sideroca.shinian.core.layout

import com.sideroca.shinian.core.edit.EditorSession
import com.sideroca.shinian.core.media.MediaInsertionAnchorResolver
import com.sideroca.shinian.core.media.MediaPlacementSolver
import com.sideroca.shinian.core.layout.CaretPosition
import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.MediaBlock
import com.sideroca.shinian.core.model.MediaGeometry
import com.sideroca.shinian.core.model.MediaKind
import com.sideroca.shinian.core.model.MediaPlacement
import com.sideroca.shinian.core.model.StreamAnchor
import com.sideroca.shinian.core.model.StreamId
import com.sideroca.shinian.core.model.TextBlock
import com.sideroca.shinian.core.model.TextStream
import com.sideroca.shinian.core.model.TextStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 收敛模式（simpleFlow）：横向区域固定 x 范围向下续写，无自动回退/续排/兜底/合成 overflow。 */
class SimpleFlowTest {
    private class M : TextMeasurer {
        override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
        override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) =
            TextMetrics(10f, -10f, 3f)
    }

    private val cfg = StreamLayoutConfig(
        contentWidth = 300f, baseFontPx = 10f, lineSpacingMultiplier = 1f, lineSpacingExtra = 0f,
        textMediaGapPx = 5f, minTextWidth = 7f, mediaVerticalPad = 0f, simpleFlow = true
    )
    private val measurer = M()

    private fun assertCovered(article: Article, page: PageLayoutResult) {
        for ((id, b) in article.blocks) {
            if (b !is TextBlock) continue
            val len = b.text.length
            if (len == 0) continue
            val intervals = page.streams.asSequence().flatMap { it.lines.asSequence() }
                .filter { it.blockId == id && it.endOffset > it.startOffset }
                .map { it.startOffset.coerceIn(0, len) to it.endOffset.coerceIn(0, len) }
                .toList()
            for (i in 0 until len) {
                val ch = b.text[i]
                if (ch == '\n' || ch == '\r') continue
                assertTrue("char $i of ${id.value} not covered", intervals.any { i >= it.first && i < it.second })
            }
        }
    }

    @Test
    fun leftHorizontalAreaKeepsFixedXAndContinuesBelowMedia() {
        val l = BlockId("l")
        val m = BlockId("m")
        val text = "a".repeat(200)
        val article = Article(
            id = "a",
            blocks = mapOf(l to TextBlock(l, text), m to MediaBlock(m, MediaKind.IMAGE)),
            logicalOrder = listOf(l, m),
            streams = listOf(TextStream(StreamId("left"), 0, StreamAnchor(1f, 1f), listOf(l))),
            mediaPlacements = mapOf(m to MediaPlacement(0, 100f, 0f, 100f, 80f))
        )
        val page = ArticleLayout.layout(article, 0, cfg, measurer)
        val left = page.stream(StreamId("left"))
        assertTrue(left != null && left.lines.isNotEmpty())
        val lines = left!!.lines
        // 固定左侧 x 范围（媒体 100..200，pad 5 -> 左侧文字右缘 <= 95）
        assertTrue("left lines should keep x<=95: ${lines.map { it.x1 }}", lines.all { it.x1 <= 95.5f })
        // 继续向下，越过媒体底边 80
        assertTrue("should continue below media bottom", lines.any { it.y >= 80f })
        assertCovered(article, page)
        // 不产生兜底 overflow 合成流
        assertTrue(page.streams.none { it.streamId.value.startsWith("__overflow") })
    }

    @Test
    fun simpleFlowDoesNotWriteHomeDuringLayout() {
        val b = BlockId("b")
        val article = Article(
            id = "a",
            blocks = mapOf(b to TextBlock(b, "abcdef")),
            logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(1f, 1f), listOf(b))),
            mediaPlacements = emptyMap()
        )
        val s = EditorSession(article)
        val page = s.layout(cfg, measurer)
        assertTrue(page.streams.isNotEmpty())
        assertNull(s.article.streams.single().home)
    }

    @Test
    fun clickBlankRightAreaCreatesTextInRightFixedArea() {
        val l = BlockId("l")
        val m = BlockId("m")
        val article = Article(
            id = "a",
            blocks = mapOf(
                l to TextBlock(l, "left"),
                m to MediaBlock(m, MediaKind.IMAGE)
            ),
            logicalOrder = listOf(l, m),
            streams = listOf(TextStream(StreamId("left"), 0, StreamAnchor(1f, 1f), listOf(l))),
            mediaPlacements = mapOf(m to MediaPlacement(0, 100f, 0f, 100f, 80f))
        )
        val s = EditorSession(article)
        val page = s.layout(cfg, measurer)
        val hit = s.placeCaretAt(page, 250f, 10f)
        assertTrue(hit is PageHit.Caret)
        val pos = (hit as PageHit.Caret).position
        assertTrue("blank right click should be virtual caret", pos.blockId == null)
        assertTrue(s.insertText("xyz", page))
        val blockId = s.caret?.blockId
        assertTrue(blockId != null)
        val page2 = s.layout(cfg, measurer)
        val lines = page2.streams.flatMap { it.lines }.filter { it.blockId == blockId }
        assertTrue("new text should exist", lines.isNotEmpty())
        assertTrue("new right-area text should stay in right x range: ${lines.map { it.x0 }}",
            lines.all { it.x0 >= 200f })
    }

    @Test
    fun clickBlankLowerInRightAreaCreatesTextNearClickedRowWithoutLeadingNewlines() {
        val l = BlockId("l")
        val m = BlockId("m")
        val article = Article(
            id = "a",
            blocks = mapOf(
                l to TextBlock(l, "left"),
                m to MediaBlock(m, MediaKind.IMAGE)
            ),
            logicalOrder = listOf(l, m),
            streams = listOf(TextStream(StreamId("left"), 0, StreamAnchor(1f, 1f), listOf(l))),
            mediaPlacements = mapOf(m to MediaPlacement(0, 100f, 0f, 100f, 80f))
        )
        val s = EditorSession(article)
        val page = s.layout(cfg, measurer)
        val hit = s.placeCaretAt(page, 250f, 150f)
        assertTrue(hit is PageHit.Caret)
        val pos = (hit as PageHit.Caret).position
        assertTrue("virtual caret should track clicked row: ${pos.virtualY}", (pos.virtualY ?: 0f) >= 120f)
        assertTrue(s.insertText("xyz", page))
        val blockId = s.caret?.blockId!!
        assertEquals("xyz", (s.article.blocks[blockId] as TextBlock).text)
        val page2 = s.layout(cfg, measurer)
        val lines = page2.streams.flatMap { it.lines }.filter { it.blockId == blockId }
        assertTrue(lines.isNotEmpty())
        assertTrue("text should appear near clicked row, not top: ${lines.map { it.y }}", lines.any { it.y >= 120f })
        assertTrue("keep right x range: ${lines.map { it.x0 }}", lines.all { it.x0 >= 200f })
    }

    @Test
    fun simpleFlowInsertMediaDoesNotSplitBlockOrCreateStream() {
        val t = BlockId("t")
        val article = Article(
            id = "a",
            blocks = mapOf(t to TextBlock(t, "abcdef")),
            logicalOrder = listOf(t),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(1f, 1f), listOf(t))),
            mediaPlacements = emptyMap()
        )
        val s = EditorSession(article, CaretPosition(0, StreamId("main"), t, 3))
        s.layout(cfg, measurer)
        val mId = BlockId("m")
        val pl = MediaPlacement(0, 40f, 0f, 60f, 40f)
        val ok = s.insertMedia(MediaBlock(mId, MediaKind.IMAGE), pl, 300f, 7f, 5f)
        assertTrue(detailMessage(s, ok), ok)
        assertEquals("insert must not split text block", 1, s.article.streams.size)
        assertEquals(1, s.article.streams.single().blockIds.size)
        assertEquals(t, s.article.streams.single().blockIds.single())
        assertEquals("abcdef", (s.article.blocks[t] as TextBlock).text)
        assertEquals(listOf(t, mId), s.article.logicalOrder)
        val page = s.layout(cfg, measurer)
        assertCovered(article.copy(blocks = s.article.blocks), page)
        // 插入后光标仍在原内容位置，必须可解析
        val slot = s.caret?.let { page.resolveCaret(it) }
        assertTrue("caret should resolve after media insert", slot != null)
        // 删除媒体正文应完全不变、块/流也不拆
        assertTrue(s.deleteMediaBlock(mId))
        assertEquals("abcdef", (s.article.blocks[t] as TextBlock).text)
        assertEquals(1, s.article.streams.size)
        assertTrue(!s.article.blocks.containsKey(mId))
    }

    @Test
    fun simpleFlowResizeAreaKeepsMediaPosition() {
        val m = BlockId("m")
        val article = Article(
            id = "a",
            blocks = mapOf(m to MediaBlock(m, MediaKind.IMAGE)),
            logicalOrder = listOf(m),
            streams = emptyList(),
            mediaPlacements = mapOf(m to MediaPlacement(0, 60f, 20f, 50f, 50f))
        )
        val s = EditorSession(article)
        s.layout(cfg, measurer)
        assertTrue(s.updateMediaPlacement(m) { it.withOccupancy(400f, 200f) })
        val pl = s.article.mediaPlacements[m]!!
        assertEquals(60f, pl.x, 0.01f)
        assertEquals(20f, pl.y, 0.01f)
        assertEquals(400f, pl.occupancyWidth, 0.5f)
        assertEquals(200f, pl.occupancyHeight, 0.5f)
        val page = s.layout(cfg, measurer)
        val placed = page.media.single { it.blockId == m }.placement
        assertEquals("layout must keep media x fixed", 60f, placed.x, 0.01f)
        assertEquals("layout must keep media y fixed", 20f, placed.y, 0.01f)
    }

    @Test
    fun mediaStartingAtNextLineDoesNotShrinkPreviousLine() {
        val t = BlockId("t")
        val m = BlockId("m")
        val text = "a".repeat(60)
        val article = Article(
            id = "a",
            blocks = mapOf(t to TextBlock(t, text), m to MediaBlock(m, MediaKind.IMAGE)),
            logicalOrder = listOf(t, m),
            streams = listOf(
                TextStream(StreamId("main"), 0, StreamAnchor(1f, 1f), listOf(t),
                    com.sideroca.shinian.core.model.StreamHome(0f, 300f, 0f, 1e7f))
            ),
            // 媒体顶边正好贴在第一排底边（第一排行高 13）
            mediaPlacements = mapOf(m to MediaPlacement(0, 100f, 13f, 100f, 40f))
        )
        val page = ArticleLayout.layout(article, 0, cfg, measurer)
        val first = page.stream(StreamId("main"))!!.lines.first()
        assertTrue("first line should stay full width (30 chars), got ${first.endOffset}: ${first.glyphs.size}",
            first.endOffset == 30)
    }

    @Test
    fun simpleFlowClickRightOfMediaUsesRightAreaNotLeftLine() {
        val t = BlockId("t")
        val m = BlockId("m")
        val article = Article(
            id = "a",
            blocks = mapOf(
                t to TextBlock(t, "left"),
                m to MediaBlock(m, MediaKind.IMAGE)
            ),
            logicalOrder = listOf(t, m),
            streams = listOf(
                TextStream(StreamId("main"), 0, StreamAnchor(1f, 1f), listOf(t),
                    com.sideroca.shinian.core.model.StreamHome(0f, 300f, 0f, 1e7f))
            ),
            mediaPlacements = mapOf(m to MediaPlacement(0, 150f, 0f, 120f, 80f))
        )
        val s = EditorSession(article)
        val page = s.layout(cfg, measurer)
        val hit = s.placeCaretAt(page, 285f, 10f)
        assertTrue(hit is PageHit.Caret)
        val pos = (hit as PageHit.Caret).position
        assertTrue("right blank should be virtual caret, not left line: $pos", pos.blockId == null)
        val region = page.stream(pos.streamId)?.region
        assertTrue("should choose right area: region=${region?.x0}", region != null && region.x0 >= 270f)
        assertTrue(s.insertText("R", page))
        val blockId = s.caret?.blockId
        assertTrue(blockId != null)
        val page2 = s.layout(cfg, measurer)
        val lines = page2.streams.flatMap { it.lines }.filter { it.blockId == blockId }
        assertTrue(lines.isNotEmpty())
        assertTrue("new text should stay in right area: ${lines.map { it.x0 }}", lines.all { it.x0 >= 270f })
    }

    @Test
    fun simpleFlowSecondMediaAvoidsExistingMediaSpan() {
        val t = BlockId("t")
        val m = BlockId("m")
        val article = Article(
            id = "a",
            blocks = mapOf(
                t to TextBlock(t, "abcdefghij"),
                m to MediaBlock(m, MediaKind.IMAGE)
            ),
            logicalOrder = listOf(t, m),
            streams = listOf(
                TextStream(StreamId("main"), 0, StreamAnchor(1f, 1f), listOf(t),
                    com.sideroca.shinian.core.model.StreamHome(0f, 300f, 0f, 1e7f))
            ),
            mediaPlacements = mapOf(m to MediaPlacement(0, 180f, 0f, 100f, 60f))
        )
        val s = EditorSession(article)
        val page = s.layout(cfg, measurer)
        val caret = CaretPosition(0, StreamId("main"), t, 3)
        val ctx = MediaInsertionAnchorResolver.resolve(page, caret, 300f)
        assertTrue(ctx != null)
        val solved = MediaPlacementSolver.solve(
            context = ctx, naturalWidth = 200f, naturalHeight = 100f,
            contentWidth = 300f, gap = 5f, minWidth = 7f, minHeight = 1f, allowPush = true
        )
        assertTrue(solved != null)
        val r = solved!!
        assertTrue("second media must stay left of existing media: x=${r.x} w=${r.width}",
            r.x + r.width <= 180f + 0.5f)
    }

    @Test
    fun unifiedAreaCollapsesDisplayAndOccupancyIntoOneRect() {
        val pl = MediaPlacement(
            pageIndex = 0, x = 10f, y = 20f, width = 200f, height = 100f,
            placeholderWidth = 120f, placeholderHeight = 80f,
            placeholderScale = 1.5f, placeholderFixed = true
        )
        val u = MediaGeometry.unifiedArea(pl)
        assertEquals(120f, u.width, 0.01f)
        assertEquals(80f, u.height, 0.01f)
        assertFalse(u.hasPlaceholderOverride)
        val disp = MediaGeometry.displayBox(u)
        val occ = MediaGeometry.occupancyBox(u)
        assertEquals(occ.left, disp.left, 0.01f)
        assertEquals(occ.right, disp.right, 0.01f)
        assertEquals(occ.top, disp.top, 0.01f)
        assertEquals(occ.bottom, disp.bottom, 0.01f)
    }

    @Test
    fun simpleFlowBackspaceDoesNotDeleteBlockMedia() {
        val t = BlockId("t")
        val m = BlockId("m")
        val article = Article(
            id = "a",
            blocks = mapOf(
                t to TextBlock(t, "abc"),
                m to MediaBlock(m, MediaKind.IMAGE)
            ),
            logicalOrder = listOf(m, t),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(120f, 1f), listOf(t))),
            mediaPlacements = mapOf(m to MediaPlacement(0, 0f, 0f, 80f, 60f))
        )
        val s = EditorSession(article, CaretPosition(0, StreamId("main"), t, 0))
        s.layout(cfg, measurer)
        s.deleteBackward()
        assertTrue("simpleFlow must not delete block media via backspace", s.article.blocks.containsKey(m))
        assertEquals("abc", (s.article.blocks[t] as TextBlock).text)
    }
    private fun detailMessage(s: EditorSession, ok: Boolean): String = "ok=$ok article=${s.article}"
}

