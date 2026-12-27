package com.sideroca.shinian

import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.RelativeSizeSpan
import android.text.style.ReplacementSpan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.max

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FlowLayoutTest {

    /** 等宽假字体：每字 10px，基准 ascent=-10 / descent=4；RelativeSizeSpan 会缩放。 */
    private class FakeMeasurer :
        FlowLayout.FlowMeasurer {
        override fun measure(text: Spanned, from: Int, to: Int): FlowLayout.Measured {
            var scale = 1f
            val spans = text.getSpans(from, to, RelativeSizeSpan::class.java)
            if (spans.isNotEmpty()) scale = spans[0].sizeChange
            return FlowLayout.Measured(
                width = 10f * (to - from) * scale,
                ascent = -10f * scale,
                descent = 4f * scale
            )
        }

        override fun measureReplacement(
            text: Spanned, span: ReplacementSpan, start: Int, end: Int
        ): FlowLayout.Measured = FlowLayout.Measured(40f, -20f, 20f, span)

        override fun base(): FlowLayout.Measured = FlowLayout.Measured(0f, -10f, 4f)
    }

    private class FakeElement(
        var w: Float,
        var h: Float,
        var mode: String = Doc.FloatMode.INLINE
    ) : FlowElementSpan {
        override fun flowKind() = "image"
        override fun flowMode() = mode
        override fun flowWidthPx() = w
        override fun flowHeightPx() = h
    }

    private fun config(
        width: Float = 200f,
        baseFont: Float = 10f,
        gap: Float = 10f
    ) = FlowLayout.Config(
        contentWidth = width,
        baseFontPx = baseFont,
        mediaGapPx = gap
    )

    @Test
    fun centerFloatKeepsTextInLeftColumnAcrossRows() {
        val sb = SpannableStringBuilder("\uFFFC" + "a".repeat(12))
        val img = FakeElement(80f, 80f, Doc.FloatMode.CENTER)
        sb.setSpan(img, 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)

        val r = FlowLayout(FakeMeasurer()).layout(sb, config())
        val page = r.pages.single()

        // 图片居中 x=60..140，加 gap 10 后可用区间 [0,50] 和 [150,200]
        val pl = page.placements.single()
        assertEquals(60f, pl.x, 0.01f)
        assertEquals(80f, pl.width, 0.01f)
        assertEquals(0f, pl.y, 0.01f)

        val row0 = page.rows[0]
        // 新规则：一行只排当前列。左栏写满后留在左栏下一行，不再同 y 挤到右栏（zigzag 旧行为已废弃）
        assertEquals(1, row0.pieces.size)
        assertEquals(0f, row0.pieces[0].x, 0.01f)
        assertEquals(1, row0.pieces[0].from)
        assertEquals(6, row0.pieces[0].to)

        val row1 = page.rows[1]
        assertEquals(0f, row1.pieces[0].x, 0.01f)
        assertEquals(6, row1.pieces[0].from)
        assertEquals(11, row1.pieces[0].to)
    }

    @Test
    fun enterForcesNextRowLeftInsteadOfRightInterval() {
        val sb = SpannableStringBuilder("\uFFFC" + "abc" + "\n" + "defghijkl")
        val img = FakeElement(80f, 80f, Doc.FloatMode.CENTER)
        sb.setSpan(img, 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)

        val page = FlowLayout(FakeMeasurer()).layout(sb, config()).pages.single()
        val row0 = page.rows[0]
        assertEquals(1, row0.pieces.size)
        assertEquals(1, row0.pieces[0].from)
        assertEquals(4, row0.pieces[0].to)

        val row1 = page.rows[1]
        // 回车后新行从左区间开始，不是接到右区间
        assertEquals(0f, row1.pieces[0].x, 0.01f)
        assertEquals(5, row1.pieces[0].from)
    }

    @Test
    fun mixedFontSizeChangesLineHeightDynamically() {
        val sb = SpannableStringBuilder("a\nb")
        sb.setSpan(RelativeSizeSpan(2f), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val page = FlowLayout(FakeMeasurer()).layout(sb, config()).pages.single()
        val h0 = page.rows[0].height
        val h1 = page.rows[1].height
        assertEquals("2 倍字号行应高 28", 28f, h0, 0.01f)
        assertEquals("普通字号行应高 14", 14f, h1, 0.01f)
        assertEquals("下一行 y 应紧接上一行实际高度", 28f, page.rows[1].y, 0.01f)
    }

    @Test
    fun bottomRowEnterExitsBelowFloatAtFullWidth() {
        // 左浮图 80x28 + gap10 => 列宽 110；每行 11 字（10px/字）
        val sb = SpannableStringBuilder("\uFFFC" + "a".repeat(16) + "\n" + "b")
        val img = FakeElement(80f, 28f, Doc.FloatMode.LEFT)
        sb.setSpan(img, 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)

        val page = FlowLayout(FakeMeasurer()).layout(sb, config()).pages.single()
        val rows = page.rows
        // 第 0 行 11 字；第 1 行（图像最底一行）5 字 + 回车；第 2 行在图片下方、从最左整行宽开始
        assertEquals(11, rows[0].pieces[0].to - rows[0].pieces[0].from)
        assertTrue(rows[1].y < 28f)
        assertEquals(0f, rows[2].pieces[0].x, 0.01f)
        assertTrue("回车后的下一行应在图片下沿之外", rows[2].y >= 28f - 0.01f)
        // 图片下方的新行区间是整行宽
        assertEquals(200f, rows[2].intervals.single().width, 0.01f)
        assertEquals(200f, rows[2].intervals.single().x1, 0.01f)
    }

    @Test
    fun imageInsertedAfterTextStartsFromAnchorRowAndKeepsStreamOrder() {
        val sb = SpannableStringBuilder("ab\uFFFCcdefghij")
        val img = FakeElement(80f, 80f, Doc.FloatMode.CENTER)
        sb.setSpan(img, 2, 3, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)

        val page = FlowLayout(FakeMeasurer()).layout(sb, config()).pages.single()
        val pl = page.placements.single()
        assertEquals(2, pl.offset)
        assertEquals(0f, pl.y, 0.01f)

        val row0 = page.rows[0]
        // 行首 "ab" 仍在左区间里；Piece 在图片占位符处切开，不包含 U+FFFC
        assertEquals(0f, row0.pieces[0].x, 0.01f)
        assertEquals(0, row0.pieces[0].from)
        assertEquals(2, row0.pieces[0].to)
        // "cde" 接在左边；左栏写满后换行仍在左栏，不再挤到右区间
        assertEquals(3, row0.pieces[1].from)
        assertEquals(6, row0.pieces[1].to)
        assertEquals(2, row0.pieces.size)
        val row1 = page.rows[1]
        assertEquals(0f, row1.pieces[0].x, 0.01f)
        assertEquals(6, row1.pieces[0].from)
        assertEquals(11, row1.pieces[0].to)
    }

    @Test
    fun inlineElementContributesToRowHeightAndWidth() {
        val sb = SpannableStringBuilder("\uFFFCa")
        val img = FakeElement(40f, 30f, Doc.FloatMode.INLINE)
        sb.setSpan(img, 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)

        val page = FlowLayout(FakeMeasurer()).layout(sb, config()).pages.single()
        val row = page.rows[0]
        assertEquals(50f, row.pieces[0].width, 0.01f)
        assertEquals(30f, row.height, 0.01f)
        assertEquals(40f, row.glyphs[0].width, 0.01f)
    }

    @Test
    fun imageResizeRelayoutsColumnWidthAutomatically() {
        val sb = SpannableStringBuilder("\uFFFC" + "a".repeat(40))
        val img = FakeElement(80f, 80f, Doc.FloatMode.LEFT)
        sb.setSpan(img, 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val layout = FlowLayout(FakeMeasurer())

        val p1 = layout.layout(sb, config()).pages.single()
        assertEquals("左浮 80 + gap10 => 11 字/行", 11, p1.rows[0].pieces[0].to - p1.rows[0].pieces[0].from)

        img.w = 120f
        val p2 = layout.layout(sb, config()).pages.single()
        assertEquals("左浮 120 + gap10 => 7 字/行", 7, p2.rows[0].pieces[0].to - p2.rows[0].pieces[0].from)
        assertEquals(120f, p2.placements.single().width, 0.01f)
    }

    @Test
    fun pageBreakSplitsIntoPagesWithLocalCoordinates() {
        val sb = SpannableStringBuilder("abc" + FlowLayout.PAGE_BREAK + "def")
        val res = FlowLayout(FakeMeasurer()).layout(sb, config())
        assertEquals(2, res.pages.size)
        val p0 = res.pages[0]
        val p1 = res.pages[1]
        assertEquals("abc", p0.rows[0].glyphs.joinToString("") { sb.substring(it.from, it.to) })
        assertEquals("def", p1.rows[0].glyphs.joinToString("") { sb.substring(it.from, it.to) })
        assertEquals(0f, p1.rows[0].y, 0.01f)
        assertEquals(4, p1.startOffset)
    }

    @Test
    fun offsetMappingFindsGlyphsAndClickPosition() {
        val sb = SpannableStringBuilder("abc\ndef")
        val res = FlowLayout(FakeMeasurer()).layout(sb, config())
        val g = res.glyphAtOffset(1)
        assertNotNull(g)
        assertEquals(1, g!!.third.from)
        assertEquals(10f, g.third.x, 0.01f)
        val xy = res.xyAt(2)
        assertNotNull(xy)
        assertEquals(20f, xy!!.second, 0.01f)
        val off = res.offsetAt(0, 25f, 5f)
        assertEquals(3, off)
    }

    @Test
    fun caretAtHandlesEmptyLineNewlineAndTrailingPosition() {
        val sb = SpannableStringBuilder("ab\n\ncd")
        val res = FlowLayout(FakeMeasurer()).layout(sb, config())
        // "ab" 末尾 / 换行前
        val c2 = res.caretAt(2)!!
        assertEquals(20f, c2.x, 0.01f)
        // 空行（第二个换行处/空行 start==end）
        val c3 = res.caretAt(3)!!
        assertEquals(0f, c3.x, 0.01f)
        // 最后末尾
        val cEnd = res.caretAt(sb.length)!!
        assertEquals(0, cEnd.pageIndex)
        assertTrue(cEnd.x >= 20f)
    }

    @Test
    fun caretAtFloatPlaceholderMapsToPlacementEdge() {
        val sb = SpannableStringBuilder("\uFFFCabc")
        val img = FakeElement(80f, 80f, Doc.FloatMode.LEFT)
        sb.setSpan(img, 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val res = FlowLayout(FakeMeasurer()).layout(sb, config())
        val c0 = res.caretAt(0)!!
        assertEquals(0f, c0.x, 0.01f)
        val c1 = res.caretAt(1)!!
        // 图占 0..80 + gap10 => 图后第一个字 x=90
        assertEquals(90f, c1.x, 0.01f)
    }


    @Test
    fun paragraphGapSpanOnNewlineOnlyGrowsThatRow() {
        val sb = SpannableStringBuilder("a\nb")
        sb.setSpan(ParagraphGapSpan(20), 1, 2, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val page = FlowLayout(FakeMeasurer()).layout(sb, config()).pages.single()
        assertEquals("带段距的回车行应加高 20", 34f, page.rows[0].height, 0.01f)
        assertEquals("下一行紧接实际高度", 34f, page.rows[1].y, 0.01f)
        assertEquals("普通行高不变", 14f, page.rows[1].height, 0.01f)
    }

    @Test
    fun caretOnEmptyRowNextToLeftFloatStartsAtRightInterval() {
        // 左浮 80 + gap10 = 90；右侧一行排满 11 字后按回车，空行光标应在右侧列 x=90，不是 x=0
        val sb = SpannableStringBuilder("\uFFFC" + "a".repeat(11) + "\n")
        val img = FakeElement(80f, 80f, Doc.FloatMode.LEFT)
        sb.setSpan(img, 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val res = FlowLayout(FakeMeasurer()).layout(sb, config())
        val caret = res.caretAt(sb.length)!!
        assertEquals(90f, caret.x, 0.01f)
        // 光标高度应是文字基准行高 14，而不是视频高度 80
        assertEquals(14f, caret.bottom - caret.top, 0.01f)
    }

    @Test
    fun inlineMediaIsTopAlignedAndCaretKeepsTextHeight() {
        val sb = SpannableStringBuilder("\uFFFCa")
        val img = FakeElement(40f, 30f, Doc.FloatMode.INLINE)
        sb.setSpan(img, 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val res = FlowLayout(FakeMeasurer()).layout(sb, config())
        val page = res.pages.single()
        val row = page.rows[0]
        val g = row.glyphs.first { it.element != null }
        // 图片顶边应在行顶 row.y（不是垂直居中）
        assertEquals(row.y, row.baseline + g.ascent, 0.01f)
        assertEquals(30f, g.ascent * -1f + g.descent, 0.01f)
        // 光标在图片后仍用文字行高 14，不随图片 30 变高
        val c = res.caretAt(1)!!
        assertEquals(40f, c.x, 0.01f)
        assertEquals(14f, c.bottom - c.top, 0.01f)
    }

    @Test
    fun offsetAtTallFloatLowerVisibleRowHitsMediaBoundary() {
        val sb = SpannableStringBuilder("\uFFFC" + "a".repeat(40))
        val img = FakeElement(80f, 80f, Doc.FloatMode.LEFT)
        sb.setSpan(img, 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val res = FlowLayout(FakeMeasurer()).layout(sb, config())
        // 图高 80，第 4 行 y>56 仍处在视频覆盖高度；点在视频左半边 -> 占位符前
        val row3 = res.pages.single().rows[3]
        val off = res.offsetAt(0, 20f, row3.y + 2f)
        assertEquals(0, off)
    }

    @Test
    fun tapBesideVideoOnEmptyRowPutsCursorAfterMediaAndEnterKeepsVideoInPlace() {
        // 模拟用户：只有视频占位符时，在视频右侧空白处点光标 -> 应在占位符之后，而不是之前
        val sb = SpannableStringBuilder("\uFFFC")
        val img = FakeElement(80f, 80f, Doc.FloatMode.LEFT)
        sb.setSpan(img, 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val layout = FlowLayout(FakeMeasurer())
        val r0 = layout.layout(sb, config())
        val off = r0.offsetAt(0, 150f, 4f)
        assertEquals("点在左浮视频右侧空白区应落在视频占位符之后", 1, off)
        // 在右侧打四个字，再回车：视频必须留在第 0 行，四个字在视频右边第一行，不能跑到视频上方最左
        sb.insert(1, "四个文字")
        val r1 = layout.layout(sb, config())
        assertEquals(0f, r1.pages.single().placements.single().y, 0.01f)
        val row0 = r1.pages.single().rows[0]
        assertEquals(90f, row0.glyphs.first().x, 0.01f)
        sb.insert(sb.length, "\n")
        val r2 = layout.layout(sb, config())
        val page2 = r2.pages.single()
        assertEquals("回车后视频应仍在第 0 行", 0f, page2.placements.single().y, 0.01f)
        val g2 = page2.rows[0].glyphs.first()
        assertEquals("回车后四个字应仍在视频右侧列", 90f, g2.x, 0.01f)
        // 0 是视频占位符，四个字从 offset=1 开始
        assertEquals(1, g2.from)
        // 下一空行光标也在右侧列
        val c = r2.caretAt(sb.length)!!
        assertEquals(90f, c.x, 0.01f)
    }

    @Test
    fun pageHeightIncludesTrailingFloatBottom() {
        val sb = SpannableStringBuilder("\uFFFC")
        val img = FakeElement(80f, 120f, Doc.FloatMode.LEFT)
        sb.setSpan(img, 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val page = FlowLayout(FakeMeasurer()).layout(sb, config()).pages.single()
        assertEquals("只有一行文字高度时，页高也必须覆盖浮动媒体下沿，否则下方不能点/长按", 120f, page.height, 0.01f)
    }

    @Test
    fun hitAtDistinguishesMediaSideAndBelow() {
        val sb = SpannableStringBuilder("\uFFFC")
        val img = FakeElement(80f, 120f, Doc.FloatMode.LEFT)
        sb.setSpan(img, 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val r = FlowLayout(FakeMeasurer()).layout(sb, config())
        val hitMedia = r.hitAt(0, 20f, 50f)
        assertTrue(hitMedia is FlowLayout.Result.Hit.Media)
        val hitSide = r.hitAt(0, 150f, 60f)
        assertTrue(hitSide is FlowLayout.Result.Hit.Text)
        assertEquals(1, (hitSide as FlowLayout.Result.Hit.Text).offset)
        val hitBelow = r.hitAt(0, 120f, 140f)
        assertTrue(hitBelow is FlowLayout.Result.Hit.BelowFloat)
        assertEquals(1, (hitBelow as FlowLayout.Result.Hit.BelowFloat).offset)
    }

    @Test
    fun caretSlotsExposeNormalHeightSlotForInlineMedia() {
        val sb = SpannableStringBuilder("\uFFFCa")
        val img = FakeElement(40f, 30f, Doc.FloatMode.INLINE)
        sb.setSpan(img, 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val r = FlowLayout(FakeMeasurer()).layout(sb, config())
        val slots = r.caretSlots(1)
        assertTrue(slots.isNotEmpty())
        assertEquals(14f, slots.first().bottom - slots.first().top, 0.01f)
    }

    @Test
    fun rowNeverStraddlesFloatBottom() {
        // 左浮图 80x20，文字行高 14：第 1 行若从 y14 开始会跨过图底 y20 -> 应整行移到 y20 以下全宽
        val sb = SpannableStringBuilder("\uFFFC" + "a".repeat(32))
        val img = FakeElement(80f, 20f, Doc.FloatMode.LEFT)
        sb.setSpan(img, 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val page = FlowLayout(FakeMeasurer()).layout(sb, config()).pages.single()
        val rows = page.rows
        assertEquals(0f, rows[0].y, 0.01f)
        assertEquals(14f, rows[0].height, 0.01f)
        assertEquals("第 1 行必须从浮动下沿开始，不能跨在图上", 20f, rows[1].y, 0.01f)
        assertEquals("浮动下方这一行应是整行宽", 200f, rows[1].intervals.first().width, 0.01f)
        assertEquals(0f, rows[1].pieces.first().x, 0.01f)
        for (r in rows) {
            assertTrue("任何一行不能跨过浮动底边", !(r.y < 20f && r.y + r.height > 20.01f))
        }
    }

    @Test
    fun multipleSameRowFloatsAvoidOverlap() {
        val sb = SpannableStringBuilder("\uFFFC\uFFFC" + "a".repeat(10))
        val a = FakeElement(60f, 60f, Doc.FloatMode.LEFT)
        val b = FakeElement(60f, 60f, Doc.FloatMode.LEFT)
        sb.setSpan(a, 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        sb.setSpan(b, 1, 2, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val page = FlowLayout(FakeMeasurer()).layout(sb, config()).pages.single()
        val pls = page.placements.sortedBy { it.x }
        assertEquals(2, pls.size)
        assertEquals(0f, pls[0].x, 0.01f)
        assertEquals("第二个同行浮动块应避开第一个 + gap", 70f, pls[1].x, 0.01f)
        assertEquals(0f, pls[0].y, 0.01f)
        assertEquals(0f, pls[1].y, 0.01f)
    }

    @Test
    fun caretAfterPlaceholderFollowsPrecedingTextInSameFlowRow() {
        val sb = SpannableStringBuilder("ab\uFFFC")
        val img = FakeElement(80f, 80f, Doc.FloatMode.LEFT)
        sb.setSpan(img, 2, 3, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val r = FlowLayout(FakeMeasurer()).layout(sb, config())
        // 占位符前方同段 "ab" 保持在左侧 0..20，左浮图锚在文字右侧；光标在图后(offset3)应接在前置文字末尾 x=20
        val c = r.caretAt(3)!!
        assertEquals(20f, c.x, 0.01f)
        val pl = r.pages.single().placements.single()
        assertTrue("插在文字后的左浮媒体应锚在文字右侧，而不是跳回 x=0", pl.x > 20f)
        // 换段后另起一行：前面上一段的字不能把光标拉到图右侧列以外
        val sb2 = SpannableStringBuilder("ab\n\uFFFC")
        val img2 = FakeElement(80f, 80f, Doc.FloatMode.LEFT)
        sb2.setSpan(img2, 3, 4, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val r2 = FlowLayout(FakeMeasurer()).layout(sb2, config())
        val c2 = r2.caretAt(4)!!
        assertEquals(90f, c2.x, 0.01f)
        assertEquals(14f, c2.row.y, 0.01f)
    }

    @Test
    fun emptyAndGhostRowsNeverStraddleFloatBottom() {
        // 只有视频占位符 + 若干空行：所有行（包括无 glyph 的空行和 ghost 行）都不能跨过视频底边
        val sb = SpannableStringBuilder("\uFFFC" + "\n".repeat(6))
        val img = FakeElement(80f, 80f, Doc.FloatMode.LEFT)
        sb.setSpan(img, 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val page = FlowLayout(FakeMeasurer()).layout(sb, config()).pages.single()
        for (r in page.rows) {
            assertTrue("空行/ghost 行不能跨过浮动底边: y=${r.y} h=${r.height}",
                !(r.y < 80f - 0.01f && r.y + r.height > 80.01f))
        }
        val last = page.rows.last()
        assertTrue("最后可放光标的空行应已落到视频下方", last.y >= 80f - 0.01f)
        assertEquals("视频下方空行应是整行宽", 200f, last.intervals.first().width, 0.01f)
        // 末尾 ghost 行若从视频带内开始，也应被推到下沿之后
        val sb2 = SpannableStringBuilder("\uFFFC" + "\n".repeat(5))
        val img2 = FakeElement(80f, 80f, Doc.FloatMode.LEFT)
        sb2.setSpan(img2, 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val r2 = FlowLayout(FakeMeasurer()).layout(sb2, config())
        val slots = r2.caretSlots(sb2.length)
        val rows2 = r2.pages.single().rows
        assertTrue("末尾光标应在视频下方 slots=${slots.map { it.top to it.row.y }} rows=${rows2.map { it.y to it.height }} len=${sb2.length}", slots.firstOrNull()?.top?.let { it >= 80f - 0.01f } == true)
    }

    @Test
    fun floatInsertedAfterTextStaysRightOfPrecedingText() {
        val sb = SpannableStringBuilder("ab\uFFFC")
        val img = FakeElement(80f, 80f, Doc.FloatMode.LEFT)
        sb.setSpan(img, 2, 3, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val page = FlowLayout(FakeMeasurer()).layout(sb, config()).pages.single()
        val pl = page.placements.single()
        assertTrue("媒体不应跳到 x=0", pl.x >= 30f)
        val firstGlyphs = page.rows.first().glyphs
        assertTrue("前置文字 ab 仍在左侧", firstGlyphs.first().x < 1f)
        assertEquals(20f, firstGlyphs.last().x + firstGlyphs.last().width, 0.01f)
    }

    @Test
    fun clickInEmptyRightIntervalBesideImageSelectsAfterPlaceholderAndRightCaretSlot() {
        val sb = SpannableStringBuilder("ab\uFFFC")
        val img = FakeElement(80f, 80f, Doc.FloatMode.LEFT)
        sb.setSpan(img, 2, 3, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val r = FlowLayout(FakeMeasurer()).layout(sb, config())
        val page = r.pages.single()
        val pl = page.placements.single()
        val rightX = (pl.x + pl.width + 40f).coerceAtMost(195f)
        val hit = r.hitAt(0, rightX, 5f)
        assertTrue(hit is FlowLayout.Result.Hit.Text)
        assertEquals("点图片右侧空区间应落到占位符之后的流位置", 3, (hit as FlowLayout.Result.Hit.Text).offset)
        val slots = r.caretSlots(3)
        assertTrue("应同时有前置文字末尾和媒体右侧两个光标槽", slots.size >= 2)
        val rightSlot = slots.maxByOrNull { it.x }!!
        assertTrue("右侧光标槽应在媒体右边", rightSlot.x >= pl.x + pl.width)
    }

    @Test
    fun consecutiveLargeFloatsWrapBelowInsteadOfOverlapping() {
        // 空笔记先插大图片再插大视频：横向放不下时不能重叠，应换到下方并保持 gap
        val sb = SpannableStringBuilder("\uFFFC\uFFFC")
        val img = FakeElement(120f, 80f, Doc.FloatMode.LEFT)
        val vid = FakeElement(120f, 100f, Doc.FloatMode.LEFT)
        sb.setSpan(img, 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        sb.setSpan(vid, 1, 2, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val cfg = config()
        val page = FlowLayout(FakeMeasurer()).layout(sb, cfg).pages.single()
        val pls = page.placements.sortedBy { it.y }
        assertEquals(2, pls.size)
        val a = pls[0]; val b = pls[1]
        assertEquals(0f, a.x, 0.01f)
        assertEquals(0f, b.x, 0.01f)
        assertTrue("第二个浮块必须在第一个下方", b.y >= a.y + a.height + cfg.mediaGapPx - 0.01f)
        val overlapX = a.x < b.x + b.width && a.x + a.width > b.x
        val overlapY = a.y < b.y + b.height && a.y + a.height > b.y
        assertTrue("两个媒体矩形不能重叠", !(overlapX && overlapY))
    }

}
