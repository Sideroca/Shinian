package com.sideroca.shinian.core.edit

import com.sideroca.shinian.core.layout.CaretAffinity
import com.sideroca.shinian.core.layout.CaretPosition
import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.InlineObject
import com.sideroca.shinian.core.model.StreamAnchor
import com.sideroca.shinian.core.model.StreamId
import com.sideroca.shinian.core.model.TextBlock
import com.sideroca.shinian.core.model.TextSpan
import com.sideroca.shinian.core.model.TextStream
import com.sideroca.shinian.core.model.TextStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 长按选区面板：选中文字颜色统计（多色/默认色/去重顺序/多块/对象/flow 兼容）。 */
class SelectionColorStatsTest {
    private val red = 0xFFFF0000.toInt()
    private val blue = 0xFF0000FF.toInt()
    private val green = 0xFF00AA00.toInt()

    private fun caret(stream: String, block: BlockId, off: Int, up: Boolean = false) = CaretPosition(
        pageIndex = 0,
        streamId = StreamId(stream),
        blockId = block,
        offsetInBlock = off,
        affinity = if (up) CaretAffinity.UPSTREAM else CaretAffinity.DOWNSTREAM
    )

    private fun singleStreamArticle(blocks: List<TextBlock>): Article = Article(
        id = "a",
        blocks = blocks.associateBy { it.id },
        logicalOrder = blocks.map { it.id },
        streams = listOf(
            TextStream(StreamId("main"), 0, StreamAnchor(0f, 0f), blocks.map { it.id })
        ),
        mediaPlacements = emptyMap()
    )

    @Test
    fun collectsColorsInFirstAppearanceOrderWithCounts() {
        val b1 = BlockId("b1")
        val b2 = BlockId("b2")
        val t1 = TextBlock(
            b1, "ab\ncd",
            spans = listOf(TextSpan(0, 2, TextStyle(color = red)))
        )
        val t2 = TextBlock(
            b2, "efg",
            spans = listOf(
                TextSpan(0, 1, TextStyle(color = blue)),
                TextSpan(1, 3, TextStyle(color = red))
            )
        )
        val article = singleStreamArticle(listOf(t1, t2))
        val stats = SelectionMath.textColorStats(article, caret("main", b1, 0, true), caret("main", b2, 3))
        assertEquals(7, stats.totalChars)
        assertTrue("应识别多种颜色", stats.hasMultipleColors)
        assertTrue(stats.isMixed)
        assertTrue(stats.hasDefault)
        assertTrue(stats.hasCustom)
        // 顺序：红（首次出现）→ 默认 → 蓝；红色跨块合并计数 2+2=4
        assertEquals(listOf<Int?>(red, null, blue), stats.colors.map { it.color })
        assertEquals(listOf(4, 2, 1), stats.colors.map { it.count })
        assertEquals(listOf(red, blue), stats.customColors)
    }

    @Test
    fun multiStreamSelectionUsesLogicalOrderAndDedupes() {
        val b1 = BlockId("b1")
        val b2 = BlockId("b2")
        val t1 = TextBlock(b1, "hi", spans = listOf(TextSpan(0, 2, TextStyle(color = red))))
        val t2 = TextBlock(b2, "ok", spans = listOf(TextSpan(0, 2, TextStyle(color = red))))
        val article = Article(
            id = "a",
            blocks = mapOf(b1 to t1, b2 to t2),
            logicalOrder = listOf(b1, b2),
            streams = listOf(
                TextStream(StreamId("s1"), 0, StreamAnchor(0f, 0f), listOf(b1)),
                TextStream(StreamId("s2"), 0, StreamAnchor(200f, 0f), listOf(b2))
            ),
            mediaPlacements = emptyMap()
        )
        val stats = SelectionMath.textColorStats(article, caret("s1", b1, 0, true), caret("s2", b2, 2))
        assertEquals(1, stats.colors.size)
        assertEquals(red, stats.colors[0].color)
        assertEquals(4, stats.colors[0].count)
        assertFalse(stats.hasDefault)
        assertEquals(listOf<Int?>(red), SelectionMath.selectedTextColors(article, caret("s1", b1, 0), caret("s2", b2, 2)))
    }

    @Test
    fun singleDefaultColorSelectionReportsDefaultOnly() {
        val b = BlockId("b")
        val t = TextBlock(b, "abc")
        val article = singleStreamArticle(listOf(t))
        val stats = SelectionMath.textColorStats(article, caret("main", b, 0, true), caret("main", b, 3))
        assertEquals(3, stats.totalChars)
        assertEquals(1, stats.colors.size)
        assertNull(stats.colors[0].color)
        assertTrue(stats.colors[0].isDefault)
        assertTrue(stats.hasDefault)
        assertFalse(stats.hasCustom)
        assertFalse(stats.hasMultipleColors)
    }

    @Test
    fun inlineObjectPlaceholderDoesNotBreakAndEmptySelectionReturnsEmpty() {
        val b = BlockId("b")
        val obj = InlineObject(BlockId("o"), 1, 2, 40f, -12f, 4f, "fold", mapOf("hidden" to "x"))
        val t = TextBlock(
            b, "a\uE000b",
            spans = listOf(TextSpan(2, 3, TextStyle(color = green))),
            objects = listOf(obj)
        )
        val article = singleStreamArticle(listOf(t))
        val stats = SelectionMath.textColorStats(article, caret("main", b, 0, true), caret("main", b, 3))
        assertEquals(3, stats.totalChars)
        assertEquals(listOf<Int?>(null, green), stats.colors.map { it.color })
        assertEquals(listOf(2, 1), stats.colors.map { it.count })

        val empty = SelectionMath.textColorStats(article, caret("main", b, 1), caret("main", b, 1))
        assertEquals(0, empty.totalChars)
        assertTrue(empty.colors.isEmpty())
    }
}
