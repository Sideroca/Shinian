package com.sideroca.shinian.core.layout

import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.StreamAnchor
import com.sideroca.shinian.core.model.StreamId
import com.sideroca.shinian.core.model.TextBlock
import com.sideroca.shinian.core.model.TextSpan
import com.sideroca.shinian.core.model.TextStream
import com.sideroca.shinian.core.model.TextStyle
import org.junit.Assert.assertEquals
import org.junit.Test

class ParagraphGapTest {
    private class M : TextMeasurer {
        override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
        override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) = TextMetrics(10f, -10f, 3f)
    }

    @Test
    fun paragraphGapExtendsOnlyLastLineOfParagraph() {
        val b = BlockId("t")
        val article = Article(
            id = "a",
            blocks = mapOf(
                b to TextBlock(
                    b, "aaaa\nbbbb",
                    spans = listOf(TextSpan(0, 4, TextStyle(paragraphGapPx = 10f)))
                )
            ),
            logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("s"), 0, StreamAnchor(0f, 0f), listOf(b))),
            mediaPlacements = emptyMap()
        )
        val page = ArticleLayout.layout(article, 0, StreamLayoutConfig(300f, 10f), M())
        val lines = page.stream(StreamId("s"))!!.lines
        assertEquals(2, lines.size)
        // 基准行高 13；段距 10 → 第一段最后一行 23，第二段 13。
        assertEquals(23f, lines[0].height, 0.01f)
        assertEquals(13f, lines[1].height, 0.01f)
        assertEquals(23f, lines[1].y, 0.01f)
    }
}
