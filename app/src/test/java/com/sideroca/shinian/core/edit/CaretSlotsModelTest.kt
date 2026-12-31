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
import com.sideroca.shinian.core.model.MediaBlock
import com.sideroca.shinian.core.model.MediaKind
import com.sideroca.shinian.core.model.MediaPlacement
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

/**
 * 阶段 3 / 旧 bug #1/#15/#22：完整光标槽模型、软换行边界、块合并、
 * 选区端点、媒体删除后光标稳定、可解析/不变量。
 */
class CaretSlotsModelTest {
    private class M : TextMeasurer {
        override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
        override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) =
            TextMetrics(10f, -10f, 3f)
    }

    private val cfgLegacy = StreamLayoutConfig(
        contentWidth = 30f, baseFontPx = 10f, lineSpacingMultiplier = 1f, lineSpacingExtra = 0f,
        textMediaGapPx = 5f, minTextWidth = 7f, mediaVerticalPad = 0f
    )
    private val cfgNew = cfgLegacy.copy(layoutMode = LayoutMode.POLYGON_V2)
    private val cfgWide = cfgNew.copy(contentWidth = 300f)
    private val m = M()

    private fun singleBlockArticle(text: String): Article {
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
    fun softWrapBoundaryHasTwoSlotsAndRowHintPicksTheRightOne() {
        for (cfg in listOf(cfgLegacy, cfgNew)) {
            val a = singleBlockArticle("abcdef")
            val page = ArticleLayout.layout(a, 0, cfg, m)
            val lines = page.stream(StreamId("main"))!!.lines
            assertEquals(2, lines.size)
            val slots = page.caretSlots(StreamId("main"), BlockId("b"), 3)
            assertEquals(2, slots.size)
            assertEquals(listOf(0, 1), slots.map { it.rowIndex })
            assertEquals(listOf(30f, 0f), slots.map { it.x })
            assertEquals(30f, slots[0].x, 0.01f)
            // rowHint 明确区分软换行两端；没有行提示按 affinity 前后选。
            val atEnd = page.resolveCaret(CaretPosition(0, StreamId("main"), BlockId("b"), 3, CaretAffinity.DOWNSTREAM, rowHint = 0))!!
            assertEquals(30f, atEnd.x, 0.01f)
            assertEquals(0, atEnd.rowIndex)
            val atStart = page.resolveCaret(CaretPosition(0, StreamId("main"), BlockId("b"), 3, CaretAffinity.UPSTREAM, rowHint = 1))!!
            assertEquals(0f, atStart.x, 0.01f)
            assertEquals(1, atStart.rowIndex)
            val upDefault = page.resolveCaret(CaretPosition(0, StreamId("main"), BlockId("b"), 3, CaretAffinity.UPSTREAM))!!
            assertEquals(0, upDefault.rowIndex)
            val downDefault = page.resolveCaret(CaretPosition(0, StreamId("main"), BlockId("b"), 3, CaretAffinity.DOWNSTREAM))!!
            assertEquals(1, downDefault.rowIndex)

            // 行末最右字符后仍可点；两行各自命中同一 offset 的不同 rowHint。
            val endHit = page.hitTest(29f, 5f) as PageHit.Caret
            assertEquals(3, endHit.position.offsetInBlock)
            assertEquals(0, endHit.position.rowHint)
            val startHit = page.hitTest(1f, 15f) as PageHit.Caret
            assertEquals(3, startHit.position.offsetInBlock)
            assertEquals(1, startHit.position.rowHint)
        }
    }

    @Test
    fun insertingTextThatEndsAtSoftWrapBoundaryKeepsCaretOnPreviousVisualLine() {
        val a = singleBlockArticle("abcd")
        val s = EditorSession(
            a,
            CaretPosition(0, StreamId("main"), BlockId("b"), 1, CaretAffinity.DOWNSTREAM, rowHint = -1)
        )
        s.layout(cfgNew, m)
        assertTrue(s.insertText("xy"))
        assertEquals("axybcd", (s.article.blocks[BlockId("b")] as TextBlock).text)
        assertEquals(3, s.caret!!.offsetInBlock)
        val page = s.layout(cfgNew, m)
        val geo = page.resolveCaret(s.caret!!)!!
        assertEquals("刚好填满一行时光标应留在本行末，而不是跳到下一行行首", 0, geo.rowIndex)
        assertEquals(30f, geo.x, 0.01f)
    }

    @Test
    fun selectionEndpointsNormalizeAndResolveAcrossSoftWrap() {
        val a = singleBlockArticle("abcdef")
        val s = EditorSession(a)
        val page = s.layout(cfgNew, m)
        // 过期 streamId + 越界 offset 应被纠正；软换行两端各带 rowHint。
        s.setSelection(
            CaretPosition(0, StreamId("stale-stream"), BlockId("b"), 99, CaretAffinity.UPSTREAM, rowHint = 0),
            CaretPosition(0, StreamId("stale-stream"), BlockId("b"), 1, CaretAffinity.DOWNSTREAM, rowHint = 0)
        )
        assertEquals("bcdef", s.selectedTextForCopy())
        assertTrue(s.hasSelection())
        assertEquals(StreamId("main"), s.caret!!.streamId)
        assertEquals(1, s.caret!!.offsetInBlock)
        assertEquals(6, s.selectionAnchor!!.offsetInBlock)
        val curPage = s.layout(cfgNew, m)
        val handles = SelectionHandles.resolve(s.article, curPage, s.selectionAnchor, s.caret)
        assertNotNull(handles)
        assertNotNull(handles!!.first)
        assertNotNull(handles.second)
        val errors = EditInvariants.check(s.article, curPage, s.caret, s.selectionAnchor)
        assertTrue(errors.toString(), errors.isEmpty())
    }

    @Test
    fun blockMergeKeepsCaretResolvableAtBoundary() {
        val b1 = BlockId("b1"); val b2 = BlockId("b2")
        val a = Article(
            id = "a",
            blocks = mapOf(b1 to TextBlock(b1, "abc"), b2 to TextBlock(b2, "def")),
            logicalOrder = listOf(b1, b2),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(0f, 0f), listOf(b1, b2))),
            mediaPlacements = emptyMap()
        )
        val s = EditorSession(a, CaretPosition(0, StreamId("main"), b2, 0, CaretAffinity.UPSTREAM))
        val before = s.layout(cfgNew, m)
        assertNotNull(before.resolveCaret(s.caret!!))
        assertTrue(s.deleteBackward())
        assertEquals("abcdef", (s.article.blocks[b1] as TextBlock).text)
        assertFalse(s.article.blocks.containsKey(b2))
        assertEquals(b1, s.caret!!.blockId)
        assertEquals(3, s.caret!!.offsetInBlock)
        val after = s.layout(cfgNew, m)
        val geo = after.resolveCaret(s.caret!!)
        assertNotNull(geo)
        assertTrue(geo!!.x >= 0f && geo.x <= 30.01f)
        assertTrue(EditInvariants.check(s.article, after, s.caret, s.selectionAnchor).isEmpty())
        // 继续输入后光标仍可解析（不会停在旧块/旧流）。
        assertTrue(s.insertText("X"))
        val page2 = s.layout(cfgNew, m)
        assertNotNull(page2.resolveCaret(s.caret!!))
        assertEquals("abcXdef", (s.article.blocks[b1] as TextBlock).text)
    }

    @Test
    fun deleteForwardBlockMergeKeepsOwnerStreamAndResolvableCaret() {
        val b1 = BlockId("b1"); val b2 = BlockId("b2")
        val a = Article(
            id = "a",
            blocks = mapOf(b1 to TextBlock(b1, "abc"), b2 to TextBlock(b2, "def")),
            logicalOrder = listOf(b1, b2),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(0f, 0f), listOf(b1, b2))),
            mediaPlacements = emptyMap()
        )
        val s = EditorSession(a, CaretPosition(0, StreamId("main"), b1, 3))
        s.layout(cfgNew, m)
        assertTrue(s.deleteForward())
        assertEquals("abcdef", (s.article.blocks[b1] as TextBlock).text)
        assertEquals(StreamId("main"), s.caret!!.streamId)
        assertEquals(b1, s.caret!!.blockId)
        assertEquals(3, s.caret!!.offsetInBlock)
        val page = s.layout(cfgNew, m)
        assertNotNull(page.resolveCaret(s.caret!!))
        assertTrue(EditInvariants.check(s.article, page, s.caret, s.selectionAnchor).isEmpty())
    }

    @Test
    fun deletingMediaMapsCaretAndSelectionEndpointsWithoutStaleState() {
        val b0 = BlockId("b0"); val main = StreamId("main")
        val a = Article(
            id = "a",
            blocks = mapOf(b0 to TextBlock(b0, "hello world")),
            logicalOrder = listOf(b0),
            streams = listOf(TextStream(main, 0, StreamAnchor(1f, 1f), listOf(b0))),
            mediaPlacements = emptyMap()
        )
        val s = EditorSession(a, CaretPosition(0, main, b0, 5))
        s.layout(cfgWide, m)
        val media = MediaBlock(BlockId("m"), MediaKind.VIDEO, "/tmp/a.mp4")
        assertTrue(s.insertMedia(media, MediaPlacement(0, 60f, 0f, 80f, 20f), 30f, 7f, 5f))
        val pageInserted = s.layout(cfgWide, m)
        assertNotNull(pageInserted.resolveCaret(s.caret!!))
        val suffixId = s.caret!!.blockId!!
        // 选区两端：prefix 内 + suffix 内，删媒体后都应映射到合并后的 b0 并可解析。
        s.setSelection(
            CaretPosition(0, s.caret!!.streamId, b0, 2),
            CaretPosition(0, s.caret!!.streamId, suffixId, 2)
        )
        assertTrue(s.hasSelection())
        assertTrue(s.article.mediaPlacements.containsKey(BlockId("m")))
        assertTrue(s.deleteMediaBlock(BlockId("m")))
        assertFalse(s.article.mediaPlacements.containsKey(BlockId("m")))
        assertEquals("hello world", (s.article.blocks[b0] as TextBlock).text)
        val pageAfter = s.layout(cfgWide, m)
        assertNotNull(pageAfter.resolveCaret(s.caret!!))
        assertNotNull(pageAfter.resolveCaret(s.selectionAnchor!!))
        assertEquals(b0, s.caret!!.blockId)
        assertEquals(b0, s.selectionAnchor!!.blockId)
        assertTrue(EditInvariants.check(s.article, pageAfter, s.caret, s.selectionAnchor).isEmpty())
        // 清掉选区后再退格：只删一个字，不双删/不炸。
        s.clearSelection()
        assertTrue(s.deleteBackward())
        assertEquals("hello world".length - 1, (s.article.blocks[b0] as TextBlock).text.length)
    }

    @Test
    fun virtualCaretAfterMediaDeletionResolvesAndInvariantsPass() {
        val t = BlockId("t"); val mid = BlockId("m"); val main = StreamId("main")
        val a = Article(
            id = "a",
            blocks = mapOf(t to TextBlock(t, "hi"), mid to MediaBlock(mid, MediaKind.IMAGE)),
            logicalOrder = listOf(t, mid),
            streams = listOf(TextStream(main, 0, StreamAnchor(1f, 1f), listOf(t))),
            mediaPlacements = mapOf(mid to MediaPlacement(0, 100f, 0f, 100f, 80f))
        )
        val s = EditorSession(a)
        val page = s.layout(cfgWide, m)
        val rightEmpty = page.streams.firstOrNull { st -> st.lines.isEmpty() && st.region.x0 >= 200f }
            ?: error("no right empty region")
        val hit = s.placeCaretAt(page, rightEmpty.region.x0 + 10f, 20f)
        assertTrue(hit is PageHit.Caret && hit.position.blockId == null)
        assertTrue(s.deleteBackward()) // 删除紧邻媒体
        assertFalse(s.article.mediaPlacements.containsKey(mid))
        val after = s.layout(cfgWide, m)
        val geo = after.resolveCaret(s.caret!!)
        assertNotNull(geo)
        assertTrue(EditInvariants.check(s.article, after, s.caret, s.selectionAnchor).isEmpty())
    }
}
