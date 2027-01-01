package com.sideroca.shinian.editor

import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.StreamAnchor
import com.sideroca.shinian.core.model.StreamId
import com.sideroca.shinian.core.model.TextBlock
import com.sideroca.shinian.core.model.TextStream
import org.junit.Assert.assertEquals
import org.junit.Test

class NoteWordCountTest {
    @Test
    fun countsPerPageAndTotalExcludingWhitespaceWithEmojiAsOne() {
        val b0 = BlockId("b0"); val b1 = BlockId("b1"); val b2 = BlockId("b2")
        val article = Article(
            id = "a",
            blocks = mapOf(
                b0 to TextBlock(b0, "你好 世界\n"),
                b1 to TextBlock(b1, "abc\uD83D\uDE00"),
                b2 to TextBlock(b2, "第三页")
            ),
            logicalOrder = listOf(b0, b1, b2),
            streams = listOf(
                TextStream(StreamId("s0"), 0, StreamAnchor(1f, 1f), listOf(b0)),
                TextStream(StreamId("s1"), 1, StreamAnchor(1f, 1f), listOf(b1)),
                TextStream(StreamId("s2"), 2, StreamAnchor(1f, 1f), listOf(b2))
            ),
            mediaPlacements = emptyMap()
        )
        assertEquals(4, NoteWordCount.countText("你好 世界\n"))
        assertEquals(4, NoteWordCount.countText("abc\uD83D\uDE00"))
        assertEquals(4 to 11, NoteWordCount.counts(article, 0))
        assertEquals(4 to 11, NoteWordCount.counts(article, 1))
        assertEquals(3 to 11, NoteWordCount.counts(article, 2))
    }
}
