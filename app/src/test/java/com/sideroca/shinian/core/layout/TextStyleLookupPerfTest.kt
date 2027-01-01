package com.sideroca.shinian.core.layout

import com.sideroca.shinian.core.edit.TextStyleOps
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.StreamId
import com.sideroca.shinian.core.model.TextBlock
import com.sideroca.shinian.core.model.TextSpan
import com.sideroca.shinian.core.model.TextStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 性能优化正确性：BlockTextIndex 样式二分（规范/非规范）与 PageLayoutResult 偏移字形懒标记。 */
class TextStyleLookupPerfTest {
    private val red = 0xFFFF0000.toInt()
    private val blue = 0xFF0000FF.toInt()

    @Test
    fun blockTextIndexMatchesLinearStyleAtForCanonicalAndOverlappingSpans() {
        val canonical = TextBlock(
            BlockId("b"), "abcdefghij",
            spans = listOf(
                TextSpan(0, 5, TextStyle(color = red, bold = 0.6f)),
                TextSpan(5, 10, TextStyle(color = blue, italicSkew = 0.2f))
            )
        )
        val idx1 = BlockTextIndex(canonical)
        for (i in 0..10) {
            assertEquals("canonical offset $i", TextStyleOps.styleAt(canonical, i), idx1.styleAt(i))
        }

        val overlapping = TextBlock(
            BlockId("b2"), "abcdefghij",
            spans = listOf(
                TextSpan(0, 7, TextStyle(color = red, bold = 0.6f)),
                TextSpan(2, 9, TextStyle(color = blue)),
                TextSpan(4, 6, TextStyle(underline = true))
            )
        )
        val idx2 = BlockTextIndex(overlapping)
        for (i in 0..10) {
            assertEquals("overlapping offset $i", TextStyleOps.styleAt(overlapping, i), idx2.styleAt(i))
        }
    }

    private fun pageWithGlyph(shifted: Boolean): PageLayoutResult {
        val blockId = BlockId("b")
        val streamId = StreamId("s")
        val region = TextRegion(0f, 100f, 0f, 1000f)
        val glyph = GlyphBox(
            blockId = blockId, from = 0, to = 1, x = 10f, width = 10f,
            ascent = -10f, descent = 3f,
            baselineShiftY = if (shifted) 5f else 0f
        )
        val line = LineBox(
            pageIndex = 0, streamId = streamId, rowIndex = 0,
            x0 = 0f, x1 = 100f, y = 0f, height = 12f, baseline = 10f,
            glyphs = listOf(glyph), blockId = blockId, startOffset = 0, endOffset = 1
        )
        val page = PageLayoutResult(
            pageIndex = 0,
            config = StreamLayoutConfig(contentWidth = 100f, baseFontPx = 10f),
            regions = listOf(region),
            streams = listOf(StreamLayoutResult(streamId, region, listOf(line))),
            media = emptyList(),
            issues = emptyList(),
            baseMetrics = TextMetrics(0f, -10f, 3f)
        )
        return page
    }

    @Test
    fun hasShiftedGlyphsLazyFlagReflectsActualGlyphsAndHitTestStillWorks() {
        assertFalse(pageWithGlyph(false).hasShiftedGlyphs)
        val shifted = pageWithGlyph(true)
        assertTrue(shifted.hasShiftedGlyphs)
        // 偏移字形越出行盒也能命中
        val hit = shifted.hitTest(15f, 13f)
        assertTrue(hit is PageHit.Caret)
        assertEquals(1, (hit as PageHit.Caret).position.offsetInBlock)
    }

    @Test
    fun blockTextIndexStyleLookupHandlesManySpansLinearlyWithoutRegression() {
        val text = "a".repeat(2000)
        val spans = (0 until 2000).map { i ->
            TextSpan(i, i + 1, TextStyle(color = if (i % 2 == 0) red else blue, fontScale = 1f + (i % 3) * 0.1f))
        }
        val block = TextBlock(BlockId("b"), text, spans)
        val idx = BlockTextIndex(block)
        for (i in 0 until 2000) {
            val expected = TextStyle().merged(spans[i].style)
            assertEquals(expected, idx.styleAt(i))
        }
    }
}
