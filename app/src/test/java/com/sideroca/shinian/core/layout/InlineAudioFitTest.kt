package com.sideroca.shinian.core.layout

import com.sideroca.shinian.core.flow.FlowLayoutEngine
import com.sideroca.shinian.core.flow.FlowPoint
import com.sideroca.shinian.core.flow.FlowRegion
import com.sideroca.shinian.core.flow.FlowRing
import com.sideroca.shinian.core.model.*
import org.junit.Assert.*
import org.junit.Test

class InlineAudioFitTest {
    private val meas = object : TextMeasurer {
        override fun base(fontSizePx: Float) = TextMetrics(0f, -10f, 3f)
        override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) = TextMetrics(10f, -10f, 3f)
    }

    private fun region(w: Float) = FlowRegion("r", 0, listOf(FlowRing(listOf(
        FlowPoint(0f, 0f), FlowPoint(w, 0f), FlowPoint(w, 120f), FlowPoint(0f, 120f)
    ))), 0, referenceWidth = w)

    @Test fun audioBarWiderThanFlowRegionIsClampedInsideNoOffscreen() {
        val b = BlockId("b")
        val block = TextBlock(
            b, "abc\uE004",
            objects = listOf(InlineObject(BlockId("o"), 3, 4, 170f, -14f, 4f, "audio"))
        )
        val article = Article("a", blocks = mapOf(b to block), logicalOrder = listOf(b),
            streams = emptyList(), mediaPlacements = emptyMap(), flowRegions = listOf(region(80f)))
        val res = FlowLayoutEngine.layoutSequence(listOf(region(80f)), listOf(b to 0..3), article,
            FlowLayoutEngine.Options(80f, 10f, defaultLineHeight = 13f), meas)
        val objGlyph = res.lines.flatMap { it.glyphs }.first { it.inlineObjectId != null }
        assertTrue("音频条不得超出区域/屏幕右缘: x=${objGlyph.x} w=${objGlyph.width}", objGlyph.x + objGlyph.width <= 80.01f)
        assertTrue("音频条宽度应被收窄到可用行宽", objGlyph.width <= 80f && objGlyph.width >= 0f)
        // 对象数据本身不被改窄
        assertEquals(170f, block.objects.single().width, 0.01f)
    }

    @Test fun audioBarWrapsToNextLineAndStillFitsWhenNearRightEdge() {
        val b = BlockId("b")
        // 8 个字符宽 80，正好一行；音频在行尾换到下一行，宽度 170 超过 80 时被夹到 80
        val block = TextBlock(
            b, "abcdefgh\uE004",
            objects = listOf(InlineObject(BlockId("o"), 8, 9, 170f, -14f, 4f, "audio"))
        )
        val article = Article("a", blocks = mapOf(b to block), logicalOrder = listOf(b),
            streams = emptyList(), mediaPlacements = emptyMap(), flowRegions = listOf(region(80f)))
        val res = FlowLayoutEngine.layoutSequence(listOf(region(80f)), listOf(b to 0..8), article,
            FlowLayoutEngine.Options(80f, 10f, defaultLineHeight = 13f), meas)
        val objGlyph = res.lines.flatMap { it.glyphs }.first { it.inlineObjectId != null }
        assertTrue(objGlyph.x + objGlyph.width <= 80.01f)
        val objLine = res.lines.first { ln -> ln.glyphs.any { it.inlineObjectId != null } }
        assertTrue("近右缘放不下时音频应换行", objLine.y >= 13f - 0.01f)
    }
}
