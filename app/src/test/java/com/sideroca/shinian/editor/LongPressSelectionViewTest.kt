package com.sideroca.shinian.editor

import android.content.Context
import android.graphics.Typeface
import android.os.SystemClock
import android.text.TextPaint
import android.view.MotionEvent
import android.view.View
import com.sideroca.shinian.core.layout.CaretPosition
import com.sideroca.shinian.core.layout.StreamLayoutConfig
import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.InlineObject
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
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/** 长按软换行行首/跨行词：选区两端必须落在当前视觉行（不能被边界槽解析到上一行末尾/下一行行首）。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LongPressSelectionViewTest {

    private fun context(): Context = org.robolectric.RuntimeEnvironment.getApplication()

    private fun measureAndLayout(v: ShinianEditorView, widthPx: Int) {
        v.measure(
            View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        v.layout(0, 0, v.measuredWidth, v.measuredHeight)
    }

    @Test
    fun longPressAtWrappedLineStartKeepsSelectionEndpointsOnThatLine() {
        val app = context()
        val d = app.resources.displayMetrics.density
        val v = ShinianEditorView(app)
        // 左右 padding 共 40dp，留 90dp 内容宽；用 3 个行内对象（每个约 0.6 内容宽）强制换成 3 行，
        // 不依赖 Robolectric LEGACY 图形下 Paint.measureText 的文本宽度。
        val widthPx = ((40f + 90f) * d).toInt().coerceAtLeast(60)
        val contentW = 90f * d
        val objW = contentW * 0.6f
        val placeholder = '\uE004'
        val text = "$placeholder$placeholder$placeholder"
        val b = BlockId("b")
        val block = TextBlock(
            id = b,
            text = text,
            objects = (0..2).map { i ->
                InlineObject(
                    id = BlockId("o$i"), start = i, end = i + 1, kind = "object",
                    width = objW, ascent = -v.baseFontPx, descent = v.baseFontPx * 0.3f
                )
            }
        )
        val article = Article(
            id = "a",
            blocks = mapOf(b to block),
            logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(0f, 0f), listOf(b))),
            mediaPlacements = emptyMap()
        )
        v.setArticle(article)
        measureAndLayout(v, widthPx)
        val s = v.session!!

        val cfg = StreamLayoutConfig(
            contentWidth = v.contentWidthForMedia(),
            baseFontPx = v.baseFontPx,
            lineSpacingMultiplier = v.lineSpacingMultiplier,
            lineSpacingExtra = v.lineSpacingExtraPx,
            textMediaGapPx = 3f * d,
            minTextWidth = v.baseFontPx * 0.7f,
            mediaVerticalPad = v.lineSpacingExtraPx,
            punctuationHangEnabled = true
        )
        val measurer = AndroidTextMeasurer(TextPaint().apply {
            typeface = Typeface.DEFAULT
            textSize = v.baseFontPx
        }, v.baseFontPx)
        val page = s.layout(cfg, measurer)
        val lines = page.stream(StreamId("main"))!!.lines
        assertEquals("3 个对象应各占一行", 3, lines.size)
        val line = lines[1]
        assertEquals(1, line.startOffset)
        assertEquals(2, line.endOffset)

        // 长按第二行行首对象的左半边 → offset=1（同时是上一行 endOffset 的软换行边界）。
        val g = line.glyphs.first()
        val lx = g.x + g.width * 0.2f
        val ly = line.y + line.height * 0.5f
        val now = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, v.paddingLeft + lx, v.paddingTop + ly, 0)
        assertTrue(v.onTouchEvent(down))
        down.recycle()
        ShadowLooper.idleMainLooper(400, TimeUnit.MILLISECONDS)

        assertTrue("长按应产生选区", s.hasSelection())
        val range = s.selectedTextRanges().single()
        assertEquals(1, range.start)
        assertEquals(2, range.end)

        val anchor = s.selectionAnchor as CaretPosition
        val focus = s.caret as CaretPosition
        assertEquals("起点行提示应指向当前视觉行", line.rowIndex, anchor.rowHint)
        assertEquals("终点行提示应指向当前视觉行", line.rowIndex, focus.rowHint)
        val ga = page.resolveCaret(anchor)
        val gb = page.resolveCaret(focus)
        assertNotNull(ga)
        assertNotNull(gb)
        assertEquals("起点手柄不能跑到上一行末尾", line.rowIndex, ga!!.rowIndex)
        assertEquals("终点手柄不能跑到下一行行首", line.rowIndex, gb!!.rowIndex)
        assertTrue(ga.x >= line.x0 - 0.01f && ga.x <= line.x1 + 0.01f)
        assertTrue(gb.x >= line.x0 - 0.01f && gb.x <= line.x1 + 0.01f)
    }
}
