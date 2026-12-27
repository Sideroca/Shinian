package com.sideroca.shinian

import android.graphics.Bitmap
import android.graphics.Canvas
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.view.View
import android.view.MotionEvent
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FlowEditorViewTest {

    @Test
    fun measuresAndDrawsMixedTextAndCenteredImageWithoutCrash() {
        val ctx = RuntimeEnvironment.getApplication()
        val view = FlowEditorView(ctx)
        val bmp = Bitmap.createBitmap(80, 160, Bitmap.Config.ARGB_8888)
        val img = RichImageSpan(ctx, bmp, "", 80, Doc.FloatMode.CENTER, 0f)
        val sb = SpannableStringBuilder("\uFFFC第一行文字第二行文字第三行文字")
        sb.setSpan(img, 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        view.setTextProgrammaticForTest(sb)
        val w = 420
        view.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(4000, View.MeasureSpec.AT_MOST)
        )
        assertTrue("宽度应为 420", view.measuredWidth == w)
        assertTrue("高度应该 > 0", view.measuredHeight > 0)
        view.layout(0, 0, w, view.measuredHeight)
        val b = Bitmap.createBitmap(w, view.measuredHeight.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        view.draw(Canvas(b))
    }

    private fun FlowEditorView.setTextProgrammaticForTest(sb: CharSequence) {
        // 避免走 NoteEditText 的扩展；FlowEditorView 继承原生 EditText，直接用 setText
        setText(sb)
    }
    @Test
    fun selectedMediaOnlyDetectsSingleMediaPlaceholder() {
        val ctx = RuntimeEnvironment.getApplication()
        val view = FlowEditorView(ctx)
        val gif = FlowGifSpan("/nonexistent_test.gif", 80, Doc.FloatMode.LEFT, 0f)
        val sb = SpannableStringBuilder("￼")
        sb.setSpan(gif, 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        view.setTextProgrammaticForTest(sb)
        view.setSelection(0, 1)
        assertTrue("只选中媒体占位符应识别为媒体", view.selectedMediaOnly() === gif)
        view.setSelection(0, 0)
        assertTrue("空选区不应识别媒体", view.selectedMediaOnly() == null)
    }

    @Test
    fun viewOwnScrollIsLockedToZero() {
        val ctx = RuntimeEnvironment.getApplication()
        val view = FlowEditorView(ctx)
        view.scrollTo(0, 300)
        assertTrue("FlowEditorView 不能有自己的内部滚动", view.scrollY == 0)
    }

    @Test
    fun tapRightOfTallFloatingMediaPlacesCaretInSideArea() {
        val ctx = RuntimeEnvironment.getApplication()
        val view = FlowEditorView(ctx)
        val bmp = Bitmap.createBitmap(80, 160, Bitmap.Config.ARGB_8888)
        val img = RichImageSpan(ctx, bmp, "", 80, Doc.FloatMode.LEFT, 0f)
        val sb = SpannableStringBuilder("￼")
        sb.setSpan(img, 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        view.setTextProgrammaticForTest(sb)
        val w = 420
        view.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(3000, View.MeasureSpec.AT_MOST)
        )
        view.layout(0, 0, w, view.measuredHeight)
        val down = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, 300f, 100f, 0)
        val up = MotionEvent.obtain(0L, 20L, MotionEvent.ACTION_UP, 300f, 100f, 0)
        view.onTouchEvent(down)
        view.onTouchEvent(up)
        down.recycle(); up.recycle()
        val t = view.text!!
        assertTrue("点在浮动图右侧空区应补行并留下光标", t.toString().contains("\n"))
        assertTrue("光标应在补行后的末尾", (view.selectionStart.coerceAtLeast(view.selectionEnd)) == t.length)
    }

    @Test
    fun tapFloatingMediaHitsElement() {
        val ctx = RuntimeEnvironment.getApplication()
        val view = FlowEditorView(ctx)
        val bmp = Bitmap.createBitmap(80, 160, Bitmap.Config.ARGB_8888)
        val img = RichImageSpan(ctx, bmp, "", 80, Doc.FloatMode.LEFT, 0f)
        val sb = SpannableStringBuilder("￼")
        sb.setSpan(img, 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        view.setTextProgrammaticForTest(sb)
        val w = 420
        view.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(3000, View.MeasureSpec.AT_MOST)
        )
        view.layout(0, 0, w, view.measuredHeight)
        var tapped: FlowElementSpan? = null
        view.onElementTap = { tapped = it }
        val down = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, 40f, 80f, 0)
        val up = MotionEvent.obtain(0L, 20L, MotionEvent.ACTION_UP, 40f, 80f, 0)
        view.onTouchEvent(down)
        view.onTouchEvent(up)
        down.recycle(); up.recycle()
        assertTrue("点浮动媒体中下部应命中媒体元素", tapped === img)
    }

}
