package com.sideroca.shinian

import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.SpannedString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** 这一轮「输入手感 / 引用 / 长横线 / 图旁排」的边界测试。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EditorBehaviorTest {

    private fun filterAt(destText: String, insert: String, at: Int = destText.length): String {
        val dest = SpannedString(destText)
        val out = AutoSpaceFilter().filter(insert, 0, insert.length, dest, at, at)
        return destText.substring(0, at) + (out?.toString() ?: insert) + destText.substring(at)
    }

    @Test
    fun consecutiveExclamationsEachGetSpace() {
        assertEquals("我 ! !", filterAt("我", "!!"))
        assertEquals("我 ! ! !", filterAt("我", "!!!"))
        // 行首不硬塞空格
        assertEquals("!", filterAt("", "!"))
    }

    @Test
    fun pasteExclamationInsideSentence() {
        assertEquals("我 ! 好", filterAt("我", "! 好"))
    }

    @Test
    fun numbersAroundChineseAndDecimal() {
        assertEquals("我 3 个", filterAt(filterAt("我", "3"), "个"))
        assertEquals("我 3.14 个", filterAt(filterAt(filterAt(filterAt(filterAt("我", "3"), "."), "1"), "4"), "个"))
        assertEquals("3.14", filterAt(filterAt(filterAt("", "3"), "."), "14"))
    }

    @Test
    fun longPasteIsNotAutoSpaced() {
        // 粘贴 AI 文本时不应该套用“数字两边加空格”
        val long = "2026年3月14日，版本1.5.4"
        assertEquals(long, filterAt("", long))
    }

    @Test
    fun dividerThreeClicksFillExactlyOneScreen() {
        val cols = 30
        assertEquals(10, DividerMath.unit(cols))
        var have = 0
        repeat(3) { have += DividerMath.addCount(have, cols) }
        assertEquals(cols, have)
        assertEquals(0, DividerMath.addCount(have, cols))
    }

    @Test
    fun dividerHandlesRemainderAndNeverOverflows() {
        for (cols in 6..80) {
            var have = 0
            repeat(4) {
                have += DividerMath.addCount(have, cols)
                assertTrue("cols=$cols have=$have", have <= cols)
            }
            assertEquals("cols=$cols", cols, have)
        }
    }

    @Test
    fun quoteRoundTripKeepsOneBarAndGrayText() {
        val ctx = RuntimeEnvironment.getApplication()
        val sb = SpannableStringBuilder("引用的一段话")
        sb.setSpan(QuoteBarSpan(4, RichText.QUOTE_BAR), 0, 6, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        sb.setSpan(QuoteTextSpan(), 0, 6, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE or (0xFF shl 16))
        val json = RichText.toJson(sb, 2f)
        assertTrue(json.contains("\"Q\""))
        val out = RichText.fromJson(ctx, json, 2f) as Spanned
        assertEquals("引用的一段话", out.toString())
        assertEquals(1, out.getSpans(0, 6, QuoteBarSpan::class.java).size)
        assertEquals(1, out.getSpans(0, 6, QuoteTextSpan::class.java).size)
    }

    @Test
    fun paragraphSizeHintSurvivesJson() {
        val ctx = RuntimeEnvironment.getApplication()
        val sb = SpannableStringBuilder("一行字\n")
        sb.setSpan(ParagraphSizeHintSpan(1.4f), 3, 4, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val json = RichText.toJson(sb, 2f)
        assertTrue(json.contains("\"PS\""))
        val out = RichText.fromJson(ctx, json, 2f) as Spanned
        val hint = out.getSpans(3, 4, ParagraphSizeHintSpan::class.java).firstOrNull()
        assertTrue(hint != null)
        assertEquals(1.4f, hint!!.size, 0.001f)
    }

    @Test
    fun noteEditTextRemembersRealSelectionAfterCollapse() {
        val ctx = RuntimeEnvironment.getApplication()
        Settings.init(ctx)
        val et = NoteEditText(ctx)
        et.setTextProgrammatic("一二三四五六")
        et.setSelection(2, 5)
        // 模拟点格式栏后系统把选区收成一个点
        et.setSelection(3)
        val remembered = et.lastRealSelection()
        assertTrue(remembered != null)
        assertEquals(2, remembered!!.first)
        assertEquals(5, remembered.second)
    }

    @Test
    fun validEmptyJsonIsNotTreatedAsFormatError() {
        val ctx = RuntimeEnvironment.getApplication()
        val parsed = RichText.fromJsonOrNull(ctx, "{\"t\":\"\",\"s\":[]}", 2f)
        assertTrue("合法空正文不应判成解析失败", parsed != null)
        assertEquals(0, parsed!!.length)
        assertTrue(RichText.fromJsonOrNull(ctx, "not a json", 2f) == null)
        assertEquals(0, RichText.fromJsonOrNull(ctx, "", 2f)!!.length)
    }

    @Test
    fun formatRowInflatesAndUnderlineSerializes() {
        val ctx = RuntimeEnvironment.getApplication()
        Settings.init(ctx)
        val themed = android.view.ContextThemeWrapper(ctx, R.style.Theme_Shinian)
        val view = android.view.LayoutInflater.from(themed).inflate(R.layout.activity_edit, null)
        assertTrue(view.findViewById<FormatRow>(R.id.fmtRow) != null)

        val sb = SpannableStringBuilder("下划线")
        sb.setSpan(UnderlineGapSpan(), 0, 3, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val json = RichText.toJson(sb, 2f)
        assertTrue(json.contains("\"U\""))
        val out = RichText.fromJson(ctx, json, 2f) as Spanned
        assertEquals(1, out.getSpans(0, 3, UnderlineGapSpan::class.java).size)
    }

    @Test
    fun geminiBlockquoteMarkersAreRemovedPerLine() {
        val src = "> 第一句\n> 第二句\n>> 嵌套\n普通一行"
        val out = Cleanup.applyToString(src, listOf(Cleanup.geminiQuote()))
        assertEquals("第一句\n第二句\n嵌套\n普通一行", out)
    }

    @Test
    fun aiCleanupNormalizesInvisibleSpacesAndMarkdown() {
        val src = "> 2026\u00A0年\u200B， **重点**\n> 下一行   "
        val out = Cleanup.applyToString(src, Cleanup.aiPaste())
        assertEquals("2026 年， **重点**\n下一行", out)
        // Markdown 是单独一组规则，不能和 AI 清理混在一起误删代码
        val md = Cleanup.applyToString("## 标题\n**粗** `code`", Cleanup.markdown())
        assertEquals("标题\n粗 code", md)
    }

    @Test
    fun cleanupCountMatchesActualChanges() {
        val src = "> 一\n> 二\n> 三"
        assertEquals(3, Cleanup.count(src, listOf(Cleanup.geminiQuote())))
        assertEquals(0, Cleanup.count("没有引用", listOf(Cleanup.geminiQuote())))
    }

    @Test
    fun floatFitKeepsOnlyLinesInsideImageHeight() {
        val bottoms = mapOf(0 to 40f, 1 to 80f, 2 to 120f, 3 to 160f)
        assertEquals(1, FloatFit.lastFitLine(0, 4, 0f, 100f) { bottoms[it] ?: 0f })
        assertEquals(0, FloatFit.lastFitLine(0, 4, 0f, 40f) { bottoms[it] ?: 0f })
        assertEquals(2, FloatFit.lastFitLine(0, 4, 0f, 130f) { bottoms[it] ?: 0f })
        // 图片高度为 0 时至少保留第一行，不能把整段吞掉
        assertEquals(0, FloatFit.lastFitLine(0, 4, 0f, 0f) { bottoms[it] ?: 0f })
    }
    @Test
    fun zeroWidthCleanupCoversAllFormatCharsAndTidySpacesKeepsSingleSpace() {
        val src = "a\u2060b\u00ADc\u202Ad\u200Be\u034Ff"
        val out = Cleanup.applyToString(src, listOf(Cleanup.zeroWidth()))
        assertEquals("abcdef", out)
        assertEquals("a b\nc", Cleanup.applyToString("a  b   \nc", Cleanup.tidySpaces()))
        assertEquals("a b", Cleanup.applyToString("a b", Cleanup.tidySpaces()))
    }

}
