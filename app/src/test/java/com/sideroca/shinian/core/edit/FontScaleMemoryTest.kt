package com.sideroca.shinian.core.edit

import com.sideroca.shinian.core.action.BuiltInActions
import com.sideroca.shinian.core.action.EditorActionIds
import com.sideroca.shinian.core.action.EditorActionRegistry
import com.sideroca.shinian.core.layout.StreamLayoutConfig
import com.sideroca.shinian.core.layout.TextMeasurer
import com.sideroca.shinian.core.layout.TextMetrics
import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.StreamAnchor
import com.sideroca.shinian.core.model.StreamId
import com.sideroca.shinian.core.model.TextBlock
import com.sideroca.shinian.core.model.TextDefaults
import com.sideroca.shinian.core.model.TextStream
import com.sideroca.shinian.core.model.TextStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FontScaleMemoryTest {
    private class M : TextMeasurer {
        override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
        override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) = TextMetrics(10f, -10f, 3f)
    }

    @Test
    fun currentFontSizeWithoutSelectionAppliesToNextInputAndSurvivesBlankClick() {
        val b = BlockId("b")
        val article = Article(
            id = "font", blocks = mapOf(b to TextBlock(b, "abc")), logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(1f, 1f), listOf(b))),
            mediaPlacements = emptyMap()
        )
        val cfg = StreamLayoutConfig(300f, 10f, minTextWidth = 7f)
        val s = EditorSession(article, com.sideroca.shinian.core.layout.CaretPosition(0, StreamId("main"), b, 3))
        s.textDefaults = TextDefaults(fontScale = 1.2f)
        val page = s.layout(cfg, M())
        // 打开字号卡时看到的是默认字号 120%
        assertEquals(1.2f, s.styleAtSelectionStart().fontScale, 0.001f)
        // 当前字号设为 150%：无选区 -> 待用样式
        val reg = EditorActionRegistry(BuiltInActions.all)
        assertTrue(reg.execute(EditorActionIds.FONT_SIZE, s, "1.5"))
        assertTrue(s.pendingStyle != null)
        assertTrue(s.insertText("X", page))
        val block = s.article.blocks[s.caret!!.blockId] as TextBlock
        assertEquals(1.5f, TextStyleOps.styleAt(block, block.text.length - 1).fontScale, 0.001f)
        // 点空白后待用样式仍保留
        val page2 = s.layout(cfg, M())
        s.placeCaretAt(page2, 200f, 60f)
        assertTrue(s.insertText("Y", page2))
        val block2 = s.article.blocks[s.caret!!.blockId] as TextBlock
        assertEquals(1.5f, TextStyleOps.styleAt(block2, block2.text.length - 1).fontScale, 0.001f)
    }

    @Test
    fun selectionFontScaleOnlyChangesSelectedText() {
        val b = BlockId("b")
        val article = Article(
            id = "font2", blocks = mapOf(b to TextBlock(b, "abcd")), logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(1f, 1f), listOf(b))),
            mediaPlacements = emptyMap()
        )
        val cfg = StreamLayoutConfig(300f, 10f, minTextWidth = 7f)
        val s = EditorSession(article)
        s.setSelection(
            com.sideroca.shinian.core.layout.CaretPosition(0, StreamId("main"), b, 1),
            com.sideroca.shinian.core.layout.CaretPosition(0, StreamId("main"), b, 3)
        )
        s.layout(cfg, M())
        val reg = EditorActionRegistry(BuiltInActions.all)
        assertTrue(reg.execute(EditorActionIds.FONT_SIZE, s, "1.6"))
        val out = s.article.blocks[b] as TextBlock
        assertEquals(1f, TextStyleOps.styleAt(out, 0).fontScale, 0.001f)
        assertEquals(1.6f, TextStyleOps.styleAt(out, 1).fontScale, 0.001f)
        assertEquals(1.6f, TextStyleOps.styleAt(out, 2).fontScale, 0.001f)
        assertEquals(1f, TextStyleOps.styleAt(out, 3).fontScale, 0.001f)
    }
}
