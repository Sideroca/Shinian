package com.sideroca.shinian.core.flow

import com.sideroca.shinian.core.edit.EditorSession
import com.sideroca.shinian.core.layout.CaretPosition
import com.sideroca.shinian.core.model.*
import org.junit.Assert.*
import org.junit.Test

class EditorSessionReliabilityTest {
    private val b = BlockId("b")
    private fun region(id: String, order: Int, top: Float = 0f) = FlowRegion(
        id, 0, listOf(FlowRing(listOf(
            FlowPoint(0f, top), FlowPoint(100f, top), FlowPoint(100f, top + 60f), FlowPoint(0f, top + 60f)
        ))), order, referenceWidth = 100f
    )

    @Test fun revisionIsMonotonicAcrossEditUndoRedoAndFlowWrites() {
        val article = Article(
            "a", blocks = mapOf(b to TextBlock(b, "abc")), logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("s"), 0, StreamAnchor(1f, 1f), listOf(b))),
            mediaPlacements = emptyMap()
        )
        val s = EditorSession(article, CaretPosition(0, StreamId("s"), b, 1))
        val r0 = s.revision()
        assertTrue(s.insertText("X"))
        val r1 = s.revision()
        assertTrue("写后 revision 必须增长", r1 > r0)
        assertTrue(s.undo())
        val r2 = s.revision()
        assertTrue("undo 后 revision 必须继续增长不回退", r2 > r1)
        assertTrue(s.redo())
        val r3 = s.revision()
        assertTrue("redo 后 revision 必须继续增长", r3 > r2)
        assertTrue(s.addFlowRegion(region("r1", 0, 100f)))
        val r4 = s.revision()
        assertTrue(r4 > r3)
        assertTrue(s.setFlowRegionOrders(listOf("r1" to 7)).isEmpty())
        assertTrue(s.revision() > r4)
    }

    @Test fun setFlowRegionOrdersIsOneUndoAndFailsAtomicallyWithoutUndo() {
        val article = Article(
            "a", blocks = emptyMap(), logicalOrder = emptyList(), streams = emptyList(),
            mediaPlacements = emptyMap(), flowRegions = listOf(region("r1", 1), region("r2", 2, 80f))
        )
        val s = EditorSession(article)
        val undoBefore = s.undoDepth
        val revBefore = s.revision()
        val errors = s.setFlowRegionOrders(listOf("r1" to 5, "r2" to 3))
        assertTrue(errors.toString(), errors.isEmpty())
        assertEquals(1, s.undoDepth - undoBefore)
        assertTrue(s.revision() > revBefore)
        assertEquals(listOf(5, 3), s.article.flowRegions.map { it.order })
        assertTrue(s.undo())
        assertEquals(listOf(1, 2), s.article.flowRegions.map { it.order })
        assertTrue(s.redo())
        assertEquals(listOf(5, 3), s.article.flowRegions.map { it.order })

        // 中途失败：整体不变、不入 undo、revision 不动
        val ordersBefore = s.article.flowRegions.map { it.id to it.order }
        val undoBeforeFail = s.undoDepth
        val revBeforeFail = s.revision()
        val fail = s.setFlowRegionOrders(listOf("r1" to 9, "missing" to 4))
        assertTrue(fail.isNotEmpty())
        assertEquals(ordersBefore, s.article.flowRegions.map { it.id to it.order })
        assertEquals(undoBeforeFail, s.undoDepth)
        assertEquals(revBeforeFail, s.revision())

        val dup = s.setFlowRegionOrders(listOf("r1" to 8, "r1" to 9))
        assertTrue(dup.isNotEmpty())
        assertEquals(ordersBefore, s.article.flowRegions.map { it.id to it.order })
        assertEquals(undoBeforeFail, s.undoDepth)
        assertEquals(revBeforeFail, s.revision())
    }
}
