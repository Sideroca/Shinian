package com.sideroca.shinian.core.layout

import com.sideroca.shinian.core.edit.EditorSession
import com.sideroca.shinian.core.layout.CaretAffinity
import com.sideroca.shinian.core.layout.CaretPosition
import com.sideroca.shinian.core.layout.LayoutMode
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
import org.junit.Assert.assertNotNull
import org.junit.Test

/** 空白虚拟光标与真实光标高度必须一致（不含行距额外量），避免空笔记首行/右下角空白光标大小不同。 */
class VirtualCaretSizeTest {
    private val measurer = object : TextMeasurer {
        override fun base(fontSizePx: Float) = TextMetrics(0f, -10f, 3f)
        override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) =
            TextMetrics(6f, -10f, 3f)
    }

    private val cfg = StreamLayoutConfig(
        contentWidth = 300f,
        baseFontPx = 10f,
        lineSpacingExtra = 6f, // 行距额外量：虚拟光标不应把它算进行高
        layoutMode = LayoutMode.POLYGON_V2,
        simpleFlow = true
    )

    private fun page(text: String): PageLayoutResult {
        val b = BlockId("b")
        val s = StreamId("main")
        val article = Article(
            id = "a",
            blocks = mapOf(b to TextBlock(b, text)),
            logicalOrder = listOf(b),
            streams = listOf(TextStream(s, 0, StreamAnchor(0f, 0f), listOf(b))),
            mediaPlacements = emptyMap()
        )
        return EditorSession(article).layout(cfg, measurer)
    }

    @Test
    fun emptyNoteFirstLineRealCaretAndBlankAreaVirtualCaretHaveSameHeight() {
        val p = page("")
        val real = p.resolveCaret(
            CaretPosition(0, StreamId("main"), BlockId("b"), 0, CaretAffinity.DOWNSTREAM, rowHint = 0)
        )
        val virtual = p.resolveCaret(
            CaretPosition(
                0, StreamId("main"), null, 0, CaretAffinity.DOWNSTREAM,
                virtualY = 120f, virtualX = 20f, virtualRowIndex = 4
            )
        )
        assertNotNull(real)
        assertNotNull(virtual)
        val realH = real!!.bottom - real.top
        val virtH = virtual!!.bottom - virtual.top
        assertEquals("空白虚拟光标应与真实光标同高", realH, virtH, 0.01f)
        assertEquals("高度应为字形自然高（descent-ascent=13），不含行距额外量 6", 13f, virtH, 0.01f)
    }

    @Test
    fun textLineCaretAndBlankBelowVirtualCaretHaveSameHeight() {
        val p = page("abc")
        val real = p.resolveCaret(
            CaretPosition(0, StreamId("main"), BlockId("b"), 1, CaretAffinity.DOWNSTREAM, rowHint = 0)
        )
        val virtual = p.resolveCaret(
            CaretPosition(
                0, StreamId("main"), null, 0, CaretAffinity.DOWNSTREAM,
                virtualY = 150f, virtualX = 30f, virtualRowIndex = 6
            )
        )
        assertNotNull(real)
        assertNotNull(virtual)
        assertEquals(real!!.bottom - real.top, virtual!!.bottom - virtual.top, 0.01f)
    }
}
