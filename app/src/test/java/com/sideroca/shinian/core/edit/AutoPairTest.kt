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
}
