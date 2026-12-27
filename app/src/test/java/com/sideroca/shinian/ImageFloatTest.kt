package com.sideroca.shinian

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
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

    @Test
    fun floatPadOnlyGrowsItsTargetLineNotWholeParagraph() {
        val ctx = RuntimeEnvironment.getApplication()
        val et = NoteEditText(ctx)
        val sb = SpannableStringBuilder("第一行\n第二行\n第三行")
        // 第二行最后一个字：偏移 4..7，最后一个字下标 6
        sb.setSpan(FloatPadSpan(200, 6), 6, 7, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        et.setTextProgrammatic(sb)
        et.measure(
            View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(2000, View.MeasureSpec.AT_MOST)
        )
        et.layout(0, 0, 400, 2000)
        val lay = et.layout
        assertTrue(lay.lineCount >= 3)
        val h0 = lay.getLineBottom(0) - lay.getLineTop(0)
        val h1 = lay.getLineBottom(1) - lay.getLineTop(1)
        val h2 = lay.getLineBottom(2) - lay.getLineTop(2)
        assertEquals("第一行和第三行不应被 FloatPadSpan 撑高", h0.toFloat(), h2.toFloat(), 2f)
        assertTrue("目标行应被撑高：h0=$h0 h1=$h1", h1 - h0 > 150)
    }

    @Test
    fun floatImageDrawsOnlyOnFirstTextLine() {
        val ctx = RuntimeEnvironment.getApplication()
        val et = NoteEditText(ctx)
        val sb = SpannableStringBuilder("\uFFFC第一行\n第二行\n第三行\n第四行\n第五行")
        val bmp = Bitmap.createBitmap(80, 240, Bitmap.Config.ARGB_8888)
        val float = FloatImageSpan(0, bmp, "", 80, 240)
        sb.setSpan(float, 0, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        et.setTextProgrammatic(sb)
        et.measure(
            View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(2000, View.MeasureSpec.AT_MOST)
        )
        et.layout(0, 0, 400, 2000)
        val lay = et.layout
        assertTrue("应该有多行", lay.lineCount >= 5)

        var draws = 0
        val canvas = object : Canvas(Bitmap.createBitmap(400, 2000, Bitmap.Config.ARGB_8888)) {
            override fun drawBitmap(bitmap: Bitmap, src: Rect?, dst: Rect, paint: Paint?) {
                draws++
            }
        }
        val paint = Paint()
        for (line in 0 until lay.lineCount) {
            val first = line == 0
            float.drawLeadingMargin(
                canvas, paint, 0, 1,
                lay.getLineTop(line), lay.getLineBaseline(line), lay.getLineBottom(line),
                sb, lay.getLineStart(line), lay.getLineEnd(line), first, lay
            )
        }
        assertEquals("图片应该只在第一行画一次，而不是每行都画", 1, draws)
    }
}
