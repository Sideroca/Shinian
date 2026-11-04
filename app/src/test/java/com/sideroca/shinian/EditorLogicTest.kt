package com.sideroca.shinian

import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.SpannedString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EditorLogicTest {

    private fun filterAt(destText: String, insert: String, at: Int = destText.length): String {
        val dest = SpannedString(destText)
        val out = AutoSpaceFilter().filter(insert, 0, insert.length, dest, at, at)
        return destText.substring(0, at) + (out?.toString() ?: insert) + destText.substring(at)
    }

    @Test
    fun exclamationGetsLeadingSpace() {
        assertEquals("我 !", filterAt("我", "!"))
        assertEquals("我 ! !", filterAt("我 !", "!"))
        assertEquals("我 ！", filterAt("我", "！"))
    }

    @Test
    fun numbersGetSpacesOnBothSides() {
        var s = filterAt("我", "3")
        s = filterAt(s, "个")
        assertEquals("我 3 个", s)
    }

    @Test
    fun decimalStaysTogether() {
        var s = filterAt("", "3")
        s = filterAt(s, ".")
        s = filterAt(s, "1")
        s = filterAt(s, "4")
        assertEquals("3.14", s)
    }

    @Test
    fun malformedNoteJsonStillReturnsText() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        val json = "{\"t\":\"这段文字不能丢\",\"s\":[[\"B\",0,999]]}"
        val out = RichText.fromJson(app, json, 3f)
        assertEquals("这段文字不能丢", out.toString())
        assertTrue(out.isNotEmpty())
    }

    @Test
    fun plainFallsBackToRawTextInsteadOfEmpty() {
        assertEquals("不是 JSON 的正文", RichText.plain("不是 JSON 的正文"))
        val broken = "{\"t\":\"坏 JSON 也要留下正文\""
        assertTrue(RichText.plain(broken).contains("坏 JSON"))
    }

    @Test
    fun textColorSurvivesJsonRoundTrip() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        val sb = SpannableStringBuilder("拾念")
        val color = 0xFF942C00.toInt()
        sb.setSpan(TextColorSpan(color), 0, 2, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val json = RichText.toJson(sb, 3f)
        val out = RichText.fromJson(app, json, 3f)
        assertEquals("拾念", out.toString())
        val spans = (out as android.text.Spanned).getSpans(0, out.length, TextColorSpan::class.java)
        assertEquals(1, spans.size)
        assertEquals(color, spans[0].color)
    }
}
