package com.sideroca.shinian.core.edit

import com.sideroca.shinian.core.layout.CaretPosition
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

class MediaDeleteNormalizeTest {
    @Test
    fun deletingOnlyMediaMergesSplitStreamsBackIntoOne() {
        val l = BlockId("l"); val m = BlockId("m"); val r = BlockId("r")
        val a = Article(
            id = "a",
            blocks = mapOf(l to TextBlock(l, "left"), m to MediaBlock(m, MediaKind.IMAGE), r to TextBlock(r, "right")),
            logicalOrder = listOf(l, m, r),
            streams = listOf(
                TextStream(StreamId("left"), 0, StreamAnchor(1f, 1f), listOf(l)),
                TextStream(StreamId("right"), 0, StreamAnchor(299f, 1f), listOf(r))
            ),
            mediaPlacements = mapOf(m to MediaPlacement(0, 100f, 0f, 100f, 80f))
        )
        val s = EditorSession(a, CaretPosition(0, StreamId("right"), r, 0))
        assertTrue(s.deleteBackward())
        // 删除媒体后：被切开的文字块/流合并回原段落，光标映射到原插入点
        assertEquals(1, s.article.streams.size)
        assertEquals(listOf(l), s.article.streams[0].blockIds)
        assertEquals(1, s.article.blocks.size)
        assertEquals("leftright", (s.article.blocks[l] as TextBlock).text)
        assertEquals(l, s.caret!!.blockId)
        assertEquals(4, s.caret!!.offsetInBlock)
        assertEquals(s.article.streams[0].id, s.caret!!.streamId)
        assertTrue(s.article.validate().isEmpty())
    }
}
