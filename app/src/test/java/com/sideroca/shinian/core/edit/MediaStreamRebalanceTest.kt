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
    fun wideningMediaThatRemovesRightRegionKeepsStreamsForLaterRestore() {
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
        assertTrue(s.updateMediaPlacement(m) { it.copy(width = 280f) })
        assertTrue(s.article.validate().toString(), s.article.validate().isEmpty())
        // 不再强行合并流/改写锚点：两条流都保留，暂时落到同一区域时上下栈式排，不会重叠
        assertEquals(2, s.article.streams.size)
        assertEquals(listOf(l), s.article.streams.first { it.id == StreamId("left") }.blockIds)
        assertEquals(listOf(r), s.article.streams.first { it.id == StreamId("right") }.blockIds)
        assertEquals(StreamId("right"), s.caret!!.streamId)
        val page = s.layout(cfg, M())
        val left = page.stream(StreamId("left"))!!
        val right = page.stream(StreamId("right"))!!
        assertEquals(left.region, right.region)
        assertTrue(right.lines.first().y >= left.lines.last().bottom - 0.01f)
    }

    @Test
    fun movingMediaAwayRestoresTextToOriginalColumnsEvenIfNotBackToSameSpot() {
        val l = BlockId("l"); val r = BlockId("r"); val m = BlockId("m")
        val article = Article(
            id = "a",
            blocks = mapOf(
                l to TextBlock(l, "left"),
                r to TextBlock(r, "right"),
                m to MediaBlock(m, MediaKind.VIDEO)
            ),
            logicalOrder = listOf(l, m, r),
            streams = listOf(
                TextStream(StreamId("left"), 0, StreamAnchor(1f, 1f), listOf(l)),
                TextStream(StreamId("right"), 0, StreamAnchor(299f, 1f), listOf(r))
            ),
            mediaPlacements = mapOf(m to MediaPlacement(0, 100f, 0f, 100f, 80f))
        )
        val s = EditorSession(article)
        val cfg = StreamLayoutConfig(300f, 10f, textMediaGapPx = 5f, minTextWidth = 7f, mediaVerticalPad = 0f)
        val original = s.layout(cfg, M())
        assertTrue(original.stream(StreamId("right"))!!.region.x0 >= 205f - 0.01f)

        // 先让媒体临时遮住右栏：两支流临时挤进同一区域，按顺序栈式排不重叠
        assertTrue(s.updateMediaPlacement(m) { it.copy(width = 280f) })
        val squeezed = s.layout(cfg, M())
        assertEquals(squeezed.stream(StreamId("left"))!!.region, squeezed.stream(StreamId("right"))!!.region)
        assertTrue(squeezed.stream(StreamId("right"))!!.lines.first().y >=
            squeezed.stream(StreamId("left"))!!.lines.last().bottom - 0.01f)

        // 媒体移到下方（不是回到原坐标，但已不遮挡左右栏 home）：
        // 两支流应弹性回到最初所在的左/右栏，而不是留在临时堆叠位置
        assertTrue(s.updateMediaPlacement(m) { it.copy(x = 100f, y = 300f, width = 100f) })
        val restored = s.layout(cfg, M())
        val left = restored.stream(StreamId("left"))!!
        val right = restored.stream(StreamId("right"))!!
        assertTrue(left.region.x0 <= 1f)
        assertTrue(right.region.x0 >= 205f - 0.01f)
        assertEquals(0f, left.lines.first().y, 0.01f)
        assertEquals(0f, right.lines.first().y, 0.01f)
        assertEquals(2, s.article.streams.size)
    }
}
