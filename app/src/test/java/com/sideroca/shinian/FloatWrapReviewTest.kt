package com.sideroca.shinian

import android.graphics.Canvas
import android.graphics.Paint
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ReplacementSpan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs

/**
 * B17 多浮媒体换行复盘用测试（只写旧 worktree，不动主仓）。
 * 验证：媒体矩形不重叠之外，文字行/折叠/光标槽/超过 48 次换行是否还有后患。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FloatWrapReviewTest {

    private class FakeMeasurer : FlowLayout.FlowMeasurer {
        override fun measure(text: Spanned, from: Int, to: Int): FlowLayout.Measured =
            FlowLayout.Measured(width = 10f * (to - from), ascent = -10f, descent = 4f)

        override fun measureReplacement(
            text: Spanned, span: ReplacementSpan, start: Int, end: Int
        ): FlowLayout.Measured = FlowLayout.Measured(40f, -20f, 20f, span)

        override fun base(): FlowLayout.Measured = FlowLayout.Measured(0f, -10f, 4f)
    }

    private class FakeElement(
        var w: Float, var h: Float, var mode: String = Doc.FloatMode.INLINE
    ) : FlowElementSpan {
        override fun flowKind() = "image"
        override fun flowMode() = mode
        override fun flowWidthPx() = w
        override fun flowHeightPx() = h
    }

    private class FakeFold : ReplacementSpan() {
        override fun getSize(
            paint: Paint, text: CharSequence?, start: Int, end: Int, fm: Paint.FontMetricsInt?
        ): Int = 40

        override fun draw(
            canvas: Canvas, text: CharSequence?, start: Int, end: Int,
            x: Float, top: Int, y: Int, bottom: Int, paint: Paint
        ) {}
    }

    private fun config(width: Float = 200f, baseFont: Float = 10f, gap: Float = 10f) =
        FlowLayout.Config(contentWidth = width, baseFontPx = baseFont, mediaGapPx = gap)

    private data class R(val l: Float, val t: Float, val r: Float, val b: Float)

    private fun overlaps(a: R, b: R): Boolean =
        a.l < b.r - 0.01f && a.r > b.l + 0.01f && a.t < b.b - 0.01f && a.b > b.t + 0.01f

    private fun mediaRect(pl: FlowLayout.Placement) = R(pl.x, pl.y, pl.x + pl.width, pl.y + pl.height)

    private fun sbTwoLargeFloats(tail: String = ""): SpannableStringBuilder {
        val sb = SpannableStringBuilder("\uFFFC\uFFFC" + tail)
        val img = FakeElement(120f, 80f, Doc.FloatMode.LEFT)
        val vid = FakeElement(120f, 100f, Doc.FloatMode.LEFT)
        sb.setSpan(img, 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        sb.setSpan(vid, 1, 2, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        return sb
    }

    @Test
    fun twoLargeFloatRectsDoNotOverlap() {
        val page = FlowLayout(FakeMeasurer()).layout(sbTwoLargeFloats(), config()).pages.single()
        assertEquals(2, page.placements.size)
        val a = page.placements[0]
        val b = page.placements[1]
        assertTrue("第二个应在第一个下方", b.y >= a.y + a.height + 10f - 0.01f)
        assertTrue("媒体矩形不能重叠", !overlaps(mediaRect(a), mediaRect(b)))
    }

    @Test
    fun textRowsDoNotOverlapWrappedFloat() {
        val sb = sbTwoLargeFloats("a".repeat(80))
        val page = FlowLayout(FakeMeasurer()).layout(sb, config()).pages.single()
        val bad = ArrayList<String>()
        for (row in page.rows) {
            for (g in row.glyphs) {
                val gr = R(g.x, row.y, g.x + g.width, row.y + row.height)
                for (pl in page.placements) {
                    if (overlaps(gr, mediaRect(pl))) {
                        bad += "row=${row.y}..${row.y + row.height} glyph=${g.x}..${g.x + g.width} vs offset=${pl.offset} y=${pl.y}..${pl.y + pl.height}"
                    }
                }
            }
        }
        assertTrue("文字行不应压在换行后的媒体上:\n" + bad.take(6).joinToString("\n"), bad.isEmpty())
    }

    @Test
    fun wrappedFloatTopMustNotBeStraddledByRowEvenInGap() {
        // 找所有跨过第二个媒体顶边 y0 的行
        val sb = sbTwoLargeFloats("a".repeat(80))
        val res = FlowLayout(FakeMeasurer()).layout(sb, config())
        val page = res.pages.single()
        val vid = page.placements.first { it.offset == 1 }
        val straddle = page.rows.filter { it.y < vid.y - 0.01f && it.y + it.height > vid.y + 0.01f }
        assertTrue(
            "行不能跨过换行浮块顶边 y=${vid.y}: " + straddle.map { "${it.y}..${it.y + it.height}" },
            straddle.isEmpty()
        )
    }

    @Test
    fun foldReplacementDoesNotOverlapWrappedFloat() {
        val sb = SpannableStringBuilder("\uFFFC\uFFFC" + "a".repeat(50))
        sb.setSpan(FakeElement(120f, 80f, Doc.FloatMode.LEFT), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        sb.setSpan(FakeElement(120f, 100f, Doc.FloatMode.LEFT), 1, 2, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        sb.setSpan(FakeFold(), 44, 45, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val page = FlowLayout(FakeMeasurer()).layout(sb, config()).pages.single()
        var foldGlyph: FlowLayout.Glyph? = null
        var foldRow: FlowLayout.Row? = null
        for (row in page.rows) for (g in row.glyphs) {
            if (g.replacement is FakeFold) { foldGlyph = g; foldRow = row }
        }
        assertTrue("应存在折叠 glyph", foldGlyph != null)
        val gr = R(foldGlyph!!.x, foldRow!!.y, foldGlyph.x + foldGlyph.width, foldRow.y + foldRow.height)
        for (pl in page.placements) {
            assertTrue(
                "折叠行 ${foldRow.y}..${foldRow.y + foldRow.height} 不应压住媒体 offset=${pl.offset} y=${pl.y}..${pl.y + pl.height}",
                !overlaps(gr, mediaRect(pl))
            )
        }
    }

    @Test
    fun caretSlotBeforeWrappedFloatDoesNotSitOnPreviousMedia() {
        val res = FlowLayout(FakeMeasurer()).layout(sbTwoLargeFloats(), config())
        val page = res.pages.single()
        val img = page.placements.first { it.offset == 0 }
        val vid = page.placements.first { it.offset == 1 }
        val slots = res.caretSlots(1)
        val onImg = slots.filter { s ->
            s.top < img.y + img.height && s.bottom > img.y &&
                s.x >= img.x - 4f && s.x <= img.x + img.width + 4f
        }
        assertTrue(
            "offset=1 的光标槽不应压在上一张图上: slots=" + slots.joinToString { "x=${it.x},y=${it.top}..${it.bottom}" },
            onImg.isEmpty()
        )
        assertTrue(
            "应有靠近第二个媒体顶边 y=${vid.y} 的光标槽: " + slots.joinToString { "x=${it.x},y=${it.top}..${it.bottom}" },
            slots.any { abs(it.top - vid.y) < 0.5f }
        )
    }

    @Test
    fun fiftyStackedLargeFloatsDoNotOverlap() {
        val n = 50
        val sb = SpannableStringBuilder("\uFFFC".repeat(n))
        for (i in 0 until n) {
            sb.setSpan(FakeElement(120f, 100f, Doc.FloatMode.LEFT), i, i + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        val page = FlowLayout(FakeMeasurer()).layout(sb, config()).pages.single()
        assertEquals(n, page.placements.size)
        for (i in 1 until n) {
            val prev = page.placements[i - 1]
            val cur = page.placements[i]
            assertTrue(
                "第 ${i + 1} 个应在第 $i 个下方: prevY=${prev.y} curY=${cur.y}",
                cur.y >= prev.y + prev.height + 10f - 0.01f
            )
        }
        for (i in 0 until n) for (j in i + 1 until n) {
            assertTrue("媒体 $i/$j 不能重叠", !overlaps(mediaRect(page.placements[i]), mediaRect(page.placements[j])))
        }
    }

    @Test
    fun mixedModesAnchorAfterTextNeverOverlapRowsOrEachOther() {
        val modes = listOf(Doc.FloatMode.LEFT, Doc.FloatMode.RIGHT, Doc.FloatMode.CENTER)
        val prefixes = listOf("", "ab", "a".repeat(18))
        val tails = listOf("", "a".repeat(30), "a".repeat(90))
        for (m1 in modes) for (m2 in modes) for (pre in prefixes) for (tail in tails) {
            val sb = SpannableStringBuilder(pre + "\uFFFC\uFFFC" + tail)
            val p1 = pre.length
            sb.setSpan(FakeElement(120f, 80f, m1), p1, p1 + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            sb.setSpan(FakeElement(120f, 100f, m2), p1 + 1, p1 + 2, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            val res = FlowLayout(FakeMeasurer()).layout(sb, config())
            val page = res.pages.single()
            assertEquals("$m1/$m2/$pre/$tail", 2, page.placements.size)
            assertTrue(
                "$m1/$m2 pre=${pre.length} tail=${tail.length} 媒体重叠",
                !overlaps(mediaRect(page.placements[0]), mediaRect(page.placements[1]))
            )
            for (row in page.rows) for (g in row.glyphs) {
                val gr = R(g.x, row.y, g.x + g.width, row.y + row.height)
                for (pl in page.placements) {
                    assertTrue(
                        "$m1/$m2 pre=${pre.length} tail=${tail.length} 行压媒体 row=${row.y}..${row.y + row.height} plY=${pl.y}..${pl.y + pl.height}",
                        !overlaps(gr, mediaRect(pl))
                    )
                }
            }
        }
    }

    @Test
    fun hitAtOnWrappedLayoutStaysConsistent() {
        val sb = SpannableStringBuilder("\uFFFC\uFFFC")
        sb.setSpan(FakeElement(120f, 80f, Doc.FloatMode.LEFT), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        sb.setSpan(FakeElement(120f, 100f, Doc.FloatMode.LEFT), 1, 2, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val res = FlowLayout(FakeMeasurer()).layout(sb, config())
        // 点第二个视频本体
        val hit = res.hitAt(0, 60f, 150f)
        assertTrue(hit is FlowLayout.Result.Hit.Media)
        assertEquals(1, (hit as FlowLayout.Result.Hit.Media).offset)
        // 点下方空白
        val below = res.hitAt(0, 160f, 220f)
        assertTrue(below is FlowLayout.Result.Hit.BelowFloat)
        assertEquals(2, (below as FlowLayout.Result.Hit.BelowFloat).offset)
    }
}
