package com.sideroca.shinian.core.edit

import com.sideroca.shinian.core.layout.CaretPosition
import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.StreamAnchor
import com.sideroca.shinian.core.model.StreamId
import com.sideroca.shinian.core.model.TextBlock
import com.sideroca.shinian.core.model.TextDefaults
import com.sideroca.shinian.core.model.TextSpan
import com.sideroca.shinian.core.model.TextStream
import com.sideroca.shinian.core.model.TextStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 默认状态机：新输入文字套默认字号/透明度，但不冲掉继承来的粗体/字色等字段。 */
class TextDefaultsTest {

    @Test
    fun defaultsApplyToNewTextWithoutWipingInheritedFields() {
        val b = BlockId("b")
        val article = Article(
            id = "a",
            blocks = mapOf(
                b to TextBlock(
                    b, "abcd",
                    spans = listOf(TextSpan(1, 3, TextStyle(fontScale = 1.5f, color = 0xFFCC0000.toInt())))
                )
            ),
            logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(0f, 0f), listOf(b))),
            mediaPlacements = emptyMap()
        )
        val s = EditorSession(article, CaretPosition(0, StreamId("main"), b, 2))
        s.textDefaults = TextDefaults(fontScale = 2f, alpha = 128)
        assertTrue(s.insertText("X"))
        val nb = s.article.blocks[b] as TextBlock
        assertEquals("abXcd", nb.text)
        val st = TextStyleOps.styleAt(nb, 2)
        assertEquals(2f, st.fontScale, 0.01f)          // 默认字号覆盖
        assertEquals(128, st.alpha)                    // 默认透明度覆盖
        assertEquals(0xFFCC0000.toInt(), st.color)     // 继承的字色保留
        // 未插入的区域不受默认影响
        assertEquals(1f, TextStyleOps.styleAt(nb, 0).fontScale, 0.01f)
    }

    @Test
    fun nullDefaultsDoNotOverrideInheritedStyle() {
        val b = BlockId("b")
        val article = Article(
            id = "a",
            blocks = mapOf(
                b to TextBlock(b, "abc", spans = listOf(TextSpan(0, 3, TextStyle(fontScale = 1.5f, alpha = 200))))
            ),
            logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(0f, 0f), listOf(b))),
            mediaPlacements = emptyMap()
        )
        val s = EditorSession(article, CaretPosition(0, StreamId("main"), b, 2))
        s.textDefaults = TextDefaults(fontScale = null, alpha = null)
        assertTrue(s.insertText("d"))
        val st = TextStyleOps.styleAt(s.article.blocks[b] as TextBlock, 2)
        assertEquals(1.5f, st.fontScale, 0.01f)
        assertEquals(200, st.alpha)
    }

    @Test
    fun extendedDefaultsApplyBoldItalicUnderlineStrikeShadowQuoteGapAndColor() {
        val b = BlockId("b")
        val article = Article(
            id = "a",
            blocks = mapOf(b to TextBlock(b, "")),
            logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(0f, 0f), listOf(b))),
            mediaPlacements = emptyMap()
        )
        val s = EditorSession(article, CaretPosition(0, StreamId("main"), b, 0))
        s.textDefaults = TextDefaults(
            fontScale = 1.2f,
            alpha = 200,
            bold = 1.0f,
            italicSkew = 0.28f,
            underline = true,
            underlineColor = 0xFFAA0000.toInt(),
            underlineOffsetEm = 0.2f,
            underlineWidthEm = 0.08f,
            strike = true,
            shadow = true,
            quoteIndent = 24f,
            paragraphGapPx = 10f,
            color = 0xFF112233.toInt()
        )
        assertTrue(s.insertText("字形"))
        val st = TextStyleOps.styleAt(s.article.blocks[b] as TextBlock, 0)
        assertEquals(1.2f, st.fontScale, 0.01f)
        assertEquals(200, st.alpha)
        assertEquals(1.0f, st.bold, 0.01f)
        assertEquals(0.28f, st.italicSkew, 0.01f)
        assertEquals(true, st.underline)
        assertEquals(0xFFAA0000.toInt(), st.underlineColor)
        assertEquals(0.2f, st.underlineOffsetEm!!, 0.01f)
        assertEquals(0.08f, st.underlineWidthEm!!, 0.01f)
        assertEquals(true, st.strike)
        assertEquals(true, st.shadow)
        assertEquals(24f, st.quoteIndent, 0.01f)
        assertEquals(10f, st.paragraphGapPx, 0.01f)
        assertEquals(0xFF112233.toInt(), st.color)
    }

    @Test
    fun defaultsCanForceOffInheritedBoldStrikeAndFollowColor() {
        val b = BlockId("b")
        val inherited = TextStyle(bold = 1.0f, strike = true, underline = true, underlineColor = 0xFF00FF00.toInt())
        val article = Article(
            id = "a",
            blocks = mapOf(b to TextBlock(b, "ab", spans = listOf(TextSpan(0, 2, inherited)))),
            logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(0f, 0f), listOf(b))),
            mediaPlacements = emptyMap()
        )
        val s = EditorSession(article, CaretPosition(0, StreamId("main"), b, 2))
        s.textDefaults = TextDefaults(
            bold = 0f, strike = false, underline = false, underlineColor = -1
        )
        assertTrue(s.insertText("X"))
        val st = TextStyleOps.styleAt(s.article.blocks[b] as TextBlock, 2)
        assertEquals(0f, st.bold, 0.01f)
        assertEquals(false, st.strike)
        assertEquals(false, st.underline)
        assertEquals(null, st.underlineColor)
    }

    @Test
    fun nonFiniteDefaultsAreIgnoredAndExtremesClamp() {
        val base = TextStyle(fontScale = 1.25f, bold = 0.4f, italicSkew = 0.1f, underlineOffsetEm = 0.1f, underlineWidthEm = 0.04f, quoteIndent = 8f, paragraphGapPx = 2f)
        val nanDefaults = TextDefaults(
            fontScale = Float.NaN,
            bold = Float.POSITIVE_INFINITY,
            italicSkew = Float.NEGATIVE_INFINITY,
            underlineOffsetEm = Float.NaN,
            underlineWidthEm = Float.POSITIVE_INFINITY,
            quoteIndent = Float.NaN,
            paragraphGapPx = Float.NEGATIVE_INFINITY
        )
        val kept = nanDefaults.applyTo(base)
        assertEquals(1.25f, kept.fontScale, 0.001f)
        assertEquals(0.4f, kept.bold, 0.001f)
        assertEquals(0.1f, kept.italicSkew, 0.001f)
        assertEquals(0.1f, kept.underlineOffsetEm!!, 0.001f)
        assertEquals(0.04f, kept.underlineWidthEm!!, 0.001f)
        assertEquals(8f, kept.quoteIndent, 0.001f)
        assertEquals(2f, kept.paragraphGapPx, 0.001f)

        val clamped = TextDefaults(
            fontScale = 99f, alpha = -50, bold = 9f, italicSkew = 9f,
            underlineOffsetEm = -1f, underlineWidthEm = 9f, quoteIndent = 999f, paragraphGapPx = 999f
        ).applyTo(TextStyle())
        assertEquals(3f, clamped.fontScale, 0.001f)
        assertEquals(0, clamped.alpha)
        assertEquals(1.8f, clamped.bold, 0.001f)
        assertEquals(0.8f, clamped.italicSkew, 0.001f)
        assertEquals(0f, clamped.underlineOffsetEm!!, 0.001f)
        assertEquals(0.3f, clamped.underlineWidthEm!!, 0.001f)
        assertEquals(200f, clamped.quoteIndent, 0.001f)
        assertEquals(120f, clamped.paragraphGapPx, 0.001f)
    }

    @Test
    fun isActiveOnlyWhenAnyDefaultFieldSet() {
        assertEquals(false, TextDefaults().isActive)
        assertEquals(true, TextDefaults(alpha = 255).isActive)
        assertEquals(true, TextDefaults(underlineColor = -1).isActive)
        assertEquals(true, TextDefaults(paragraphGapPx = 0f).isActive)
    }

    @Test
    fun defaultAppliesWhenTypingIntoEmptyBlock() {
        val b = BlockId("b")
        val article = Article(
            id = "a",
            blocks = mapOf(b to TextBlock(b, "")),
            logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(0f, 0f), listOf(b))),
            mediaPlacements = emptyMap()
        )
        val s = EditorSession(article, CaretPosition(0, StreamId("main"), b, 0))
        s.textDefaults = TextDefaults(fontScale = 1.8f, alpha = 120)
        assertTrue(s.insertText("字"))
        val st = TextStyleOps.styleAt(s.article.blocks[b] as TextBlock, 0)
        assertEquals(1.8f, st.fontScale, 0.01f)
        assertEquals(120, st.alpha)
    }
}
