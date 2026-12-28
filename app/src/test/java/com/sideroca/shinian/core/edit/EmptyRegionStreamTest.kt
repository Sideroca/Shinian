package com.sideroca.shinian.core.edit

import com.sideroca.shinian.core.layout.ArticleLayout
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
import com.sideroca.shinian.core.model.TextStream
import com.sideroca.shinian.core.model.TextStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EmptyRegionStreamTest {
    private class M : TextMeasurer {
        override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
        override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) = TextMetrics(10f, -10f, 3f)
    }

    @Test
    fun clickingBlankRightRegionWithoutAnyStreamCreatesRightStreamOnFirstInput() {
        val l = BlockId("l"); val m = BlockId("m")
        // 注意：只有 left 一条流，没有任何 right 流（正是旧问题场景）
        val article = Article(
            id = "a",
            blocks = mapOf(
                l to TextBlock(l, "left"),
                m to MediaBlock(m, MediaKind.IMAGE)
            ),
            logicalOrder = listOf(l, m),
            streams = listOf(TextStream(StreamId("left"), 0, StreamAnchor(1f, 1f), listOf(l))),
            mediaPlacements = mapOf(m to MediaPlacement(0, 100f, 0f, 100f, 80f))
        )
        val cfg = StreamLayoutConfig(300f, 10f, textMediaGapPx = 5f, minTextWidth = 7f, mediaVerticalPad = 0f)
        val session = EditorSession(article)
        val page0 = session.layout(cfg, M())
        val hit = session.placeCaretAt(page0, 250f, 35f)
        assertTrue(hit is PageHit.Caret)
        val pos = (hit as PageHit.Caret).position
        assertEquals(null, pos.blockId)
        val geo0 = page0.resolveCaret(pos)!!
        assertEquals(205f, geo0.x, 0.01f)   // 右区最左
        assertEquals(0f, geo0.top, 0.01f)  // 空区域第 1 行

        assertTrue(session.insertText("hi", page0))
        assertTrue(session.article.validate().toString(), session.article.validate().isEmpty())
        assertEquals(2, session.article.streams.size)
        val right = session.article.streams.first { it.id != StreamId("left") }
        assertTrue(right.anchor.x > 200f)
        val page1 = session.layout(cfg, M())
        val geo1 = page1.resolveCaret(session.caret!!)!!
        assertEquals(225f, geo1.x, 0.01f) // 光标在 "hi" 末尾
        assertEquals(0f, geo1.top, 0.01f)
    }
}
