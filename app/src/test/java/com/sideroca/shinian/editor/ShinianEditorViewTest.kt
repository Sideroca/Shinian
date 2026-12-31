package com.sideroca.shinian.editor

import android.content.Context
import android.view.View
import android.view.inputmethod.EditorInfo
import com.sideroca.shinian.core.layout.PageHit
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ShinianEditorViewTest {

    private fun context(): Context = org.robolectric.RuntimeEnvironment.getApplication()

    private fun mediaArticle(): Article {
        val mId = BlockId("m")
        return Article(
            id = "a",
            blocks = mapOf(
                mId to MediaBlock(mId, MediaKind.IMAGE),
                BlockId("l") to TextBlock(BlockId("l"), "left")
            ),
            logicalOrder = listOf(BlockId("l"), mId),
            streams = listOf(
                TextStream(StreamId("left"), 0, StreamAnchor(1f, 1f), listOf(BlockId("l"))),
                TextStream(StreamId("right"), 0, StreamAnchor(299f, 1f), emptyList())
            ),
            mediaPlacements = mapOf(mId to MediaPlacement(0, 100f, 0f, 100f, 80f))
        )
    }

    private fun measureAndLayout(v: ShinianEditorView, width: Int = 360) {
        v.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        v.layout(0, 0, v.measuredWidth, v.measuredHeight)
    }

    @Test
    fun imeNewlineCommitsPendingComposingTextBeforeNewline() {
        val t = BlockId("t")
        val v = ShinianEditorView(context())
        v.setArticle(Article(
            id = "ime-newline",
            blocks = mapOf(t to TextBlock(t, "ab")),
            logicalOrder = listOf(t),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(1f, 1f), listOf(t))),
            mediaPlacements = emptyMap()
        ))
        measureAndLayout(v)
        v.session!!.layout(
            com.sideroca.shinian.core.layout.StreamLayoutConfig(
                contentWidth = 300f, baseFontPx = v.baseFontPx,
                lineSpacingExtra = v.lineSpacingExtraPx,
                textMediaGapPx = 3f * 3f, minTextWidth = v.baseFontPx * 0.7f,
                mediaVerticalPad = v.lineSpacingExtraPx
            ),
            AndroidTextMeasurer(android.text.TextPaint().apply { textSize = v.baseFontPx }, v.baseFontPx)
        )
        v.session!!.setSelection(
            com.sideroca.shinian.core.layout.CaretPosition(0, StreamId("main"), t, 2),
            com.sideroca.shinian.core.layout.CaretPosition(0, StreamId("main"), t, 2)
        )
        v.imeSetComposing("ni")
        v.imeNewline()
        val text = (v.currentArticle()!!.blocks[t] as TextBlock).text
        assertEquals("abni\n", text)
    }

    @Test
    fun inputConnectionCommitsTextIntoCurrentStreamAndSupportsUndo() {
        val v = ShinianEditorView(context())
        v.setArticle(mediaArticle())
        measureAndLayout(v)
        val p = v.session!!.layout(
            com.sideroca.shinian.core.layout.StreamLayoutConfig(
                contentWidth = 300f, baseFontPx = v.baseFontPx,
                lineSpacingExtra = v.lineSpacingExtraPx,
                textMediaGapPx = 3f * 3f, minTextWidth = v.baseFontPx * 0.7f,
                mediaVerticalPad = v.lineSpacingExtraPx
            ),
            AndroidTextMeasurer(android.text.TextPaint().apply { textSize = v.baseFontPx }, v.baseFontPx)
        )
        // 通过点击模型命中右区空白，设置完整光标
        val hit = v.session!!.placeCaretAt(p, 250f, 35f)
        assertTrue(hit is PageHit.Caret)
        val ic = v.onCreateInputConnection(EditorInfo())
        assertNotNull(ic)
        ic!!.commitText("你好", 1)
        val article = v.currentArticle()!!
        val right = article.streams.first { it.id == StreamId("right") }
        assertEquals(1, right.blockIds.size)
        val text = (article.blocks[right.blockIds[0]] as TextBlock).text
        assertTrue(text.endsWith("你好"))
        assertTrue(v.undo())
        assertTrue(v.currentArticle()!!.streams.first { it.id == StreamId("right") }.blockIds.isEmpty())
    }
}
