package com.sideroca.shinian.core.edit

import com.sideroca.shinian.core.layout.ArticleLayout
import com.sideroca.shinian.core.layout.CaretAffinity
import com.sideroca.shinian.core.layout.CaretPosition
import com.sideroca.shinian.core.layout.LayoutMode
import com.sideroca.shinian.core.layout.PageHit
import com.sideroca.shinian.core.layout.StreamLayoutConfig
import com.sideroca.shinian.core.layout.TextMeasurer
import com.sideroca.shinian.core.layout.TextMetrics
import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.LayoutContourMode
import com.sideroca.shinian.core.model.MediaBlock
import com.sideroca.shinian.core.model.MediaKind
import com.sideroca.shinian.core.model.MediaPlacement
import com.sideroca.shinian.core.model.MediaShape
import com.sideroca.shinian.core.model.PageBreakBlock
import com.sideroca.shinian.core.model.StreamAnchor
import com.sideroca.shinian.core.model.StreamId
import com.sideroca.shinian.core.model.TextBlock
import com.sideroca.shinian.core.model.TextStream
import com.sideroca.shinian.core.model.TextStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 分页切分 / 空区域新几何 / 虚拟退格 / 选区端点 / 连续撤销重做 / IME UTF-16 边界。 */
class PaginationAndCaretEdgeTest {
    private class M : TextMeasurer {
        override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
        override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) =
            TextMetrics(10f, -fontSizePx, fontSizePx * 0.3f)
    }

    private val m = M()
    private val cfg = StreamLayoutConfig(
        contentWidth = 100f, baseFontPx = 10f,
        lineSpacingMultiplier = 1f, lineSpacingExtra = 0f,
        textMediaGapPx = 5f, minTextWidth = 7f, mediaVerticalPad = 0f
    )
    private val cfgNew = cfg.copy(contentWidth = 300f, layoutMode = LayoutMode.POLYGON_V2)

    private fun singleTextArticle(text: String): Article {
        val b = BlockId("b")
        return Article(
            id = "a",
            blocks = mapOf(b to TextBlock(b, text)),
            logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(0f, 0f), listOf(b))),
            mediaPlacements = emptyMap()
        )
    }

    @Test
    fun splitOverflowMapsCaretSelectionAnchorAndUndoRestores() {
        val b = BlockId("b")
        val text = "a".repeat(100)
        val s = EditorSession(
            singleTextArticle(text),
            CaretPosition(0, StreamId("main"), b, 45),
            0
        )
        s.setSelection(
            CaretPosition(0, StreamId("main"), b, 25, CaretAffinity.UPSTREAM),
            CaretPosition(0, StreamId("main"), b, 45, CaretAffinity.DOWNSTREAM)
        )
        // 每行 10 个字符、行高 13；pageHeight=27 → 越界行 y=26（起点 offset=20）。
        val newPage = s.splitOverflowToNextPage(27f, cfg, m)
        assertEquals(1, newPage)
        assertEquals(1, s.pageIndex)
        val pageBreak = s.article.blocks.values.any { it is PageBreakBlock }
        assertTrue("应插入分页块", pageBreak)
        val texts = s.article.logicalOrder.mapNotNull { s.article.blocks[it] as? TextBlock }.joinToString("") { it.text }
        assertEquals(text, texts)
        // 切分后 suffix 是新的块 id；光标/选区都应映射到 suffix 且 offset 减 20。
        val suffixId = s.caret!!.blockId
        assertTrue(suffixId != null && suffixId != b)
        assertEquals(25, s.caret!!.offsetInBlock)
        assertEquals(1, s.caret!!.pageIndex)
        assertEquals(1, s.selectionAnchor!!.pageIndex)
        assertEquals(suffixId, s.selectionAnchor!!.blockId)
        assertEquals(25 - 20, s.selectionAnchor!!.offsetInBlock)
        val page1 = s.layout(cfg, m)
        assertNotNull(page1.resolveCaret(s.caret!!))
        assertNotNull(page1.resolveCaret(s.selectionAnchor!!))
        assertTrue(EditInvariants.check(s.article, page1, s.caret, s.selectionAnchor).isEmpty())
        // 撤销恢复原状且新旧页可解析
        assertTrue(s.undo())
        assertEquals(0, s.pageIndex)
        assertEquals(text, (s.article.blocks[b] as TextBlock).text)
        assertEquals(1, s.pageCount())
        val page0 = s.layout(cfg, m)
        assertNotNull(page0.resolveCaret(s.caret!!))
        assertTrue(EditInvariants.check(s.article, page0, s.caret, s.selectionAnchor).isEmpty())
    }

    @Test
    fun splitOverflowAtZeroMovesWholeBlockAndMapsSelection() {
        val b = BlockId("b")
        val s = EditorSession(
            singleTextArticle("a".repeat(30)),
            CaretPosition(0, StreamId("main"), b, 7),
            0
        )
        s.setSelection(
            CaretPosition(0, StreamId("main"), b, 3),
            CaretPosition(0, StreamId("main"), b, 7)
        )
        val newPage = s.splitOverflowToNextPage(2f, cfg, m)
        assertEquals(1, newPage)
        assertEquals(b, s.caret!!.blockId)
        assertEquals(7, s.caret!!.offsetInBlock)
        assertEquals(1, s.selectionAnchor!!.pageIndex)
        val page1 = s.layout(cfg, m)
        assertNotNull(page1.resolveCaret(s.caret!!))
        assertNotNull(page1.resolveCaret(s.selectionAnchor!!))
        assertTrue(EditInvariants.check(s.article, page1, s.caret, s.selectionAnchor).isEmpty())
        // 非法 pageHeight 不产生变化
        val before = s.article
        assertNull(s.splitOverflowToNextPage(1f, cfg, m))
        assertNull(s.splitOverflowToNextPage(-5f, cfg, m))
        assertEquals(before, s.article)
    }

    @Test
    fun splitOverflowInContourModePreservesTextAndResolvableCaret() {
        val mId = BlockId("m"); val b = BlockId("b")
        val text = "b".repeat(180)
        val article = Article(
            id = "a",
            blocks = mapOf(mId to MediaBlock(mId, MediaKind.IMAGE), b to TextBlock(b, text)),
            logicalOrder = listOf(mId, b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(1f, 1f), listOf(b))),
            mediaPlacements = mapOf(
                mId to MediaPlacement(
                    0, 50f, 30f, 100f, 70f,
                    shape = MediaShape.CUSTOM,
                    customPolygonPoints = "0,0;1,0;0.3,1",
                    layoutContour = LayoutContourMode.OCCUPANCY_SHAPE
                )
            )
        )
        val s = EditorSession(article, CaretPosition(0, StreamId("main"), b, 60), 0)
        val firstPage = s.layout(cfgNew, m)
        val lines = firstPage.streams.flatMap { it.lines }.sortedBy { it.y }
        val target = lines.firstOrNull { it.startOffset > 0 && it.startOffset < text.length }
            ?: error("need line after start")
        val pageHeight = target.y - 0.2f
        val newPage = s.splitOverflowToNextPage(pageHeight, cfgNew, m)
        assertNotNull("轮廓模式下应能分页", newPage)
        val allText = s.article.logicalOrder.mapNotNull { s.article.blocks[it] as? TextBlock }.joinToString("") { it.text }
        assertEquals(text, allText)
        val p = s.layout(cfgNew, m)
        assertNotNull(p.resolveCaret(s.caret!!))
        assertTrue(EditInvariants.check(s.article, p, s.caret, s.selectionAnchor).isEmpty())
    }

    @Test
    fun newModeEmptyContourRegionMaterializesStreamOnInput() {
        val l = BlockId("l"); val mId = BlockId("m")
        val article = Article(
            id = "a",
            blocks = mapOf(
                l to TextBlock(l, "left"),
                mId to MediaBlock(mId, MediaKind.IMAGE)
            ),
            logicalOrder = listOf(l, mId),
            streams = listOf(TextStream(StreamId("left"), 0, StreamAnchor(1f, 1f), listOf(l))),
            mediaPlacements = mapOf(
                mId to MediaPlacement(
                    0, 100f, 0f, 100f, 80f,
                    shape = MediaShape.CUSTOM,
                    customPolygonPoints = "0,0;1,0;1,1;0,1",
                    layoutContour = LayoutContourMode.OCCUPANCY_SHAPE
                )
            )
        )
        val s = EditorSession(article)
        val p0 = s.layout(cfgNew, m)
        val right = p0.streams.firstOrNull { it.lines.isEmpty() && it.region.x0 >= 200f }
            ?: error("no empty right contour region")
        val hit = s.placeCaretAt(p0, right.region.x0 + 10f, 20f)
        assertTrue(hit is PageHit.Caret)
        assertNull((hit as PageHit.Caret).position.blockId)
        val geo0 = p0.resolveCaret(hit.position)!!
        assertTrue(geo0.x >= 200f && geo0.x <= right.region.x1 + 0.01f)
        assertTrue(s.insertText("右侧", p0))
        val p1 = s.layout(cfgNew, m)
        assertNotNull(p1.resolveCaret(s.caret!!))
        val rightStream = s.article.streams.firstOrNull { it.id != StreamId("left") }
        assertNotNull("应物化右区新流", rightStream)
        assertTrue(rightStream!!.home!!.x0 >= 200f)
        assertTrue(EditInvariants.check(s.article, p1, s.caret, s.selectionAnchor).isEmpty())
    }

    @Test
    fun virtualBackspaceInContourRightColumnDoesNotJumpToLeftColumnLine() {
        val l = BlockId("l"); val mId = BlockId("m")
        val article = Article(
            id = "a",
            blocks = mapOf(
                l to TextBlock(l, "left"),
                mId to MediaBlock(mId, MediaKind.IMAGE)
            ),
            logicalOrder = listOf(l, mId),
            streams = listOf(TextStream(StreamId("left"), 0, StreamAnchor(1f, 1f), listOf(l))),
            mediaPlacements = mapOf(
                mId to MediaPlacement(
                    0, 100f, 0f, 100f, 80f,
                    shape = MediaShape.CUSTOM,
                    customPolygonPoints = "0,0;1,0;1,1;0,1",
                    layoutContour = LayoutContourMode.OCCUPANCY_SHAPE
                )
            )
        )
        val s = EditorSession(article)
        val p = s.layout(cfgNew, m)
        val rightEmpty = p.streams.firstOrNull { it.lines.isEmpty() && it.region.x0 >= 200f }
            ?: error("no right empty region")
        val hit = s.placeCaretAt(p, rightEmpty.region.x0 + 20f, 5f)
        assertTrue(hit is PageHit.Caret)
        assertNull((hit as PageHit.Caret).position.blockId)
        val beforeLeft = (s.article.blocks[l] as TextBlock).text
        // 右列虚拟光标退格：不能跳到左列文字末尾（x 不重叠），也不删左列字。
        s.deleteBackward()
        assertEquals(beforeLeft, (s.article.blocks[l] as TextBlock).text)
        val after = s.layout(cfgNew, m)
        assertNotNull(after.resolveCaret(s.caret!!))
        assertTrue(EditInvariants.check(s.article, after, s.caret, s.selectionAnchor).isEmpty())
    }

    @Test
    fun setSelectionWithMissingBlockIsRejectedAndCaretSanitized() {
        val b = BlockId("b")
        val s = EditorSession(singleTextArticle("abc"), CaretPosition(0, StreamId("main"), b, 1))
        s.setSelection(
            CaretPosition(0, StreamId("main"), BlockId("ghost"), 0),
            CaretPosition(0, StreamId("stale"), b, 99)
        )
        assertFalse("缺失块端点不应形成选区", s.hasSelection())
        assertNull(s.selectionAnchor)
        assertEquals(b, s.caret!!.blockId)
        assertEquals(StreamId("main"), s.caret!!.streamId)
        assertEquals(3, s.caret!!.offsetInBlock)
    }

    @Test
    fun rapidRepeatedEditUndoRedoMediaDeleteKeepsInvariants() {
        val b0 = BlockId("b0"); val main = StreamId("main")
        val base = Article(
            id = "a",
            blocks = mapOf(b0 to TextBlock(b0, "hello world")),
            logicalOrder = listOf(b0),
            streams = listOf(TextStream(main, 0, StreamAnchor(1f, 1f), listOf(b0))),
            mediaPlacements = emptyMap()
        )
        val s = EditorSession(base, CaretPosition(0, main, b0, 5))
        s.layout(cfgNew, m)
        for (i in 0 until 20) {
            assertTrue(s.insertText("x", null))
            val p1 = s.layout(cfgNew, m)
            assertTrue(EditInvariants.check(s.article, p1, s.caret, s.selectionAnchor).isEmpty())
            assertTrue(s.insertNewline(null))
            assertTrue(s.deleteBackward())
            assertTrue(s.deleteBackward())
            val p2 = s.layout(cfgNew, m)
            assertTrue(EditInvariants.check(s.article, p2, s.caret, s.selectionAnchor).isEmpty())
            assertTrue(s.undo())
            assertTrue(s.undo())
            val p3 = s.layout(cfgNew, m)
            assertTrue(EditInvariants.check(s.article, p3, s.caret, s.selectionAnchor).isEmpty())
            assertTrue(s.redo())
            val p4 = s.layout(cfgNew, m)
            assertTrue(EditInvariants.check(s.article, p4, s.caret, s.selectionAnchor).isEmpty())
        }
        // 媒体插入/删除/撤销重复
        val pl = MediaPlacement(
            0, 60f, 0f, 80f, 40f,
            shape = MediaShape.CUSTOM, customPolygonPoints = "0,0;1,0;0.5,1",
            layoutContour = LayoutContourMode.OCCUPANCY_SHAPE
        )
        for (i in 0 until 5) {
            val id = BlockId("mx$i")
            val media = MediaBlock(id, MediaKind.IMAGE, "/tmp/x.png")
            assertTrue(s.insertMedia(media, pl, 300f, 7f, 5f))
            val p1 = s.layout(cfgNew, m)
            assertTrue(EditInvariants.check(s.article, p1, s.caret, s.selectionAnchor).isEmpty())
            assertTrue(s.deleteMediaBlock(id))
            val p2 = s.layout(cfgNew, m)
            assertTrue(EditInvariants.check(s.article, p2, s.caret, s.selectionAnchor).isEmpty())
            assertTrue(s.undo())
            val p3 = s.layout(cfgNew, m)
            assertTrue(EditInvariants.check(s.article, p3, s.caret, s.selectionAnchor).isEmpty())
        }
    }

    @Test
    fun utf16DeleteForwardHandlesSurrogatePairAndBlockBoundary() {
        val b1 = BlockId("b1"); val b2 = BlockId("b2")
        val text = "a\uD83D\uDE00b"
        val s = EditorSession(
            Article(
                id = "a",
                blocks = mapOf(b1 to TextBlock(b1, text), b2 to TextBlock(b2, "cd")),
                logicalOrder = listOf(b1, b2),
                streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(0f, 0f), listOf(b1, b2))),
                mediaPlacements = emptyMap()
            ),
            CaretPosition(0, StreamId("main"), b1, 1)
        )
        // 向前删 1 个 UTF-16 码元从 emoji 高代理开始：应删整个 emoji，不留半个代理。
        assertTrue(s.deleteForwardUtf16(1))
        assertEquals("ab", (s.article.blocks[b1] as TextBlock).text)
        // 光标移到块尾，再向前删：块尾合并下一块 "cd" → "abcd"。
        s.setSelection(
            CaretPosition(0, StreamId("main"), b1, 2),
            CaretPosition(0, StreamId("main"), b1, 2)
        )
        assertTrue(s.deleteForward(1))
        assertEquals("abcd", (s.article.blocks[b1] as TextBlock).text)
        assertFalse(s.article.blocks.containsKey(b2))
        val page = s.layout(cfg, m)
        assertNotNull(page.resolveCaret(s.caret!!))
    }
}
