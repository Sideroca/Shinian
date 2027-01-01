package com.sideroca.shinian.core.flow

import com.sideroca.shinian.core.edit.EditorSession
import com.sideroca.shinian.core.layout.CaretPosition
import com.sideroca.shinian.core.model.*
import org.junit.Assert.*
import org.junit.Test

class FlowBreakMaintenanceTest {
    private val b = BlockId("b")

    @Test fun insertBeforeBreakShiftsAfterBreakDoesNot() {
        val br = listOf(FlowBreak(b, 10))
        assertEquals(listOf(FlowBreak(b, 12)), FlowBreakMaintenance.afterEdit(br, b, 5, 5, 2))
        assertEquals(listOf(FlowBreak(b, 10)), FlowBreakMaintenance.afterEdit(br, b, 12, 12, 2))
    }

    @Test fun deleteBeforeShiftsInsideRemovesAtBoundaryStays() {
        val br = listOf(FlowBreak(b, 10))
        assertEquals(listOf(FlowBreak(b, 8)), FlowBreakMaintenance.afterEdit(br, b, 4, 6, 0))
        // 删除区间 [8,12) 包含断点10内部 → 移除
        assertEquals(emptyList<FlowBreak>(), FlowBreakMaintenance.afterEdit(br, b, 8, 12, 0))
        // 删除恰好到断点边界 [8,10) → 断点前移2到8
        assertEquals(listOf(FlowBreak(b, 8)), FlowBreakMaintenance.afterEdit(br, b, 8, 10, 0))
    }

    @Test fun mergeRemapsDropBreakIntoKeepAndSanitizeBadData() {
        val drop = BlockId("d")
        val br = listOf(FlowBreak(b, 10), FlowBreak(drop, 3), FlowBreak(BlockId("ghost"), 2))
        val mapped = FlowBreakMaintenance.remapOnMerge(br, b, drop, keepOldLen = 10, mergedLen = 20)
        assertTrue(mapped.any { it.blockId == b && it.offset == 13 })
        val cleaned = FlowBreakMaintenance.sanitize(
            listOf(FlowBreak(b, 99), FlowBreak(b, -5), FlowBreak(b, 5), FlowBreak(b, 5), FlowBreak(BlockId("none"), 1)),
            mapOf(b to TextBlock(b, "0123456789"))
        )
        assertEquals(listOf(FlowBreak(b, 10), FlowBreak(b, 0), FlowBreak(b, 5)).distinct(), cleaned)
    }

    @Test fun editorInsertShiftsBreakAndUndoRedoRestoresTogether() {
        val region = FlowRegion("r", 0, listOf(FlowRing(listOf(
            FlowPoint(0f,0f), FlowPoint(300f,0f), FlowPoint(300f,40f), FlowPoint(0f,40f)
        ))), 0, referenceWidth = 300f)
        val article = Article("a", blocks = mapOf(b to TextBlock(b, "abcdefghijkl")), logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("s"), 0, StreamAnchor(1f,1f), listOf(b))),
            mediaPlacements = emptyMap(), flowRegions = listOf(region), flowBreaks = listOf(FlowBreak(b, 10)))
        val s = EditorSession(article, CaretPosition(0, StreamId("s"), b, 5))
        assertTrue(s.insertText("X"))
        assertTrue(s.article.flowBreaks.any { it.blockId == b && it.offset == 11 })
        assertTrue(s.undo())
        assertTrue(s.article.flowBreaks.any { it.blockId == b && it.offset == 10 })
        assertEquals("abcdefghijkl", (s.article.blocks[b] as TextBlock).text)
        assertTrue(s.redo())
        assertTrue(s.article.flowBreaks.any { it.blockId == b && it.offset == 11 })
    }

    @Test fun selectionDeleteRemovesBreakInsideDeletedRange() {
        val region = FlowRegion("r", 0, listOf(FlowRing(listOf(
            FlowPoint(0f,0f), FlowPoint(300f,0f), FlowPoint(300f,40f), FlowPoint(0f,40f)
        ))), 0, referenceWidth = 300f)
        val article = Article("a", blocks = mapOf(b to TextBlock(b, "abcdefghijkl")), logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("s"), 0, StreamAnchor(1f,1f), listOf(b))),
            mediaPlacements = emptyMap(), flowRegions = listOf(region), flowBreaks = listOf(FlowBreak(b, 10)))
        val s = EditorSession(article)
        s.setSelection(CaretPosition(0, StreamId("s"), b, 8), CaretPosition(0, StreamId("s"), b, 12))
        assertTrue(s.deleteSelection())
        assertTrue(s.article.flowBreaks.none { it.blockId == b && it.offset == 10 })
        assertEquals("abcdefgh", (s.article.blocks[b] as TextBlock).text)
    }
}
