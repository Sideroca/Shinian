package com.sideroca.shinian.core.edit

import com.sideroca.shinian.core.layout.StreamLayoutConfig
import com.sideroca.shinian.core.layout.TextMetrics
import com.sideroca.shinian.core.layout.TextMeasurer
import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.StreamAnchor
import com.sideroca.shinian.core.model.StreamHome
import com.sideroca.shinian.core.model.StreamId
import com.sideroca.shinian.core.model.TextBlock
import com.sideroca.shinian.core.model.TextStream
import com.sideroca.shinian.core.model.TextStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 旧多窄列显式恢复：默认不自动合并；显式调用才并回最宽流、保序、一次 undo。 */
class NarrowColumnRecoveryTest {
    private val mainB = BlockId("main")
    private val narrowB = BlockId("narrow")
    private val narrowB2 = BlockId("narrow2")
    private val sMain = StreamId("s_main")
    private val sNarrow = StreamId("s_narrow")
    private val sNarrow2 = StreamId("s_narrow2")

    private fun article(): Article = Article(
        id = "a",
        blocks = mapOf(
            mainB to TextBlock(mainB, "main text"),
            narrowB to TextBlock(narrowB, "narrow text"),
            narrowB2 to TextBlock(narrowB2, "another narrow")
        ),
        logicalOrder = listOf(mainB, narrowB, narrowB2),
        streams = listOf(
            TextStream(sMain, 0, StreamAnchor(0f, 0f), listOf(mainB)),
            TextStream(
                sNarrow, 0, StreamAnchor(80f, 0f), listOf(narrowB),
                home = StreamHome(0f, 80f, 0f, 1e7f)
            ),
            TextStream(
                sNarrow2, 0, StreamAnchor(90f, 0f), listOf(narrowB2),
                home = StreamHome(85f, 150f, 0f, 1e7f)
            )
        ),
        mediaPlacements = emptyMap()
    )

    private fun config() = StreamLayoutConfig(contentWidth = 300f, baseFontPx = 10f, simpleFlow = true)

    private val fixedMeasurer = object : TextMeasurer {
        override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
        override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) =
            TextMetrics(fontSizePx * 0.6f, -fontSizePx, fontSizePx * 0.3f)
    }

    @Test
    fun candidatesAreReadOnlyAndDefaultLayoutDoesNotAutoMerge() {
        val s = EditorSession(article())
        s.layout(config(), fixedMeasurer)
        val cands = s.narrowColumnCandidates()
        assertEquals(listOf(sNarrow, sNarrow2), cands.map { it.streamId })
        // 只是诊断：Article/撤销栈不变；默认排版也不自动合并旧窄列
        assertEquals(3, s.article.streams.size)
        assertEquals(0, s.undoDepth)
        assertEquals(3, s.article.streams.size)
    }

    @Test
    fun explicitRecoveryMergesInLogicalOrderOnceUndoAndRemapsCaret() {
        val s = EditorSession(article())
        s.layout(config(), fixedMeasurer)
        // 光标落在窄列块上，合并后应改指目标流而不是消失
        assertTrue(s.selectTextRange(narrowB, 0, 4))
        val res = s.recoverNarrowColumns(listOf(sNarrow))
        assertTrue(res.changed)
        assertEquals(1, res.mergedStreams)
        assertEquals(1, res.movedBlocks)
        assertEquals(1, s.undoDepth)
        val merged = s.article.streams
        assertEquals(2, merged.size)
        val target = merged.first { it.id == sMain }
        assertEquals(listOf(mainB, narrowB), target.blockIds)
        assertNull("目标流应清 home 恢复整行排版", target.home)
        // 未选中的另一个窄列保留不被自动合并
        assertTrue(merged.any { it.id == sNarrow2 })
        assertEquals(sMain, s.caret?.streamId)

        // 一次撤销恢复原多流结构
        assertTrue(s.undo())
        assertEquals(3, s.article.streams.size)
        assertEquals(listOf(narrowB), s.article.streams.first { it.id == sNarrow }.blockIds)
        assertNotNull(s.article.streams.first { it.id == sNarrow }.home)
    }

    @Test
    fun recoverAllCandidatesMergesAllIntoWidestStream() {
        val s = EditorSession(article())
        s.layout(config(), fixedMeasurer)
        val res = s.recoverNarrowColumns()
        assertTrue(res.changed)
        assertEquals(2, res.mergedStreams)
        assertEquals(2, res.movedBlocks)
        assertEquals(1, s.article.streams.size)
        val only = s.article.streams.single()
        assertEquals(listOf(mainB, narrowB, narrowB2), only.blockIds)
        assertNull(only.home)
        // 文字块内容保持原样
        assertEquals("main text", (s.article.blocks[mainB] as TextBlock).text)
        assertEquals("narrow text", (s.article.blocks[narrowB] as TextBlock).text)
        assertTrue(s.undo())
        assertEquals(3, s.article.streams.size)
    }

    @Test
    fun selectingOnlyWideStreamNeverMergesNarrowIntoItOrPushesUndo() {
        val s = EditorSession(article())
        s.layout(config(), fixedMeasurer)
        val res = s.recoverNarrowColumns(listOf(sMain))
        assertFalse("只选最宽流不应反向把窄列并进来", res.changed)
        assertEquals(0, s.undoDepth)
        assertEquals(3, s.article.streams.size)
    }

    @Test
    fun noCandidatesIsNoopWithoutUndo() {
        val a = Article(
            id = "a",
            blocks = mapOf(mainB to TextBlock(mainB, "only")),
            logicalOrder = listOf(mainB),
            streams = listOf(TextStream(sMain, 0, StreamAnchor(0f, 0f), listOf(mainB))),
            mediaPlacements = emptyMap()
        )
        val s = EditorSession(a)
        s.layout(config(), fixedMeasurer)
        assertTrue(s.narrowColumnCandidates().isEmpty())
        val res = s.recoverNarrowColumns()
        assertFalse(res.changed)
        assertEquals(0, s.undoDepth)
    }
}
