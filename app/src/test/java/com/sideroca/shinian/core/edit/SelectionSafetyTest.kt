package com.sideroca.shinian.core.edit

import com.sideroca.shinian.core.layout.CaretAffinity
import com.sideroca.shinian.core.layout.CaretPosition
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
import org.junit.Assert.assertTrue
import org.junit.Test

/** 第二刀：选区不跨流误删；虚拟光标退格不跳去删远处的字。 */
class SelectionSafetyTest {

    private class M : TextMeasurer {
        override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
        override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) =
            TextMetrics(10f, -10f, 3f)
    }

    private val cfg = StreamLayoutConfig(
        contentWidth = 300f, baseFontPx = 10f, lineSpacingMultiplier = 1f, lineSpacingExtra = 0f,
        textMediaGapPx = 5f, minTextWidth = 7f, mediaVerticalPad = 0f
    )

    @Test
    fun sameStreamSelectionIgnoresOtherStreamBlocksInterleavedInLogicalOrder() {
        val a1 = BlockId("a1"); val a2 = BlockId("a2"); val b = BlockId("b")
        val streamA = StreamId("A"); val streamB = StreamId("B")
        val article = Article(
            id = "a",
            blocks = mapOf(
                a1 to TextBlock(a1, "abc"),
                a2 to TextBlock(a2, "def"),
                b to TextBlock(b, "XYZ")
            ),
            logicalOrder = listOf(a1, b, a2), // 别的流的块夹在中间
            streams = listOf(
                TextStream(streamA, 0, StreamAnchor(1f, 1f), listOf(a1, a2)),
                TextStream(streamB, 0, StreamAnchor(1f, 1f), listOf(b))
            ),
            mediaPlacements = emptyMap()
        )
        val anchor = CaretPosition(0, streamA, a1, 1, CaretAffinity.UPSTREAM)
        val focus = CaretPosition(0, streamA, a2, 2, CaretAffinity.DOWNSTREAM)
        val ranges = SelectionMath.textRanges(article, anchor, focus)
        assertEquals(listOf(a1, a2), ranges.map { it.blockId })
        assertTrue(SelectionMath.mediaIds(article, anchor, focus).isEmpty())

        val s = EditorSession(article, focus)
        s.setSelection(anchor, focus)
        assertEquals("bcde", s.selectedTextForCopy())
        assertTrue(s.deleteSelection())
        assertTrue("别的流的块不能被一起删掉", s.article.blocks.containsKey(b))
        assertEquals("XYZ", (s.article.blocks[b] as TextBlock).text)
        val remaining = s.article.logicalOrder.mapNotNull { s.article.blocks[it] as? TextBlock }
            .joinToString("") { it.text }
        assertEquals("afXYZ", remaining)
    }

    @Test
    fun sameStreamSelectionDoesNotDeleteMediaInterleavedInLogicalOrder() {
        val a1 = BlockId("a1"); val a2 = BlockId("a2"); val m = BlockId("m")
        val streamA = StreamId("A")
        val article = Article(
            id = "a",
            blocks = mapOf(
                a1 to TextBlock(a1, "abc"),
                a2 to TextBlock(a2, "def"),
                m to MediaBlock(m, MediaKind.IMAGE)
            ),
            logicalOrder = listOf(a1, m, a2),
            streams = listOf(TextStream(streamA, 0, StreamAnchor(1f, 1f), listOf(a1, a2))),
            mediaPlacements = mapOf(m to MediaPlacement(0, 100f, 0f, 80f, 50f))
        )
        val anchor = CaretPosition(0, streamA, a1, 0, CaretAffinity.UPSTREAM)
        val focus = CaretPosition(0, streamA, a2, 3, CaretAffinity.DOWNSTREAM)
        assertTrue(SelectionMath.mediaIds(article, anchor, focus).isEmpty())

        val s = EditorSession(article, focus)
        s.setSelection(anchor, focus)
        assertTrue(s.deleteSelection())
        assertTrue("同一流内的选区不应带走媒体", s.article.blocks.containsKey(m))
        assertTrue(s.article.mediaPlacements.containsKey(m))
        assertEquals(0, (s.article.blocks[a1] as TextBlock).text.length)
    }

    @Test
    fun virtualCaretBackspaceMovesToLineAboveInsteadOfDeletingLastBlock() {
        val b = BlockId("b"); val other = BlockId("other")
        val sid = StreamId("main")
        val article = Article(
            id = "a",
            blocks = mapOf(b to TextBlock(b, "hello"), other to TextBlock(other, "REMOTE")),
            logicalOrder = listOf(b, other),
            streams = listOf(TextStream(sid, 0, StreamAnchor(1f, 1f), listOf(b, other))),
            mediaPlacements = emptyMap()
        )
        val s = EditorSession(
            article,
            CaretPosition(0, sid, null, 0, virtualY = 40f, virtualRowIndex = 3)
        )
        s.layout(cfg, M())
        assertTrue(s.deleteBackward())
        // 只把光标移到上面最近一行的末尾；一个字都没删
        assertEquals("hello", (s.article.blocks[b] as TextBlock).text)
        assertEquals("REMOTE", (s.article.blocks[other] as TextBlock).text)
        assertEquals(other, s.caret!!.blockId)
        assertEquals(6, s.caret!!.offsetInBlock)
        assertFalse(s.caret!!.isVirtual)
    }

    @Test
    fun virtualCaretBackspaceOnEmptyPageMovesVirtualRowUpWithoutDeleting() {
        val b = BlockId("b")
        val sid = StreamId("main")
        val article = Article(
            id = "a",
            blocks = mapOf(b to TextBlock(b, "")),
            logicalOrder = listOf(b),
            streams = listOf(TextStream(sid, 0, StreamAnchor(1f, 1f), listOf(b))),
            mediaPlacements = emptyMap()
        )
        val s = EditorSession(
            article,
            CaretPosition(0, sid, null, 0, virtualY = 40f, virtualRowIndex = 3)
        )
        val page = s.layout(cfg, M())
        assertTrue(s.deleteBackward())
        assertTrue(s.caret!!.isVirtual)
        assertEquals((40f - page.baseLineHeight).coerceAtLeast(0f), s.caret!!.virtualY!!, 0.01f)
        assertEquals(2, s.caret!!.virtualRowIndex)
        assertEquals("", (s.article.blocks[b] as TextBlock).text)
    }
}
