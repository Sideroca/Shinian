package com.sideroca.shinian.core.layout

import com.sideroca.shinian.core.edit.EditorSession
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OverflowCaretTest {
    private class M : TextMeasurer {
        override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
        override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) = TextMetrics(10f, -10f, 3f)
    }

    @Test
    fun caretInOverflowFragmentResolvesToFallbackStreamLine() {
        val l = BlockId("l"); val m = BlockId("m")
        val article = Article(
            id = "a",
            blocks = mapOf(l to TextBlock(l, "a".repeat(70)), m to MediaBlock(m, MediaKind.IMAGE)),
            logicalOrder = listOf(l, m),
            streams = listOf(
                TextStream(StreamId("left"), 0, StreamAnchor(1f, 1f), listOf(l)),
                TextStream(StreamId("below"), 0, StreamAnchor(1f, 100f), emptyList())
            ),
            mediaPlacements = mapOf(m to MediaPlacement(0, 100f, 0f, 100f, 80f))
        )
        val cfg = StreamLayoutConfig(300f, 10f, textMediaGapPx = 5f, minTextWidth = 7f, mediaVerticalPad = 0f)
        val page = ArticleLayout.layout(article, 0, cfg, M())
        // 光标位置仍属于左流（逻辑/编辑归属），但第 68 个字符已被排到下方回退流
        val pos = CaretPosition(0, StreamId("left"), l, 68)
        val geo = page.resolveCaret(pos)
        assertNotNull(geo)
        assertEquals(StreamId("below"), geo!!.streamId)
        assertEquals(91f, geo.top, 0.01f)
        // hitTest 在下方流那一行要能命中同一个块的对应位置
        val hit = page.hitTest(25f, 95f)
        assertTrue(hit is PageHit.Caret)
        val hp = (hit as PageHit.Caret).position
        assertEquals(StreamId("below"), hp.streamId)
        assertEquals(l, hp.blockId)
        // 在回退流里继续输入后，块仍归属原左流，退格合并逻辑不能因 streamId 不同而坏
        val session = EditorSession(article, CaretPosition(0, StreamId("below"), l, 68))
        assertTrue(session.insertText("Z"))
        val stream = session.article.streams.first { it.id == StreamId("left") }
        assertTrue(l in stream.blockIds)
        assertEquals(71, (session.article.blocks[l] as TextBlock).text.length)
    }
}
