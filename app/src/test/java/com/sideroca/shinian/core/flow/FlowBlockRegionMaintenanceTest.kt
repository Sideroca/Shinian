package com.sideroca.shinian.core.flow

import com.sideroca.shinian.core.edit.EditorSession
import com.sideroca.shinian.core.layout.CaretPosition
import com.sideroca.shinian.core.layout.StreamLayoutConfig
import com.sideroca.shinian.core.layout.TextMeasurer
import com.sideroca.shinian.core.layout.TextMetrics
import com.sideroca.shinian.core.model.*
import org.junit.Assert.*
import org.junit.Test

class FlowBlockRegionMaintenanceTest {
    private val b1 = BlockId("b1")
    private val b2 = BlockId("b2")
    private val b3 = BlockId("b3")
    private val m = BlockId("m")
    private val meas = object : TextMeasurer {
        override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
        override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) =
            TextMetrics(10f, -fontSizePx, fontSizePx * 0.3f)
    }
    private fun rect(id: String, l: Float, t: Float, r: Float, b: Float, order: Int = 0) =
        FlowRegion(id, 0, listOf(FlowRing(listOf(
            FlowPoint(l, t), FlowPoint(r, t), FlowPoint(r, b), FlowPoint(l, b)
        ))), order, referenceWidth = 100f)

    @Test fun mergeKeepsExistingOwnerOrInheritsDropOwner() {
        val keepWins = FlowBlockRegionMaintenance.onMerge(mapOf(b1 to "r1", b2 to "r2"), b1, b2)
        assertEquals(mapOf(b1 to "r1"), keepWins)
        val inherit = FlowBlockRegionMaintenance.onMerge(mapOf(b2 to "r2"), b1, b2)
        assertEquals(mapOf(b1 to "r2"), inherit)
        val neither = FlowBlockRegionMaintenance.onMerge(mapOf(b3 to "r3"), b1, b2)
        assertEquals(mapOf(b3 to "r3"), neither)
    }

    @Test fun crossBlockDeleteMergeInheritsFirstDropOwnerAndRemovesAllDrops() {
        val keepWins = FlowBlockRegionMaintenance.onCrossBlockDeleteMerge(
            mapOf(b1 to "r1", b2 to "r2", b3 to "r3"), b1, listOf(b2, b3)
        )
        assertEquals(mapOf(b1 to "r1"), keepWins)
        val inheritFirst = FlowBlockRegionMaintenance.onCrossBlockDeleteMerge(
            mapOf(b2 to "r2", b3 to "r3"), b1, listOf(b2, b3)
        )
        assertEquals(mapOf(b1 to "r2"), inheritFirst)
        val skipUnowned = FlowBlockRegionMaintenance.onCrossBlockDeleteMerge(
            mapOf(b2 to "r2", b3 to "r3"), b1, listOf(b2, b3)
        )
        assertEquals("r2", skipUnowned[b1])
    }

    @Test fun splitCopyAndRemovedRules() {
        val base = mapOf(b1 to "r1")
        assertEquals(mapOf(b1 to "r1", b2 to "r1"),
            FlowBlockRegionMaintenance.onSplit(base, b1, b2, inheritOwner = true))
        assertEquals(mapOf(b1 to "r1"),
            FlowBlockRegionMaintenance.onSplit(base, b1, b2, inheritOwner = false))
        // 复制默认不带归属；显式 inheritOwner 才跟随
        assertEquals(mapOf(b1 to "r1"),
            FlowBlockRegionMaintenance.onCopy(base, b1, b2))
        assertEquals(mapOf(b1 to "r1", b2 to "r1"),
            FlowBlockRegionMaintenance.onCopy(base, b1, b2, inheritOwner = true))
        assertEquals(emptyMap<BlockId, String>(),
            FlowBlockRegionMaintenance.afterBlocksRemoved(base, setOf(b1)))
    }

    @Test fun sanitizeDropsMissingBlockMediaBlockAndMissingRegion() {
        val blocks: Map<BlockId, ContentBlock> = mapOf(
            b1 to TextBlock(b1, "a"),
            b2 to TextBlock(b2, "b"),
            m to MediaBlock(m)
        )
        val owners = mapOf(
            b1 to "r1",
            b2 to "ghost_region",
            m to "r1",
            BlockId("missing") to "r1"
        )
        val clean = FlowBlockRegionMaintenance.sanitize(owners, blocks, setOf("r1"))
        assertEquals(mapOf(b1 to "r1"), clean)
    }

    @Test fun editorBackspaceMergeMigratesOwnerAndUndoRedoRestoreIt() {
        val r = rect("r1", 0f, 0f, 100f, 60f)
        val article = Article(
            "a",
            blocks = mapOf(b1 to TextBlock(b1, "ab"), b2 to TextBlock(b2, "cd")),
            logicalOrder = listOf(b1, b2),
            streams = listOf(TextStream(StreamId("s"), 0, StreamAnchor(1f, 1f), listOf(b1, b2))),
            mediaPlacements = emptyMap(), flowRegions = listOf(r),
            flowBlockRegions = mapOf(b2 to "r1")
        )
        val s = EditorSession(article, CaretPosition(0, StreamId("s"), b2, 0))
        assertTrue(s.deleteBackward())
        assertFalse(s.article.blocks.containsKey(b2))
        assertEquals("r1", s.article.flowBlockRegions[b1])
        assertFalse(s.article.flowBlockRegions.containsKey(b2))
        assertTrue(s.undo())
        assertEquals("r1", s.article.flowBlockRegions[b2])
        assertFalse(s.article.flowBlockRegions.containsKey(b1))
        assertTrue(s.redo())
        assertEquals("r1", s.article.flowBlockRegions[b1])
        assertFalse(s.article.flowBlockRegions.containsKey(b2))
    }

    @Test fun editorDeleteForwardMergeUsesKeepPriority() {
        val r1 = rect("r1", 0f, 0f, 100f, 60f)
        val article = Article(
            "a",
            blocks = mapOf(b1 to TextBlock(b1, "ab"), b2 to TextBlock(b2, "cd")),
            logicalOrder = listOf(b1, b2),
            streams = listOf(TextStream(StreamId("s"), 0, StreamAnchor(1f, 1f), listOf(b1, b2))),
            mediaPlacements = emptyMap(), flowRegions = listOf(r1),
            flowBlockRegions = mapOf(b1 to "r1", b2 to "r1")
        )
        val s = EditorSession(article, CaretPosition(0, StreamId("s"), b1, 2))
        assertTrue(s.deleteForward())
        assertFalse(s.article.blocks.containsKey(b2))
        assertEquals("r1", s.article.flowBlockRegions[b1])
        assertFalse(s.article.flowBlockRegions.containsKey(b2))
    }

    @Test fun crossBlockSelectionDeleteMigratesOwnerToKeep() {
        val r1 = rect("r1", 0f, 0f, 100f, 60f)
        val r2 = rect("r2", 0f, 70f, 100f, 130f, order = 1)
        val article = Article(
            "a",
            blocks = mapOf(
                b1 to TextBlock(b1, "abcdef"),
                b2 to TextBlock(b2, "GHIJ"),
                b3 to TextBlock(b3, "klmnop")
            ),
            logicalOrder = listOf(b1, b2, b3),
            streams = listOf(TextStream(StreamId("s"), 0, StreamAnchor(1f, 1f), listOf(b1, b2, b3))),
            mediaPlacements = emptyMap(), flowRegions = listOf(r1, r2),
            flowBlockRegions = mapOf(b2 to "r1", b3 to "r2")
        )
        val s = EditorSession(article)
        s.setSelection(CaretPosition(0, StreamId("s"), b1, 2), CaretPosition(0, StreamId("s"), b3, 3))
        assertTrue(s.deleteSelection())
        assertFalse(s.article.blocks.containsKey(b2))
        assertFalse(s.article.blocks.containsKey(b3))
        assertEquals("r1", s.article.flowBlockRegions[b1])
    }

    @Test fun deletePageAndAssignCleanOwnershipGhosts() {
        val r = rect("r1", 0f, 0f, 100f, 60f)
        val article = Article(
            "a",
            blocks = mapOf(b1 to TextBlock(b1, "a"), b2 to TextBlock(b2, "b")),
            logicalOrder = listOf(b1, b2),
            streams = listOf(
                TextStream(StreamId("s0"), 0, StreamAnchor(1f, 1f), listOf(b1)),
                TextStream(StreamId("s1"), 1, StreamAnchor(1f, 1f), listOf(b2))
            ),
            mediaPlacements = emptyMap(), flowRegions = listOf(r),
            flowBlockRegions = mapOf(b1 to "r1", b2 to "r1", BlockId("ghost") to "r1")
        )
        val s = EditorSession(article)
        assertTrue(s.assignFlowBlockRegion(b1, "r1"))
        assertFalse(s.article.flowBlockRegions.containsKey(BlockId("ghost")))
        assertTrue(s.deletePage(1))
        assertFalse(s.article.flowBlockRegions.containsKey(b2))
        assertEquals("r1", s.article.flowBlockRegions[b1])
    }

    @Test fun insertMediaSplitInheritsOwnerForSamePageSuffix() {
        val r = rect("r1", 0f, 0f, 100f, 200f)
        val article = Article(
            "a",
            blocks = mapOf(b1 to TextBlock(b1, "ab\ncd")),
            logicalOrder = listOf(b1),
            streams = listOf(TextStream(StreamId("s"), 0, StreamAnchor(1f, 1f), listOf(b1))),
            mediaPlacements = emptyMap(), flowRegions = listOf(r),
            flowBlockRegions = mapOf(b1 to "r1")
        )
        val s = EditorSession(article, CaretPosition(0, StreamId("s"), b1, 3))
        val cfg = StreamLayoutConfig(100f, 10f, 1f, 0f, simpleFlow = false)
        s.layout(cfg, meas)
        assertTrue(s.insertMedia(MediaBlock(m, MediaKind.IMAGE, "/tmp/x.png"),
            MediaPlacement(0, 0f, 0f, 20f, 20f), 100f, 7f, 5f))
        // flow 页新语义：媒体不挤压/不拆分文字块；只新增媒体并保持原块归属
        val suffix = s.article.blocks.values.filterIsInstance<TextBlock>().firstOrNull { it.text == "cd" }
        assertNull("flow 页插媒体不得剪开文字块", suffix)
        assertEquals("ab\ncd", (s.article.blocks[b1] as TextBlock).text)
        assertEquals("r1", s.article.flowBlockRegions[b1])
    }

    @Test fun splitOverflowToNextPageKeepsPrefixOwnerAndDoesNotPolluteNewPage() {
        val r = rect("r1", 0f, 0f, 50f, 200f)
        val article = Article(
            "a",
            blocks = mapOf(b1 to TextBlock(b1, "abcdefghij")),
            logicalOrder = listOf(b1),
            streams = listOf(TextStream(StreamId("s"), 0, StreamAnchor(1f, 1f), listOf(b1))),
            mediaPlacements = emptyMap(), flowRegions = listOf(r),
            flowBlockRegions = mapOf(b1 to "r1")
        )
        val s = EditorSession(article)
        val cfg = StreamLayoutConfig(50f, 10f, 1f, 0f, simpleFlow = true)
        val newPage = s.splitOverflowToNextPage(20f, cfg, meas)
        assertNotNull(newPage)
        assertEquals(1, newPage)
        assertTrue(s.article.flowBlockRegions.containsKey(b1))
        assertEquals("r1", s.article.flowBlockRegions[b1])
        // 后缀新块去了第 1 页，不应带旧页 region 归属
        val suffixId = s.article.blocks.keys.firstOrNull { it != b1 }
        assertNotNull(suffixId)
        assertFalse(s.article.flowBlockRegions.containsKey(suffixId!!))
    }
}
