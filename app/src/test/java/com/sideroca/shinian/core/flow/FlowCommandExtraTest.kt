package com.sideroca.shinian.core.flow

import com.sideroca.shinian.core.edit.EditorSession
import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.StreamAnchor
import com.sideroca.shinian.core.model.StreamId
import com.sideroca.shinian.core.model.TextBlock
import com.sideroca.shinian.core.model.TextStream
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** P2 Flow 边角：flow.clear_breaks / flow.sanitize（显式清理断点/无效归属，有变化才一步 undo）。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FlowCommandExtraTest {
    private val b = BlockId("b")

    private fun sessionWithBreaks(): EditorSession {
        val block = TextBlock(b, "abcdef")
        val article = Article(
            id = "a",
            blocks = mapOf(b to block),
            logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(0f, 0f), listOf(b))),
            mediaPlacements = emptyMap(),
            flowBreaks = listOf(
                FlowBreak(b, 2), FlowBreak(b, 2), FlowBreak(b, 3), FlowBreak(b, 99)
            )
        )
        return EditorSession(article)
    }

    @Test
    fun sanitizeRemovesInvalidAndDuplicateBreaksInOneUndo() {
        val s = sessionWithBreaks()
        val res = s.sanitizeFlowData()
        assertTrue(res.changed)
        assertEquals(2, res.removedBreaks)
        assertEquals(2, s.article.flowBreaks.size)
        assertEquals(1, s.undoDepth)
        // 无变化再调用不塞空撤销
        val again = s.sanitizeFlowData()
        assertFalse(again.changed)
        assertEquals(1, s.undoDepth)
        // 撤销恢复原断点
        assertTrue(s.undo())
        assertEquals(4, s.article.flowBreaks.size)
    }

    @Test
    fun clearBreaksAllOrSingleBlockThroughCoreAndCommand() {
        val s = sessionWithBreaks()
        val single = JSONObject().put("block", b.value)
        val r1 = FlowCommandHandler.execute(s, "flow.clear_breaks", single)
        assertTrue(r1.optBoolean("ok"))
        assertEquals(4, r1.optInt("removed"))
        assertEquals(0, s.article.flowBreaks.size)
        assertEquals(1, s.undoDepth)

        assertTrue(s.undo())
        assertEquals(4, s.article.flowBreaks.size)
        val rAll = FlowCommandHandler.execute(s, "flow.clear_breaks", JSONObject())
        assertTrue(rAll.optBoolean("ok"))
        assertEquals(4, rAll.optInt("removed"))
        assertTrue(s.article.flowBreaks.isEmpty())
        // 不存在的块返回错误且不改动
        val bad = FlowCommandHandler.execute(s, "flow.clear_breaks", JSONObject().put("block", "missing"))
        assertFalse(bad.optBoolean("ok"))
        assertEquals("block_not_found", bad.optString("error"))
    }

    @Test
    fun sanitizeCommandReturnsCountsAndExpectedRevisionGuard() {
        val s = sessionWithBreaks()
        val rev = s.revision()
        val stale = FlowCommandHandler.execute(
            s, "flow.sanitize",
            JSONObject().put("expectedRevision", rev - 1)
        )
        assertFalse(stale.optBoolean("ok"))
        assertEquals("stale_revision", stale.optString("error"))
        val ok = FlowCommandHandler.execute(
            s, "flow.sanitize",
            JSONObject().put("expectedRevision", rev)
        )
        assertTrue(ok.optBoolean("ok"))
        assertTrue(ok.optBoolean("changed"))
        assertEquals(2, ok.optInt("removedBreaks"))
    }
}
