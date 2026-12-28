package com.sideroca.shinian.core.edit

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

class MediaStreamRebalanceTest {
    private class M : TextMeasurer {
        override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
        override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) = TextMetrics(10f, -10f, 3f)
    }

    @Test
    fun wideningMediaThatRemovesRightRegionMergesCollidingStreamsAndKeepsCaretInMergedStream() {
        val l = BlockId("l"); val r = BlockId("r"); val m = BlockId("m")
        val article = Article(
            id = "a",
            blocks = mapOf(
                l to TextBlock(l, "left"),
                r to TextBlock(r, "right"),
                m to MediaBlock(m, MediaKind.IMAGE)
            ),
            logicalOrder = listOf(l, m, r),
            streams = listOf(
                TextStream(StreamId("left"), 0, StreamAnchor(1f, 1f), listOf(l)),
                TextStream(StreamId("right"), 0, StreamAnchor(299f, 1f), listOf(r))
            ),
            mediaPlacements = mapOf(m to MediaPlacement(0, 100f, 0f, 100f, 80f))
        )
        val s = EditorSession(article, CaretPosition(0, StreamId("right"), r, 0))
        val cfg = StreamLayoutConfig(300f, 10f, textMediaGapPx = 5f, minTextWidth = 7f, mediaVerticalPad = 0f)
        s.layout(cfg, M())
        // 视频变宽，右侧不再有足够文字区域
        assertTrue(s.updateMediaPlacement(m) { it.copy(width = 280f) })
        assertTrue(s.article.validate().toString(), s.article.validate().isEmpty())
        // 两条流不能同时压在同一区域：应合并成一条，并保持逻辑顺序
        assertEquals(1, s.article.streams.size)
        assertEquals(listOf(l, r), s.article.streams[0].blockIds)
        assertEquals(s.article.streams[0].id, s.caret!!.streamId)
    }
}
