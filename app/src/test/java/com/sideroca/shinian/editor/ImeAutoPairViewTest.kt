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

/** 真机 IME 路径：commitText / setComposingText / finishComposingText / setSelection 都应让括号配对并居中。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ImeAutoPairViewTest {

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

    private fun blockText(s: EditorSession): String =
        (s.article.blocks[BlockId("b")] as TextBlock).text

    @Test
    fun commitOpeningBracketsAndQuotesPairsAndCentersInMiddle() {
        for (open in listOf('(', '（', '[', '【', '{', '《', '「', '“', '"', '\'')) {
            val (v, s) = viewWith("ab", 1)
            val ic = v.onCreateInputConnection(EditorInfo())!!
            ic.commitText(open.toString(), 1)
            val close = com.sideroca.shinian.core.edit.AutoPairRules.closingFor(open)!!
            assertEquals("a${open}${close}b", blockText(s))
            assertEquals("提交 $open 后光标应在括号中间", 2, s.caret!!.offsetInBlock)
        }
    }

    @Test
    fun commitCompletePairFromImeCentersWithoutDoubling() {
        // IME 自己提交完整成对文本（默认 newCursorPosition=1/0）→ 不重复补对，光标放中间。
        val (v1, s1) = viewWith("ab", 1)
        v1.onCreateInputConnection(EditorInfo())!!.commitText("（）", 1)
        assertEquals("a（）b", blockText(s1))
        assertEquals(2, s1.caret!!.offsetInBlock)

        val (v2, s2) = viewWith("ab", 1)
        v2.onCreateInputConnection(EditorInfo())!!.commitText("()", 0)
        assertEquals("a()b", blockText(s2))
        assertEquals(2, s2.caret!!.offsetInBlock)
    }

    @Test
    fun composingBracketFinishesAsCenteredPair() {
        val (v, s) = viewWith("ab", 1)
        val ic = v.onCreateInputConnection(EditorInfo())!!
        ic.setComposingText("（", 1)
        ic.finishComposingText()
        assertEquals("a（）b", blockText(s))
        assertEquals(2, s.caret!!.offsetInBlock)
    }

    @Test
    fun composingBracketThenCommitDoesNotDuplicatePair() {
        val (v, s) = viewWith("ab", 1)
        val ic = v.onCreateInputConnection(EditorInfo())!!
        ic.setComposingText("（", 1)
        ic.commitText("（", 1)
        assertEquals("a（）b", blockText(s))
        assertEquals(2, s.caret!!.offsetInBlock)
    }

    @Test
    fun openingBracketReplacesSelectionAndCenters() {
        val (v, s) = viewWith("abcd", 0)
        s.setSelection(
            CaretPosition(0, StreamId("main"), BlockId("b"), 1),
            CaretPosition(0, StreamId("main"), BlockId("b"), 3)
        )
        val ic = v.onCreateInputConnection(EditorInfo())!!
        ic.commitText("（", 1)
        assertEquals("a（）d", blockText(s))
        assertEquals(2, s.caret!!.offsetInBlock)
        assertTrue(!s.hasSelection())
    }

    @Test
    fun virtualCaretCommitMaterializesPairAndCenters() {
        val v = ShinianEditorView(context())
        val sid = StreamId("main")
        val s = EditorSession(
            article("ab"),
            CaretPosition(0, sid, null, 0, virtualY = 0f, virtualRowIndex = 0)
        )
        v.attachSession(s)
        measureAndLayout(v)
        val ic = v.onCreateInputConnection(EditorInfo())!!
        ic.commitText("（", 1)
        // #36 修复后：同行已有文字流的虚拟光标转行尾真实光标并复用原流，不再为空白点击另建窄列/新块
        assertEquals(3, s.caret!!.offsetInBlock)
        val b = s.article.blocks.values.filterIsInstance<TextBlock>().first()
        assertEquals("ab（）", b.text)
        assertEquals(b.id, s.caret!!.blockId)
    }

    @Test
    fun imeSetSelectionMovesCaretWithinBlockAndIgnoresOutOfRange() {
        val (v, s) = viewWith("abcd", 4)
        val ic = v.onCreateInputConnection(EditorInfo())!!
        assertTrue(ic.setSelection(2, 2))
        assertEquals(2, s.caret!!.offsetInBlock)
        assertTrue(ic.setSelection(1, 3))
        assertTrue(s.hasSelection())
        assertEquals("bc", s.selectedTextForCopy())
        // 越界偏移忽略（连接仍有效，返回 true），不能把光标带跑
        assertTrue(ic.setSelection(0, 99))
        assertEquals("bc", s.selectedTextForCopy())
    }

    @Test
    fun commitNotifiesCallbacksAndKeepsCaretInMiddle() {
        val (v, s) = viewWith("ab", 1)
        var articleChanged = 0
        var caretChanged = 0
        v.onArticleChanged = { articleChanged++ }
        v.onCaretChanged = { caretChanged++ }
        v.onCreateInputConnection(EditorInfo())!!.commitText("（", 1)
        assertTrue(articleChanged >= 1)
        assertTrue(caretChanged >= 1)
        assertEquals(2, s.caret!!.offsetInBlock)
        assertEquals("a（）b", blockText(s))
    }
}
