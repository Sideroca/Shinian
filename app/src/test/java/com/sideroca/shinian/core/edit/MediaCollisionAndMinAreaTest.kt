package com.sideroca.shinian.core.edit

import com.sideroca.shinian.core.layout.ArticleLayout
import com.sideroca.shinian.core.layout.CaretPosition
import com.sideroca.shinian.core.layout.StreamLayoutConfig
import com.sideroca.shinian.core.layout.TextMeasurer
import com.sideroca.shinian.core.layout.TextMetrics
import com.sideroca.shinian.core.media.MediaCollisionSolver
import com.sideroca.shinian.core.media.SimpleMediaAreaSolver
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

class MediaCollisionAndMinAreaTest {
    private class M : TextMeasurer {
        override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
        override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) = TextMetrics(10f, -10f, 3f)
    }

    @Test
    fun minAreaRejectsSliverAndRetriesNextLineButKeepsValidTiny() {
        val b = BlockId("t")
        val article = Article(
            id = "min", blocks = mapOf(b to TextBlock(b, "abc")), logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(0f, 0f), listOf(b))),
            mediaPlacements = emptyMap()
        )
        val caret = CaretPosition(0, StreamId("main"), b, 3)
        val cfg1 = StreamLayoutConfig(41.9f, 10f, textMediaGapPx = 5f, minTextWidth = 7f, mediaVerticalPad = 0f)
        val p1 = ArticleLayout.layout(article, 0, cfg1, M())
        val r1 = SimpleMediaAreaSolver.solve(p1, caret, 100f, 100f, 41.9f, 5f, 2f, 4f)
        assertTrue(r1 != null)
        assertTrue("应跳过 1.9px 细缝去下一 span，实际 y=${r1!!.y}", r1.y >= 12.5f)
        assertEquals(0f, r1.x, 0.01f)

        val cfg2 = StreamLayoutConfig(42.1f, 10f, textMediaGapPx = 5f, minTextWidth = 7f, mediaVerticalPad = 0f)
        val p2 = ArticleLayout.layout(article, 0, cfg2, M())
        val r2 = SimpleMediaAreaSolver.solve(p2, caret, 50f, 100f, 42.1f, 5f, 2f, 4f)
        assertTrue(r2 != null)
        assertEquals("2.1dp 右区应保留在本行", 0f, r2!!.y, 0.01f)
        assertEquals(2.1f, r2.width, 0.1f)
    }

    @Test
    fun mediaCollisionRespectsFootprintGap() {
        val a = MediaPlacement(0, 0f, 0f, 100f, 100f)
        val bStart = MediaPlacement(0, 105f, 0f, 100f, 100f)
        val bTooClose = MediaPlacement(0, 104f, 0f, 100f, 100f)
        assertTrue(!MediaCollisionSolver.collides(a, listOf(bStart), 0, 5f))
        assertTrue(MediaCollisionSolver.collides(a, listOf(bTooClose), 0, 5f))
    }

    @Test
    fun dragOntoOtherMediaIsRejectedAndStaysAtLastValidPosition() {
        val a = BlockId("a"); val b = BlockId("b")
        val article = Article(
            id = "drag",
            blocks = mapOf(a to MediaBlock(a, MediaKind.IMAGE), b to MediaBlock(b, MediaKind.IMAGE)),
            logicalOrder = listOf(a, b),
            streams = emptyList(),
            mediaPlacements = mapOf(
                a to MediaPlacement(0, 0f, 0f, 100f, 100f),
                b to MediaPlacement(0, 110f, 0f, 100f, 100f)
            )
        )
        val s = EditorSession(article)
        s.layout(StreamLayoutConfig(300f, 10f, textMediaGapPx = 5f, minTextWidth = 7f, mediaVerticalPad = 0f), M())
        assertTrue(s.beginMediaEdit(a))
        assertTrue(!s.updateMediaPlacementDuringGesture(a) { it.copy(x = 20f) })
        assertEquals(0f, s.article.mediaPlacements[a]!!.x, 0.01f)
        assertTrue(s.updateMediaPlacementDuringGesture(a) { it.copy(x = 0f, y = 120f) })
    }

    @Test
    fun resizeGrowingIntoMediaBelowIsClampedAtGap() {
        val a = BlockId("a"); val b = BlockId("b")
        val article = Article(
            id = "resize",
            blocks = mapOf(a to MediaBlock(a, MediaKind.IMAGE), b to MediaBlock(b, MediaKind.IMAGE)),
            logicalOrder = listOf(a, b),
            streams = emptyList(),
            mediaPlacements = mapOf(
                a to MediaPlacement(0, 0f, 0f, 100f, 100f),
                b to MediaPlacement(0, 0f, 110f, 100f, 100f)
            )
        )
        val s = EditorSession(article)
        s.layout(StreamLayoutConfig(300f, 10f, textMediaGapPx = 5f, minTextWidth = 7f, mediaVerticalPad = 0f), M())
        assertTrue(s.beginMediaEdit(a))
        assertTrue(s.updateMediaPlacementDuringGesture(a) { it.withOccupancy(100f, 150f) })
        val grown = s.article.mediaPlacements[a]!!
        assertTrue("应在下方媒体上留 gap，当前高=${grown.height}", grown.height <= 105.1f)
        assertTrue(grown.height > 100f)
    }
}
