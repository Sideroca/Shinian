package com.sideroca.shinian.core.edit

import com.sideroca.shinian.core.layout.ArticleLayout
import com.sideroca.shinian.core.layout.StreamLayoutConfig
import com.sideroca.shinian.core.layout.TextMeasurer
import com.sideroca.shinian.core.layout.TextMetrics
import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.StreamAnchor
import com.sideroca.shinian.core.model.StreamId
import com.sideroca.shinian.core.model.TextBlock
import com.sideroca.shinian.core.model.TextStream
import com.sideroca.shinian.core.model.TextStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NewPageTest {
    private class M : TextMeasurer {
        override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
        override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) = TextMetrics(10f, -10f, 3f)
    }

    @Test
    fun newPageAddsPageBreakEmptyStreamAndCanGoBack() {
        val b = BlockId("t0")
        val a = Article(
            id = "a",
            blocks = mapOf(b to TextBlock(b, "第一页")),
            logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(1f, 1f), listOf(b))),
            mediaPlacements = emptyMap()
        )
        val s = EditorSession(a)
        assertEquals(1, s.pageCount())
        val p = s.newPage()
        assertEquals(1, p)
        assertEquals(2, s.pageCount())
        assertEquals(1, s.pageIndex)
        assertTrue(s.article.validate().toString(), s.article.validate().isEmpty())
        assertTrue(s.article.blocks.values.any { it is com.sideroca.shinian.core.model.PageBreakBlock })
        assertTrue(s.insertText("第二页"))
        val cfg = StreamLayoutConfig(300f, 10f)
        val page1 = ArticleLayout.layout(s.article, 1, cfg, M())
        assertTrue(page1.streams.any { it.lines.any { l -> l.blockId == s.caret!!.blockId } })
        assertTrue(s.goToPage(0))
        assertEquals(0, s.pageIndex)
        assertTrue(s.undo()) // undo insertText on page1? undo stack: newPage snapshot then insert snapshot
        // further undo removes page
        assertTrue(s.undo())
        assertEquals(1, s.pageCount())
    }
}
