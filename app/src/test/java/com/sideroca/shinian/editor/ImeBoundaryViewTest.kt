package com.sideroca.shinian.editor

import android.content.Context
import android.view.View
import android.view.inputmethod.EditorInfo
import com.sideroca.shinian.core.edit.EditorSession
import com.sideroca.shinian.core.layout.CaretAffinity
import com.sideroca.shinian.core.layout.CaretPosition
import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.StreamAnchor
import com.sideroca.shinian.core.model.StreamId
import com.sideroca.shinian.core.model.TextBlock
import com.sideroca.shinian.core.model.TextStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** IME 边界：UTF-16 代理对删除、选区删除、composing 缓冲区与前后文查询。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ImeBoundaryViewTest {
    private fun context(): Context = org.robolectric.RuntimeEnvironment.getApplication()

    private fun article(text: String): Article {
        val b = BlockId("b")
        return Article(
            id = "a",
            blocks = mapOf(b to TextBlock(b, text)),
            logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(0f, 0f), listOf(b))),
            mediaPlacements = emptyMap()
        )
    }

    private fun measureAndLayout(v: ShinianEditorView) {
        v.measure(
            View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        v.layout(0, 0, v.measuredWidth, v.measuredHeight)
    }

    private fun viewWith(text: String, caretAt: Int): Pair<ShinianEditorView, EditorSession> {
        val v = ShinianEditorView(context())
        val s = EditorSession(
            article(text),
            CaretPosition(0, StreamId("main"), BlockId("b"), caretAt, CaretAffinity.DOWNSTREAM)
        )
        v.attachSession(s)
        measureAndLayout(v)
        return v to s
    }

    private fun text(s: EditorSession): String = (s.article.blocks[BlockId("b")] as TextBlock).text

    @Test
    fun deleteSurroundingTextRemovesWholeSurrogatePairBothDirections() {
        // 向后删：光标在 emoji 之后，IME 传 2 个 UTF-16 码元
        val (vBack, sBack) = viewWith("a\uD83D\uDE00b", 3)
        val icBack = vBack.onCreateInputConnection(EditorInfo())!!
        icBack.deleteSurroundingText(2, 0)
        assertEquals("ab", text(sBack))
        assertEquals(1, sBack.caret!!.offsetInBlock)

        // 向前删：光标在 emoji 之前，IME 传 1 个 UTF-16 码元也应删掉整个 emoji
        val (vFwd, sFwd) = viewWith("a\uD83D\uDE00b", 1)
        val icFwd = vFwd.onCreateInputConnection(EditorInfo())!!
        icFwd.deleteSurroundingText(0, 1)
        assertEquals("ab", text(sFwd))
        assertEquals(1, sFwd.caret!!.offsetInBlock)
    }

    @Test
    fun deleteSurroundingTextWithSelectionDeletesSelectionNotAdjacentChar() {
        val (v, s) = viewWith("abcde", 0)
        val ic = v.onCreateInputConnection(EditorInfo())!!
        assertTrue(ic.setSelection(1, 3))
        assertTrue(s.hasSelection())
        assertEquals("bc", s.selectedTextForCopy())
        ic.deleteSurroundingText(1, 0)
        assertEquals("ade", text(s))
        assertEquals(1, s.caret!!.offsetInBlock)
        assertTrue("删除选区后不应再有选区", !s.hasSelection())
    }

    @Test
    fun composingBufferHandlesBackspaceAndTextQueries() {
        val (v, s) = viewWith("ab", 1)
        val ic = v.onCreateInputConnection(EditorInfo())!!
        ic.setComposingText("你好", 1)
        // IME 查询光标前文应包含 composing 文本
        assertTrue(ic.getTextBeforeCursor(10, 0).toString().endsWith("a你好"))
        assertEquals("b", ic.getTextAfterCursor(10, 0).toString())
        // 退格先削 composing 尾部，不动正文
        ic.deleteSurroundingText(1, 0)
        assertEquals("ab", text(s))
        assertTrue(ic.getTextBeforeCursor(10, 0).toString().endsWith("a你"))
        ic.deleteSurroundingTextInCodePoints(1, 0)
        assertEquals("ab", text(s))
        assertEquals("a", ic.getTextBeforeCursor(10, 0).toString())
        ic.finishComposingText()
        assertEquals("ab", text(s))
        assertEquals(1, s.caret!!.offsetInBlock)

        // 重新 composing 后 finish 提交
        ic.setComposingText("你", 1)
        ic.finishComposingText()
        assertEquals("a你b", text(s))
        assertEquals(2, s.caret!!.offsetInBlock)
    }

    @Test
    fun setSelectionOutOfRangeKeepsConnectionAliveAndSelection() {
        val (v, s) = viewWith("abcd", 0)
        val ic = v.onCreateInputConnection(EditorInfo())!!
        assertTrue(ic.setSelection(1, 3))
        assertEquals("bc", s.selectedTextForCopy())
        // 越界忽略，连接仍有效
        assertTrue(ic.setSelection(0, 99))
        assertEquals("bc", s.selectedTextForCopy())
        assertTrue(ic.setSelection(2, 2))
        assertTrue(!s.hasSelection())
        assertEquals(2, s.caret!!.offsetInBlock)
        assertNotNull(v.debugPageForTest())
    }
}
