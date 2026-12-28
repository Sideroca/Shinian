package com.sideroca.shinian.core.layout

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

class AutoFallbackTest {
    private class M : TextMeasurer {
        override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
        override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) = TextMetrics(10f, -10f, 3f)
    }

    @Test
    fun leftStreamOverflowAutomaticallyFallsToBelowStreamWithoutExplicitMap() {
        val l = BlockId("l"); val m = BlockId("m")
        val article = Article(
            id = "a",
            blocks = mapOf(
                l to TextBlock(l, "a".repeat(70)),
                m to MediaBlock(m, MediaKind.IMAGE)
            ),
            logicalOrder = listOf(l, m),
            streams = listOf(
                TextStream(StreamId("left"), 0, StreamAnchor(1f, 1f), listOf(l)),
                TextStream(StreamId("below"), 0, StreamAnchor(1f, 100f), emptyList())
            ),
            mediaPlacements = mapOf(m to MediaPlacement(0, 100f, 0f, 100f, 80f))
        )
        val cfg = StreamLayoutConfig(300f, 10f, textMediaGapPx = 5f, minTextWidth = 7f, mediaVerticalPad = 0f)
        val page = ArticleLayout.layout(article, 0, cfg, M())
        val left = page.stream(StreamId("left"))!!
        val below = page.stream(StreamId("below"))!!
        assertTrue(left.lines.last().softOverflow)
        assertEquals(1, below.lines.size)
        assertEquals(91f, below.lines[0].y, 0.01f)
        assertTrue(page.issues.none { it.contains("没有回退流") })
    }
}
