package com.sideroca.shinian.core.edit

import com.sideroca.shinian.core.layout.CaretPosition
import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.InlineObject
import com.sideroca.shinian.core.model.StreamAnchor
import com.sideroca.shinian.core.model.StreamId
import com.sideroca.shinian.core.model.TextBlock
import com.sideroca.shinian.core.model.TextStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InlineObjectEditTest {
    private fun session(): EditorSession {
        val b = BlockId("t0"); val o = BlockId("o1")
        val a = Article(
            id = "a",
            blocks = mapOf(
                b to TextBlock(
                    b, "h\uE000o",
                    objects = listOf(InlineObject(o, 1, 2, 60f, -12f, 3f, "fold", mapOf("hidden" to "ell", "title" to "T")))
                )
            ),
            logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(0f, 0f), listOf(b))),
            mediaPlacements = emptyMap()
        )
        return EditorSession(a, CaretPosition(0, StreamId("main"), b, 0))
    }

    @Test
    fun updateObjectAndExpandFoldPreserveUndo() {
        val s = session()
        assertTrue(s.updateInlineObject(BlockId("t0"), BlockId("o1")) {
            it.copy(payload = it.payload + ("title" to "新标题"), width = 70f)
        })
        val obj = (s.article.blocks[BlockId("t0")] as TextBlock).objects.single()
        assertEquals("新标题", obj.payload["title"])
        assertEquals(70f, obj.width, 0.01f)

        assertTrue(s.expandFold(BlockId("t0"), BlockId("o1")))
        val expanded = s.article.blocks[BlockId("t0")] as TextBlock
        assertEquals("hello", expanded.text)
        assertTrue(expanded.objects.isEmpty())
        assertEquals(4, s.caret!!.offsetInBlock)
        assertTrue(s.undo())
        assertTrue((s.article.blocks[BlockId("t0")] as TextBlock).objects.isNotEmpty())
        assertTrue(s.undo())
        assertEquals("T", (s.article.blocks[BlockId("t0")] as TextBlock).objects.single().payload["title"])
    }
}
