package com.sideroca.shinian.core.edit

import com.sideroca.shinian.core.layout.CaretPosition
import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.StreamAnchor
import com.sideroca.shinian.core.model.StreamId
import com.sideroca.shinian.core.model.TextBlock
import com.sideroca.shinian.core.model.TextDefaults
import com.sideroca.shinian.core.model.TextSpan
import com.sideroca.shinian.core.model.TextStream
import com.sideroca.shinian.core.model.TextStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 默认状态机：新输入文字套默认字号/透明度，但不冲掉继承来的粗体/字色等字段。 */
class TextDefaultsTest {

    @Test
    fun defaultsApplyToNewTextWithoutWipingInheritedFields() {
        val b = BlockId("b")
        val article = Article(
            id = "a",
            blocks = mapOf(
                b to TextBlock(
                    b, "abcd",
                    spans = listOf(TextSpan(1, 3, TextStyle(fontScale = 1.5f, color = 0xFFCC0000.toInt())))
                )
            ),
            logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(0f, 0f), listOf(b))),
            mediaPlacements = emptyMap()
        )
        val s = EditorSession(article, CaretPosition(0, StreamId("main"), b, 2))
        s.textDefaults = TextDefaults(fontScale = 2f, alpha = 128)
        assertTrue(s.insertText("X"))
        val nb = s.article.blocks[b] as TextBlock
        assertEquals("abXcd", nb.text)
        val st = TextStyleOps.styleAt(nb, 2)
        assertEquals(2f, st.fontScale, 0.01f)          // 默认字号覆盖
        assertEquals(128, st.alpha)                    // 默认透明度覆盖
        assertEquals(0xFFCC0000.toInt(), st.color)     // 继承的字色保留
        // 未插入的区域不受默认影响
        assertEquals(1f, TextStyleOps.styleAt(nb, 0).fontScale, 0.01f)
    }

    @Test
    fun nullDefaultsDoNotOverrideInheritedStyle() {
        val b = BlockId("b")
        val article = Article(
            id = "a",
            blocks = mapOf(
                b to TextBlock(b, "abc", spans = listOf(TextSpan(0, 3, TextStyle(fontScale = 1.5f, alpha = 200))))
            ),
            logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(0f, 0f), listOf(b))),
            mediaPlacements = emptyMap()
        )
        val s = EditorSession(article, CaretPosition(0, StreamId("main"), b, 2))
        s.textDefaults = TextDefaults(fontScale = null, alpha = null)
        assertTrue(s.insertText("d"))
        val st = TextStyleOps.styleAt(s.article.blocks[b] as TextBlock, 2)
        assertEquals(1.5f, st.fontScale, 0.01f)
        assertEquals(200, st.alpha)
    }

    @Test
    fun defaultAppliesWhenTypingIntoEmptyBlock() {
        val b = BlockId("b")
        val article = Article(
            id = "a",
            blocks = mapOf(b to TextBlock(b, "")),
            logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(0f, 0f), listOf(b))),
            mediaPlacements = emptyMap()
        )
        val s = EditorSession(article, CaretPosition(0, StreamId("main"), b, 0))
        s.textDefaults = TextDefaults(fontScale = 1.8f, alpha = 120)
        assertTrue(s.insertText("字"))
        val st = TextStyleOps.styleAt(s.article.blocks[b] as TextBlock, 0)
        assertEquals(1.8f, st.fontScale, 0.01f)
        assertEquals(120, st.alpha)
    }
}
