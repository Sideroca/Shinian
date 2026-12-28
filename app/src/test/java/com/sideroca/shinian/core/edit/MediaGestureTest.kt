package com.sideroca.shinian.core.edit

import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.MediaBlock
import com.sideroca.shinian.core.model.MediaKind
import com.sideroca.shinian.core.model.MediaPlacement
import com.sideroca.shinian.core.model.StreamAnchor
import com.sideroca.shinian.core.model.StreamId
import com.sideroca.shinian.core.model.TextBlock
import com.sideroca.shinian.core.model.TextStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaGestureTest {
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
}
