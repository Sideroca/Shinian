package com.sideroca.shinian

import android.graphics.Bitmap
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.view.View
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ImageFloatTest {

    @Test
    fun collapsedFloatImageDoesNotPushTextDown() {
        val ctx = RuntimeEnvironment.getApplication()
        val et = NoteEditText(ctx)
        val bmp = Bitmap.createBitmap(100, 300, Bitmap.Config.ARGB_8888)
        val sb = SpannableStringBuilder("\n\uFFFC第一行文字第二行文字第三行")
        val img = RichImageSpan(ctx, bmp, "", 100, Doc.FloatMode.LEFT, 0f)
        img.collapsed = true
        sb.setSpan(img, 1, 2, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val float = FloatImageSpan(1, bmp, "", 100, 30)
        sb.setSpan(float, 1, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        et.setTextProgrammatic(sb)

        val w = 420
        et.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(1200, View.MeasureSpec.AT_MOST)
        )
        et.layout(0, 0, w, 1200)
        val lay = et.layout
        // 图片和第一行正文在同一行，且这一行文字从图片右边开始
        assertEquals(lay.getLineForOffset(1), lay.getLineForOffset(2))
        assertTrue(lay.getLineRight(lay.getLineForOffset(2)) <= w - 100 + 2)
    }
}
