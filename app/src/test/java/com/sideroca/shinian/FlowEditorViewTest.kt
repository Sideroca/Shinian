package com.sideroca.shinian

import android.graphics.Bitmap
import android.graphics.Canvas
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.view.View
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

}
