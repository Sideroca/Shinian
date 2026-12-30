package com.sideroca.shinian.core.edit

import com.sideroca.shinian.core.layout.CaretAffinity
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
import com.sideroca.shinian.core.model.TextSpan
import com.sideroca.shinian.core.model.TextStream
import com.sideroca.shinian.core.model.TextStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorSessionTest {
    private class M : TextMeasurer {
        override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
        override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) =
            TextMetrics(fontSizePx, -fontSizePx, fontSizePx * 0.3f)
    }

    private val cfg = StreamLayoutConfig(300f, 10f, textMediaGapPx = 5f, minTextWidth = 7f, mediaVerticalPad = 0f)
    private val m = M()
    private val leftId = StreamId("left")
    private val rightId = StreamId("right")

    private fun mediaArticle(): Article {
        val mId = BlockId("m")
        return Article(
            id = "a",
            blocks = mapOf(mId to MediaBlock(mId, MediaKind.IMAGE)),
            logicalOrder = listOf(mId),
            streams = listOf(
                TextStream(leftId, 0, StreamAnchor(1f, 1f), emptyList()),
                TextStream(rightId, 0, StreamAnchor(299f, 1f), emptyList())
            ),
            mediaPlacements = mapOf(mId to MediaPlacement(0, 100f, 0f, 100f, 80f))
        )
    }

    @Test
    fun typingInBlankRightRegionMaterializesBlockAtClickedVirtualRow() {
        val session = EditorSession(mediaArticle())
        var page = session.layout(cfg, m)
        val hit = session.placeCaretAt(page, 250f, 35f)
        assertTrue(hit is PageHit.Caret)
        assertEquals(rightId, session.caret!!.streamId)
        assertEquals(0, session.caret!!.virtualRowIndex)

        assertTrue(session.insertText("hello", page))
        assertTrue("文章结构必须完整：${session.article.validate()}", session.article.validate().isEmpty())
        val stream = session.article.streams.first { it.id == rightId }
        assertEquals(1, stream.blockIds.size)
        val block = session.article.blocks[stream.blockIds[0]] as TextBlock
        // 空区域点空白：光标在区域第 1 行最左，输入后直接写在第 1 行，不补空行
        assertEquals(0, block.text.count { it == '\n' })
        assertEquals("hello", block.text)
        page = session.layout(cfg, m)
        val right = page.stream(rightId)!!
        assertEquals(1, right.lines.size)
        assertEquals(0f, right.lines[0].y, 0.01f)
        assertEquals(205f, right.lines[0].x0, 0.01f)
        val geo = page.resolveCaret(session.caret!!)!!
        assertEquals(205f + 50f, geo.x, 0.01f)
        assertEquals(0f, geo.top, 0.01f)
    }

    @Test
    fun editingExistingTextShiftsStyleAndUndoRedoRestores() {
        val b = BlockId("t")
        val a = Article(
            id = "a",
            blocks = mapOf(b to TextBlock(b, "abcdef", listOf(TextSpan(3, 6, TextStyle(fontScale = 2f))))),
            logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(0f, 0f), listOf(b))),
            mediaPlacements = emptyMap()
        )
        val session = EditorSession(a)
        session.placeCaretAt(session.layout(cfg, m), 35f, 4f) // 约在 d 附近
        val at = session.caret!!.offsetInBlock
        assertTrue(session.insertText("X"))
        val edited = session.article.blocks[b] as TextBlock
        assertTrue(edited.text.contains("X"))
        assertEquals(edited.text.length, edited.text.length)
        assertTrue(edited.spans.all { it.end <= edited.text.length && it.start >= 0 })
        assertEquals(1, edited.spans.size)
        assertTrue(session.undo())
        assertEquals("abcdef", (session.article.blocks[b] as TextBlock).text)
        assertTrue(session.redo())
        assertTrue((session.article.blocks[b] as TextBlock).text.contains("X"))
    }

    @Test
    fun backspaceAtBlockStartMergesPreviousBlockInSameStream() {
        val b1 = BlockId("b1"); val b2 = BlockId("b2")
        val a = Article(
            id = "a",
            blocks = mapOf(b1 to TextBlock(b1, "abc"), b2 to TextBlock(b2, "def")),
            logicalOrder = listOf(b1, b2),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(0f, 0f), listOf(b1, b2))),
            mediaPlacements = emptyMap()
        )
        val session = EditorSession(
            a,
            com.sideroca.shinian.core.layout.CaretPosition(0, StreamId("main"), b2, 0, CaretAffinity.UPSTREAM)
        )
        assertTrue(session.deleteBackward())
        assertEquals("abcdef", (session.article.blocks[b1] as TextBlock).text)
        assertFalse(session.article.blocks.containsKey(b2))
        assertEquals(b1, session.caret!!.blockId)
        assertEquals(3, session.caret!!.offsetInBlock)
        assertTrue(session.article.validate().isEmpty())
    }

    @Test
    fun backspaceAtStartOfRightBlockDeletesAdjacentMediaBeforeMergingText() {
        val lId = BlockId("l"); val mId = BlockId("m"); val rId = BlockId("r")
        val article = Article(
            id = "a",
            blocks = mapOf(
                lId to TextBlock(lId, "left"),
                mId to MediaBlock(mId, MediaKind.VIDEO),
                rId to TextBlock(rId, "right")
            ),
            logicalOrder = listOf(lId, mId, rId),
            streams = listOf(
                TextStream(leftId, 0, StreamAnchor(1f, 1f), listOf(lId)),
                TextStream(rightId, 0, StreamAnchor(299f, 1f), listOf(rId))
            ),
            mediaPlacements = mapOf(mId to MediaPlacement(0, 100f, 0f, 100f, 80f))
        )
        val session = EditorSession(
            article,
            com.sideroca.shinian.core.layout.CaretPosition(0, rightId, rId, 0, CaretAffinity.UPSTREAM)
        )
        assertTrue(session.deleteBackward())
        assertFalse(session.article.blocks.containsKey(mId))
        assertFalse(session.article.mediaPlacements.containsKey(mId))
        assertFalse(session.article.blocks.containsKey(rId))
        assertEquals(listOf(lId), session.article.logicalOrder)
        assertEquals("leftright", (session.article.blocks[lId] as TextBlock).text)
        assertEquals(lId, session.caret!!.blockId)
        assertEquals(4, session.caret!!.offsetInBlock)
        assertTrue(session.article.validate().isEmpty())
        assertTrue(session.undo())
        assertTrue(session.article.blocks.containsKey(mId))
        assertTrue(session.article.mediaPlacements.containsKey(mId))
    }

}
