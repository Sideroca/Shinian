package com.sideroca.shinian.core.edit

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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 编辑器正文搜索：全文顺序/大小写/摘要/自定义字色标记/对象占位跳过/选区跳转。 */
class ArticleSearchTest {
    private val red = 0xFFFF0000.toInt()

    private fun sampleArticle(): Article {
        val b1 = BlockId("b1")
        val b2 = BlockId("b2")
        val t1 = TextBlock(b1, "Hello world\nHELLO")
        val t2 = TextBlock(
            b2, "say hello",
            spans = listOf(TextSpan(4, 9, TextStyle(color = red)))
        )
        return Article(
            id = "a",
            blocks = mapOf(b1 to t1, b2 to t2),
            logicalOrder = listOf(b1, b2),
            streams = listOf(
                TextStream(StreamId("main"), 0, StreamAnchor(0f, 0f), listOf(b1, b2))
            ),
            mediaPlacements = emptyMap()
        )
    }

    @Test
    fun findAllReturnsMatchesInLogicalOrderWithSnippetsAndColorFlag() {
        val article = sampleArticle()
        val hits = ArticleSearch.findAll(article, "hello")
        assertEquals(3, hits.size)
        assertEquals(listOf("b1", "b1", "b2"), hits.map { it.blockId.value })
        assertEquals(listOf(0, 12, 4), hits.map { it.start })
        assertEquals(listOf(5, 17, 9), hits.map { it.end })
        assertEquals(listOf(0, 1, 2), hits.map { it.index })
        assertFalse(hits[0].hasCustomColor)
        assertFalse(hits[1].hasCustomColor)
        assertTrue("红字命中应标记为显式字色", hits[2].hasCustomColor)
        // 摘要关键词偏移与原文大小写一致
        for (h in hits) {
            assertEquals("hello", h.snippet.substring(h.snippetMatchStart, h.snippetMatchEnd).lowercase())
            assertNotNull(ArticleSearch.snippetHighlight(h))
        }
        // 换行在摘要里压成空格
        assertFalse(hits[0].snippet.contains('\n'))
    }

    @Test
    fun caseSensitiveAndFallbackLowercaseMatching() {
        val article = sampleArticle()
        assertEquals(1, ArticleSearch.findAll(article, "HELLO", caseSensitive = true).size)
        assertEquals(3, ArticleSearch.findAll(article, "hello", caseSensitive = false).size)
        assertTrue(ArticleSearch.findAll(article, "").isEmpty())
        assertTrue(ArticleSearch.findAll(article, "hello", maxMatches = 1).size == 1)
    }

    @Test
    fun snippetGetsEllipsisAndHighlightOffsets() {
        val text = "0123456789abcdefghijKLMNOPQRSTUVWXYZabcdefghij0123456789"
        val hit = text.indexOf("KLMNOP")
        val (snippet, ms, me) = ArticleSearch.snippetFor(text, hit, hit + 6, radius = 5)
        assertTrue(snippet.startsWith("…"))
        assertTrue(snippet.endsWith("…"))
        assertEquals("KLMNOP", snippet.substring(ms, me))
        assertTrue(snippet.length <= 6 + 5 * 2 + 2)
    }

    @Test
    fun matchesInsideInlineObjectPlaceholderAreSkipped() {
        val b = BlockId("b")
        val obj = InlineObject(BlockId("o"), 2, 3, 30f, -10f, 3f, "fold", mapOf("hidden" to "x"))
        val t = TextBlock(b, "ab\uE000cd", objects = listOf(obj))
        val article = Article(
            id = "a",
            blocks = mapOf(b to t),
            logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(0f, 0f), listOf(b))),
            mediaPlacements = emptyMap()
        )
        assertTrue(ArticleSearch.findAll(article, "b\uE000c").isEmpty())
        val normal = ArticleSearch.findAll(article, "cd")
        assertEquals(1, normal.size)
        assertEquals(3, normal[0].start)
    }

    @Test
    fun selectionForAndSessionSelectTextRangeJumpToMatch() {
        val article = sampleArticle()
        val hits = ArticleSearch.findAll(article, "hello")
        val last = hits[2]
        val pair = ArticleSearch.selectionFor(article, last)
        assertNotNull(pair)
        assertEquals(4, pair!!.first.offsetInBlock)
        assertEquals(9, pair.second.offsetInBlock)
        assertNull(ArticleSearch.selectionFor(article, last.copy(blockId = BlockId("missing"))))

        val session = EditorSession(article)
        assertTrue(session.selectTextRange(last.blockId, last.start, last.end))
        assertTrue(session.hasSelection())
        assertEquals("hello", session.selectedTextForCopy())
        // 无选区/非法范围拒绝
        assertFalse(session.selectTextRange(last.blockId, 5, 5))
    }
}
