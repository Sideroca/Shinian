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

    @Test fun existingBreakAtInsertPointRightSideStaysSingleNotSplit() {
        val br = listOf(FlowBreak(b, 10))
        // run1 开头（断点右侧）插入：旧断点留 10，不产生 11
        assertEquals(listOf(FlowBreak(b, 10)), FlowBreakMaintenance.afterEdit(br, b, 10, 10, 1, breakAtStartStays = true))
        // run0 末尾（断点左侧）插入：旧断点后移到 11
        assertEquals(listOf(FlowBreak(b, 11)), FlowBreakMaintenance.afterEdit(br, b, 10, 10, 1, breakAtStartStays = false))
    }

    @Test fun afterDeletedRangesMergesOverlappingRanges() {
        val br = listOf(FlowBreak(b, 10))
        // 重叠 [4,8) 与 [6,12) 合并后仅删 [4,12)，断点10内部移除（不能重复位移）
        val out = FlowBreakMaintenance.afterDeletedRanges(br, b, listOf(4..7, 6..11), newLen = 5)
        assertTrue(out.isEmpty())
    }

    @Test fun crossBlockSelectionDeleteMaintainsBreaksAndDropsRemovedBlocks() {
        val b1 = BlockId("b1"); val b2 = BlockId("b2"); val b3 = BlockId("b3")
        val region = FlowRegion("r", 0, listOf(FlowRing(listOf(
            FlowPoint(0f,0f), FlowPoint(300f,0f), FlowPoint(300f,40f), FlowPoint(0f,40f)
        ))), 0, referenceWidth = 300f)
        val article = Article("a", blocks = mapOf(
            b1 to TextBlock(b1, "abcdef"), b2 to TextBlock(b2, "GHIJ"), b3 to TextBlock(b3, "klmnop")
        ), logicalOrder = listOf(b1, b2, b3), streams = listOf(
            TextStream(StreamId("s"), 0, StreamAnchor(1f,1f), listOf(b1, b2, b3))
        ), mediaPlacements = emptyMap(), flowRegions = listOf(region),
            flowBreaks = listOf(FlowBreak(b1, 2), FlowBreak(b1, 5), FlowBreak(b2, 1), FlowBreak(b3, 4), FlowBreak(b3, 1)))
        val s = EditorSession(article)
        // 删除 b1 offset2 到 b3 offset3：跨三块
        s.setSelection(CaretPosition(0, StreamId("s"), b1, 2), CaretPosition(0, StreamId("s"), b3, 3))
        assertTrue(s.deleteSelection())
        val a = s.article
        // b1 剩 "ab"；b3 剩 "nop"（offset3..5删除）→ 合并 "abnop"
        assertEquals("abnop", (a.blocks[b1] as TextBlock).text)
        assertFalse(a.blocks.containsKey(b2))
        // 断点：b1:2 保留；b1:5 删除；b2 丢弃；b3:4>=3 映射到 prefix2+(4-3)=3；b3:1<3 丢弃
        val bs = a.flowBreaks
        assertTrue(bs.any { it.blockId == b1 && it.offset == 2 })
        assertTrue(bs.any { it.blockId == b1 && it.offset == 3 })
        assertTrue(bs.none { it.blockId == b2 })
        assertTrue(bs.none { it.blockId == b3 })
    }

    @Test fun multiCharCommitAddsSingleBreakAndStaysInRun() {
        val br = FlowBreakMaintenance.addBreak(listOf(FlowBreak(b, 10)), b, 10)
        assertEquals(1, br.count { it.blockId == b && it.offset == 10 })
    }
}
