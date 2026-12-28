package com.sideroca.shinian.core.edit

import com.sideroca.shinian.core.layout.ArticleLayout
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
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaInsertTest {
    private class M : TextMeasurer {
        override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
        override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) =
            TextMetrics(10f, -10f, 3f)
    }

    @Test
    fun insertImageAtCaretSplitsTextIntoLeftAndRightStreams() {
        val b = BlockId("t0")
        val article = Article(
            id = "a",
            blocks = mapOf(b to TextBlock(b, "abcdef")),
            logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(1f, 1f), listOf(b))),
            mediaPlacements = emptyMap()
        )
        val s = EditorSession(
            article,
            CaretPosition(0, StreamId("main"), b, 3)
        )
        val media = MediaBlock(BlockId("m1"), MediaKind.IMAGE, "/tmp/a.png")
        val pl = MediaPlacement(0, 100f, 0f, 100f, 80f)
        assertTrue(s.insertMedia(media, pl, contentWidth = 300f, minTextWidth = 7f, mediaGap = 5f))
        assertTrue(s.article.validate().toString(), s.article.validate().isEmpty())
        val prefix = s.article.blocks[b] as TextBlock
        assertEquals("abc", prefix.text)
        val suffixId = s.article.logicalOrder.last()
        assertEquals("def", (s.article.blocks[suffixId] as TextBlock).text)
        assertEquals(listOf(b, BlockId("m1"), suffixId), s.article.logicalOrder)
        assertEquals(2, s.article.streams.size)
        assertTrue(s.article.streams[1].anchor.x > 200f)
        assertEquals(0, s.caret!!.offsetInBlock)
        assertEquals(suffixId, s.caret!!.blockId)

        val cfg = StreamLayoutConfig(300f, 10f, textMediaGapPx = 5f, minTextWidth = 7f, mediaVerticalPad = 0f)
        val page = ArticleLayout.layout(s.article, 0, cfg, M())
        val left = page.stream(StreamId("main"))!!
        val right = page.stream(s.article.streams[1].id)!!
        assertEquals(1, left.lines.size)
        assertEquals(205f, right.lines[0].x0, 0.01f)
        assertEquals(0f, right.lines[0].y, 0.01f)
    }
}
