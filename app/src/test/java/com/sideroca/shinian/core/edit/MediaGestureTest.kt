package com.sideroca.shinian.core.edit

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

class MediaGestureTest {
    private class M : TextMeasurer {
        override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
        override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) = TextMetrics(10f, -10f, 3f)
    }
    @Test
    fun mediaDragTransactionAddsSingleUndoAndCancelsRestore() {
        val m = BlockId("m"); val t = BlockId("t")
        val article = Article(
            id = "a",
            blocks = mapOf(m to MediaBlock(m, MediaKind.IMAGE), t to TextBlock(t, "x")),
            logicalOrder = listOf(m, t),
            streams = listOf(TextStream(StreamId("s"), 0, StreamAnchor(0f, 0f), listOf(t))),
            mediaPlacements = mapOf(m to MediaPlacement(0, 10f, 20f, 50f, 40f))
        )
        val s = EditorSession(article)
        assertTrue(s.beginMediaEdit(m))
        assertTrue(s.updateMediaPlacementDuringGesture(m) { it.copy(x = 30f, y = 50f) })
        assertTrue(s.endMediaEdit())
        assertEquals(30f, s.article.mediaPlacements[m]!!.x, 0.01f)
        assertTrue(s.undo())
        assertEquals(10f, s.article.mediaPlacements[m]!!.x, 0.01f)
        assertTrue(s.undo() == false)

        assertTrue(s.beginMediaEdit(m))
        assertTrue(s.updateMediaPlacementDuringGesture(m) { it.copy(x = 99f) })
        s.cancelMediaEdit()
        assertEquals(10f, s.article.mediaPlacements[m]!!.x, 0.01f)
        assertTrue(s.undo() == false)
    }

    @Test
    fun resizingLeftMediaSqueezesRightMediaInsideSameUndoTransaction() {
        val img = BlockId("img"); val vid = BlockId("vid"); val t = BlockId("t")
        val article = Article(
            id = "a",
            blocks = mapOf(
                img to MediaBlock(img, MediaKind.IMAGE),
                vid to MediaBlock(vid, MediaKind.VIDEO),
                t to TextBlock(t, "x")
            ),
            logicalOrder = listOf(img, vid, t),
            streams = listOf(TextStream(StreamId("s"), 0, StreamAnchor(0f, 0f), listOf(t))),
            mediaPlacements = mapOf(
                img to MediaPlacement(0, 0f, 0f, 100f, 100f),
                vid to MediaPlacement(0, 110f, 0f, 100f, 80f)
            )
        )
        val s = EditorSession(article)
        val cfg = StreamLayoutConfig(300f, 10f, textMediaGapPx = 5f, minTextWidth = 7f, mediaVerticalPad = 0f)
        s.layout(cfg, M())
        assertTrue(s.beginMediaEdit(img))
        assertTrue(s.updateMediaPlacementDuringGesture(img) { it.copy(width = 240f) })
        val squeezed = s.article.mediaPlacements[vid]!!
        assertEquals(245f, squeezed.x, 0.01f)
        assertEquals(55f, squeezed.width, 0.01f)
        assertEquals(40f, squeezed.height, 0.01f)
        assertTrue(s.endMediaEdit())
        assertTrue(s.undo())
        assertEquals(100f, s.article.mediaPlacements[img]!!.width, 0.01f)
        assertEquals(110f, s.article.mediaPlacements[vid]!!.x, 0.01f)
        assertEquals(100f, s.article.mediaPlacements[vid]!!.width, 0.01f)
        assertTrue(s.article.validate().toString(), s.article.validate().isEmpty())
    }
}
