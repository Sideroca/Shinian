package com.sideroca.shinian.core.edit

import com.sideroca.shinian.core.layout.CaretPosition
import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.StreamAnchor
import com.sideroca.shinian.core.model.StreamId
import com.sideroca.shinian.core.model.TextBlock
import com.sideroca.shinian.core.model.TextStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 括号/引号自动配对：补右半边+光标居中、越过已有右半边、空对退格整对删。 */
class AutoPairTest {
    private fun article(text: String): Article {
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
    fun openingBracketInsertsPairAndKeepsCaretInMiddle() {
        val s = EditorSession(article("ab"), CaretPosition(0, StreamId("main"), BlockId("b"), 1))
        assertTrue(s.insertAutoPairedText("（"))
        val block = s.article.blocks[BlockId("b")] as TextBlock
        assertEquals("a（）b", block.text)
        assertEquals(2, s.caret!!.offsetInBlock)
    }

    @Test
    fun typingClosingHalfWhenNextCharIsSameSkipsOver() {
        val s = EditorSession(article("（）"), CaretPosition(0, StreamId("main"), BlockId("b"), 1))
        assertTrue(s.insertAutoPairedText("）"))
        assertEquals("（）", (s.article.blocks[BlockId("b")] as TextBlock).text)
        assertEquals(2, s.caret!!.offsetInBlock)
    }

    @Test
    fun backspaceBetweenEmptyPairDeletesBoth() {
        val s = EditorSession(article("a《》b"), CaretPosition(0, StreamId("main"), BlockId("b"), 2))
        assertTrue(s.deleteBackward())
        val block = s.article.blocks[BlockId("b")] as TextBlock
        assertEquals("ab", block.text)
        assertEquals(1, s.caret!!.offsetInBlock)
    }

    @Test
    fun commonPairsCovered() {
        for (open in listOf('（', '(', '《', '「', '“', '【', '｛', '[')) {
            assertTrue("应能配对 $open", AutoPairRules.closingFor(open) != null)
        }
        assertTrue(AutoPairRules.isPair('《', '》'))
        assertTrue(AutoPairRules.isPair('“', '”'))
    }

    @Test
    fun completePairFromImeIsNotDoubledAndCaretCenters() {
        for (pair in listOf("（）", "()", "“”", "《》", "「」", "【】")) {
            val s = EditorSession(article("ab"), CaretPosition(0, StreamId("main"), BlockId("b"), 1))
            assertTrue("应能提交 $pair", s.insertAutoPairedText(pair))
            val block = s.article.blocks[BlockId("b")] as TextBlock
            assertEquals("a${pair}b", block.text)
            assertEquals("${pair} 光标应在中间", 2, s.caret!!.offsetInBlock)
        }
    }

    @Test
    fun imeNewCursorPositionUsesAndroidStartAndEndSemantics() {
        // 普通文本：1=紧跟提交文本之后。
        val s1 = EditorSession(article("ab"), CaretPosition(0, StreamId("main"), BlockId("b"), 1))
        assertTrue(s1.insertAutoPairedText("xy", newCursorPosition = 1))
        assertEquals("axyb", (s1.article.blocks[BlockId("b")] as TextBlock).text)
        assertEquals(3, s1.caret!!.offsetInBlock)

        // <=0 相对提交文本开头：0=提交文本开头（插入点），-1=插入点前一个字符。
        val s2 = EditorSession(article("ab"), CaretPosition(0, StreamId("main"), BlockId("b"), 1))
        assertTrue(s2.insertAutoPairedText("xy", newCursorPosition = 0))
        assertEquals("axyb", (s2.article.blocks[BlockId("b")] as TextBlock).text)
        assertEquals(1, s2.caret!!.offsetInBlock)

        val s3 = EditorSession(article("ab"), CaretPosition(0, StreamId("main"), BlockId("b"), 1))
        assertTrue(s3.insertAutoPairedText("xy", newCursorPosition = -1))
        assertEquals("axyb", (s3.article.blocks[BlockId("b")] as TextBlock).text)
        assertEquals(0, s3.caret!!.offsetInBlock)
    }

    @Test
    fun openingBracketReplacesSelectionWithPairAndCenters() {
        val s = EditorSession(article("abcd"))
        s.setSelection(
            CaretPosition(0, StreamId("main"), BlockId("b"), 1),
            CaretPosition(0, StreamId("main"), BlockId("b"), 3)
        )
        assertTrue(s.insertAutoPairedText("（"))
        val block = s.article.blocks[BlockId("b")] as TextBlock
        assertEquals("a（）d", block.text)
        assertEquals(2, s.caret!!.offsetInBlock)
    }

    @Test
    fun completePairReplacingSelectionCenters() {
        val s = EditorSession(article("abcd"))
        s.setSelection(
            CaretPosition(0, StreamId("main"), BlockId("b"), 0),
            CaretPosition(0, StreamId("main"), BlockId("b"), 4)
        )
        assertTrue(s.insertAutoPairedText("（）"))
        val block = s.article.blocks[BlockId("b")] as TextBlock
        assertEquals("（）", block.text)
        assertEquals(1, s.caret!!.offsetInBlock)
    }

    private class M : com.sideroca.shinian.core.layout.TextMeasurer {
        override fun base(fontSizePx: Float) = com.sideroca.shinian.core.layout.TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
        override fun measure(codePoint: Int, fontSizePx: Float, style: com.sideroca.shinian.core.model.TextStyle) =
            com.sideroca.shinian.core.layout.TextMetrics(10f, -10f, 3f)
    }

    @Test
    fun openingBracketOnVirtualCaretMaterializesPairAndCenters() {
        val b = BlockId("b")
        val article = Article(
            id = "a",
            blocks = mapOf(b to TextBlock(b, "ab")),
            logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(0f, 0f), listOf(b))),
            mediaPlacements = emptyMap()
        )
        val sid = StreamId("main")
        val s = EditorSession(
            article,
            CaretPosition(0, sid, null, 0, virtualY = 0f, virtualRowIndex = 0)
        )
        val page = s.layout(
            com.sideroca.shinian.core.layout.StreamLayoutConfig(300f, 10f, textMediaGapPx = 5f, minTextWidth = 7f, mediaVerticalPad = 0f),
            M()
        )
        assertTrue(s.insertAutoPairedText("（", page))
        assertEquals(1, s.caret!!.offsetInBlock)
        val created = s.article.blocks.values.filterIsInstance<TextBlock>().firstOrNull { it.text == "（）" }
        assertTrue("虚拟光标应物化出新块并放入一对括号", created != null)
        assertEquals(created!!.id, s.caret!!.blockId)
    }
}
