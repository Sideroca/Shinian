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

class TextCleanupIndentTest {
    private fun session(text: String): EditorSession {
        val b = BlockId("t0")
        val a = Article(
            id = "a",
            blocks = mapOf(b to TextBlock(b, text)),
            logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(0f, 0f), listOf(b))),
            mediaPlacements = emptyMap()
        )
        return EditorSession(a, CaretPosition(0, StreamId("main"), b, 0))
    }

    @Test
    fun tidySpacesZeroWidthAndHalfSpaces() {
        val s1 = session("hello   world  \nnext")
        assertTrue(s1.applyTextCleanup(TextCleanupMode.TIDY_SPACES))
        assertEquals("hello world\nnext", (s1.article.blocks[BlockId("t0")] as TextBlock).text)

        val s2 = session("a\u200Bb")
        assertTrue(s2.applyTextCleanup(TextCleanupMode.REMOVE_ZERO_WIDTH))
        assertEquals("ab", (s2.article.blocks[BlockId("t0")] as TextBlock).text)

        val s3 = session("a b c")
        assertTrue(s3.applyTextCleanup(TextCleanupMode.REMOVE_HALF_SPACES))
        assertEquals("abc", (s3.article.blocks[BlockId("t0")] as TextBlock).text)
    }

    @Test
    fun indentParagraphsAddsFullWidthSpacesOnlyToNonEmptyUnindentedParagraphs() {
        val s = session("a\n\nb")
        assertTrue(s.indentParagraphs())
        assertEquals("\u3000\u3000a\n\n\u3000\u3000b", (s.article.blocks[BlockId("t0")] as TextBlock).text)
        assertTrue(s.undo())
        assertEquals("a\n\nb", (s.article.blocks[BlockId("t0")] as TextBlock).text)
    }
}
