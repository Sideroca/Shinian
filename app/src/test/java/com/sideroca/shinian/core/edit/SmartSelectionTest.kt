package com.sideroca.shinian.core.edit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartSelectionTest {

    private fun pick(text: String, at: Int, seg: WordSegmenter? = null): SmartSelection.Selection? =
        SmartSelection.rangeAt(text, at, seg)

    @Test
    fun selectsWholeUrlEmailAndPhone() {
        val urlText = "看 https://example.com/a?x=1 好"
        val url = pick(urlText, urlText.indexOf("example"))
        assertNotNull(url)
        assertEquals("https://example.com/a?x=1", urlText.substring(url!!.start, url.end))
        assertEquals("url", url.kind)

        val mailText = "联系 a.b@example.com 谢谢"
        val mail = pick(mailText, mailText.indexOf("example"))
        assertEquals("a.b@example.com", mailText.substring(mail!!.start, mail.end))
        assertEquals("email", mail.kind)

        val phoneText = "电话 13800138000 哦"
        val phone = pick(phoneText, phoneText.indexOf("1380"))
        assertEquals("13800138000", phoneText.substring(phone!!.start, phone.end))
        assertEquals("phone", phone.kind)
    }

    @Test
    fun trimsTrailingPunctuationOnUrl() {
        val text = "访问 www.example.com。后面"
        val sel = pick(text, text.indexOf("example"))!!
        assertEquals("www.example.com", text.substring(sel.start, sel.end))
        val text2 = "see https://example.com/abc?x=1. next"
        val sel2 = pick(text2, text2.indexOf("example"))!!
        assertEquals("https://example.com/abc?x=1", text2.substring(sel2.start, sel2.end))
    }

    @Test
    fun cjkUsesSegmenterWordInsteadOfSingleChar() {
        val text = "你好世界"
        val fake = WordSegmenter { _, offset -> if (offset < 2) 0 to 2 else 2 to 4 }
        val sel = pick(text, 1, fake)!!
        assertEquals(0, sel.start)
        assertEquals(2, sel.end)
        // 没有分词器时回退旧的单字逻辑
        val plain = pick(text, 1)!!
        assertEquals(1, plain.start)
        assertEquals(2, plain.end)
    }

    @Test
    fun personNameHeuristics() {
        val zh = "我叫张三，你好"
        val p = pick(zh, zh.indexOf('三'))!!
        assertEquals("张三", zh.substring(p.start, p.end))
        assertEquals("person", p.kind)
        val zh2 = "李明先生说"
        val p2 = pick(zh2, zh2.indexOf('明'))!!
        assertEquals("李明", zh2.substring(p2.start, p2.end))
        val en = "hello John Smith bye"
        val pe = pick(en, en.indexOf("Smith"))!!
        assertEquals("John Smith", en.substring(pe.start, pe.end))
        // 普通词不能被误判成人名
        val normal = "我很高兴地说"
        val pn = pick(normal, normal.indexOf('高'))
        assertEquals("word", pn?.kind)
    }

    @Test
    fun sentenceAndParagraphRanges() {
        val text = "你好世界。下一句"
        assertEquals(0 to 5, SmartSelection.sentenceRange(text, 2))
        assertEquals(0 to 8, SmartSelection.paragraphRange(text, 2))
        val multi = "第一段\n第二段"
        assertEquals(0 to 3, SmartSelection.paragraphRange(multi, 1))
        assertEquals(4 to 7, SmartSelection.paragraphRange(multi, 5))
    }

    @Test
    fun expandGoesWordToParagraphThenWholeBlock() {
        val text = "第一段文字\n第二段文字"
        val word = 1 to 3
        val para = SmartSelection.expand(text, word.first, word.second, null)
        assertEquals(0 to 5, para)
        val whole = SmartSelection.expand(text, para!!.first, para.second, null)
        assertEquals(0 to text.length, whole)
        assertNull(SmartSelection.expand(text, whole!!.first, whole.second, null))
    }

    @Test
    fun longUrlAcrossVisualLinesSelectsOnlyFingerLinePart() {
        val url = "https://example.com/" + "a".repeat(80)
        // 软换行：每行 20 字符，URL 横跨 5 个视觉行。
        val line2Start = 20
        val line2End = 40
        val sel = SmartSelection.rangeAtInLine(url, 25, line2Start, line2End)!!
        assertTrue("不能选到别的行", sel.start >= line2Start && sel.end <= line2End)
        assertTrue("必须包含手指位置", sel.start <= 25 && 25 < sel.end)
        assertTrue("长度不超过 40", sel.end - sel.start <= SmartSelection.DEFAULT_LONG_PRESS_MAX_CHARS)
        assertEquals(url.substring(line2Start, line2End), url.substring(sel.start, sel.end))
    }

    @Test
    fun longUrlAcrossLinesWithWholeUrlSegmenterAlsoDegrades() {
        val text = "前缀 " + "https://example.com/" + "b".repeat(60)
        val whole = object : WordSegmenter {
            override fun wordAt(text: String, offset: Int): Pair<Int, Int> = 0 to text.length
        }
        val lineStart = 10
        val lineEnd = 30
        val sel = SmartSelection.rangeAtInLine(text, 18, lineStart, lineEnd, whole)!!
        assertTrue(sel.start >= lineStart && sel.end <= lineEnd)
        assertTrue(sel.start <= 18 && 18 < sel.end)
        assertTrue(sel.end - sel.start <= SmartSelection.DEFAULT_LONG_PRESS_MAX_CHARS)
    }

    @Test
    fun overlongSingleLineSelectionIsCappedNearFinger() {
        val text = "a".repeat(100)
        val sel = SmartSelection.rangeAtInLine(text, 50, 0, text.length)!!
        assertTrue(sel.end - sel.start <= SmartSelection.DEFAULT_LONG_PRESS_MAX_CHARS)
        assertTrue(sel.start <= 50 && 50 < sel.end)
        assertTrue(sel.start >= 0 && sel.end <= text.length)
    }

    @Test
    fun shortSelectionWithinLineStaysUnchanged() {
        val text = "你好世界"
        val fake = WordSegmenter { _, offset -> if (offset < 2) 0 to 2 else 2 to 4 }
        val sel = SmartSelection.rangeAtInLine(text, 1, 0, 4, fake)!!
        assertEquals(0, sel.start)
        assertEquals(2, sel.end)
        assertEquals("word", sel.kind)

        val urlText = "看 https://example.com/a?x=1 好"
        val urlSel = SmartSelection.rangeAtInLine(urlText, urlText.indexOf("example"), 0, urlText.length)!!
        assertEquals("url", urlSel.kind)
        assertEquals("https://example.com/a?x=1", urlText.substring(urlSel.start, urlSel.end))
    }

    @Test
    fun selectionNotOverlappingCurrentLineFallsBackToFingerWord() {
        val text = "aaa bbb ccc"
        val fake = WordSegmenter { _, offset -> 8 to 11 }
        val sel = SmartSelection.clampToLine(
            text,
            SmartSelection.Selection(0, 3, "url"),
            9, 8, 11, fake
        )
        assertEquals(8, sel.start)
        assertEquals(11, sel.end)
    }
}
