package com.sideroca.shinian.core.action

import com.sideroca.shinian.core.edit.EditorSession
import com.sideroca.shinian.core.edit.TextStyleOps
import com.sideroca.shinian.core.layout.CaretAffinity
import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.MediaBlock
import com.sideroca.shinian.core.model.MediaKind
import com.sideroca.shinian.core.model.MediaPlacement
import com.sideroca.shinian.core.model.StreamAnchor
import com.sideroca.shinian.core.model.StreamId
import com.sideroca.shinian.core.model.TextBlock
import com.sideroca.shinian.core.model.TextStream
import com.sideroca.shinian.core.layout.CaretPosition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorActionTest {

    private fun articleWithTwoBlocksAndMedia(): Article {
        val l = BlockId("l"); val m = BlockId("m"); val r = BlockId("r")
        return Article(
            id = "a",
            blocks = mapOf(
                l to TextBlock(l, "left"),
                m to MediaBlock(m, MediaKind.IMAGE),
                r to TextBlock(r, "right")
            ),
            logicalOrder = listOf(l, m, r),
            streams = listOf(
                TextStream(StreamId("left"), 0, StreamAnchor(1f, 1f), listOf(l)),
                TextStream(StreamId("right"), 0, StreamAnchor(299f, 1f), listOf(r))
            ),
            mediaPlacements = mapOf(m to MediaPlacement(0, 100f, 0f, 100f, 80f))
        )
    }

    private fun selectAll(session: EditorSession): Boolean = session.selectAllText()

    @Test
    fun boldItalicAndColorComposeAndToggleWithoutLosingOtherStyles() {
        val a = Article(
            id = "a",
            blocks = mapOf(BlockId("t") to TextBlock(BlockId("t"), "hello world")),
            logicalOrder = listOf(BlockId("t")),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(0f, 0f), listOf(BlockId("t")))),
            mediaPlacements = emptyMap()
        )
        val s = EditorSession(a)
        s.setSelection(
            CaretPosition(0, StreamId("main"), BlockId("t"), 0, CaretAffinity.UPSTREAM),
            CaretPosition(0, StreamId("main"), BlockId("t"), 5, CaretAffinity.DOWNSTREAM)
        )
        val reg = BuiltInActions.registry
        assertTrue(reg.execute(EditorActionIds.BOLD, s))
        assertTrue(reg.execute(EditorActionIds.ITALIC, s))
        assertTrue(reg.execute(EditorActionIds.COLOR, s, "-16777216"))
        var block = s.article.blocks[BlockId("t")] as TextBlock
        var st = TextStyleOps.styleAt(block, 1)
        assertEquals(1f, st.bold, 0.001f)
        assertEquals(0.28f, st.italicSkew, 0.001f)
        assertEquals(-16777216, st.color)
        // 选区外不受影响
        assertTrue(TextStyleOps.styleAt(block, 7).isDefault)

        // 再点一次 B 只关掉 bold，italic/color 保留
        assertTrue(reg.execute(EditorActionIds.BOLD, s))
        block = s.article.blocks[BlockId("t")] as TextBlock
        st = TextStyleOps.styleAt(block, 1)
        assertEquals(0f, st.bold, 0.001f)
        assertEquals(0.28f, st.italicSkew, 0.001f)
        assertEquals(-16777216, st.color)

        // 一次撤销回到 bold+italic+color 状态
        assertTrue(s.undo())
        block = s.article.blocks[BlockId("t")] as TextBlock
        assertEquals(1f, TextStyleOps.styleAt(block, 1).bold, 0.001f)
    }

    @Test
    fun selectAllAcrossMediaAndStreamsAppliesAndDeletesWithSingleUndo() {
        val s = EditorSession(articleWithTwoBlocksAndMedia())
        assertTrue(selectAll(s))
        assertTrue(s.hasSelection())
        // 跨流应用字号：两侧文字块都变，媒体不变
        assertTrue(BuiltInActions.registry.execute(EditorActionIds.SIZE_UP, s))
        assertEquals(1.12f, TextStyleOps.styleAt(s.article.blocks[BlockId("l")] as TextBlock, 1).fontScale, 0.01f)
        assertEquals(1.12f, TextStyleOps.styleAt(s.article.blocks[BlockId("r")] as TextBlock, 1).fontScale, 0.01f)

        // 改为部分跨流/跨媒体选区：从 left 的第 2 个字到 right 的第 3 个字
        s.setSelection(
            CaretPosition(0, StreamId("left"), BlockId("l"), 2, CaretAffinity.UPSTREAM),
            CaretPosition(0, StreamId("right"), BlockId("r"), 3, CaretAffinity.DOWNSTREAM)
        )
        // 删除选区：两侧保留前后缀合并，中间媒体删除；一次撤销整个恢复
        assertTrue(s.deleteSelection())
        assertFalse(s.article.blocks.containsKey(BlockId("m")))
        assertFalse(s.article.mediaPlacements.containsKey(BlockId("m")))
        assertFalse(s.article.blocks.containsKey(BlockId("r")))
        assertEquals("leht", (s.article.blocks[BlockId("l")] as TextBlock).text)
        assertTrue(s.article.validate().isEmpty())
        assertTrue(s.undo())
        assertTrue(s.article.blocks.containsKey(BlockId("m")))
        assertTrue(s.article.blocks.containsKey(BlockId("r")))
        assertEquals("left", (s.article.blocks[BlockId("l")] as TextBlock).text)
    }
}
