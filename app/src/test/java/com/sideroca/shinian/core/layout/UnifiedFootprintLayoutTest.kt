package com.sideroca.shinian.core.layout

import com.sideroca.shinian.core.edit.EditorSession
import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.MediaBlock
import com.sideroca.shinian.core.model.MediaKind
import com.sideroca.shinian.core.model.MediaPlacement
import com.sideroca.shinian.core.model.MediaShape
import com.sideroca.shinian.core.model.StreamAnchor
import com.sideroca.shinian.core.model.StreamId
import com.sideroca.shinian.core.model.TextBlock
import com.sideroca.shinian.core.model.TextStream
import com.sideroca.shinian.core.model.TextStyle
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UnifiedFootprintLayoutTest {
    private class M : TextMeasurer {
        override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
        override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) =
            TextMetrics(10f, -10f, 3f)
    }

    private val cfg = StreamLayoutConfig(
        contentWidth = 300f, baseFontPx = 10f, lineSpacingMultiplier = 1f, lineSpacingExtra = 0f,
        textMediaGapPx = 5f, minTextWidth = 7f, mediaVerticalPad = 0f,
        layoutMode = LayoutMode.POLYGON_V2,
        useDisplayShapeContour = true,
        simpleFlow = true
    )
    private val m = M()

    @Test
    fun uShapeNotchCreatesWritableSpanAndAcceptsText() {
        val b = BlockId("b"); val media = BlockId("m")
        val u = MediaPlacement(
            0, 100f, 0f, 100f, 100f,
            shape = MediaShape.CUSTOM,
            customPolygonPoints = "0,0;0.35,0;0.35,0.65;0.65,0.65;0.65,0;1,0;1,1;0,1"
        )
        val article = Article(
            id = "u", blocks = mapOf(
                b to TextBlock(b, "L".repeat(20)),
                media to MediaBlock(media, MediaKind.IMAGE)
            ),
            logicalOrder = listOf(b, media),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(1f, 1f), listOf(b))),
            mediaPlacements = mapOf(media to u)
        )
        val s = EditorSession(article)
        val page = s.layout(cfg, m)
        // 命中凹口中央（媒体轮廓外）应不是媒体，并能得到光标
        val hit = s.placeCaretAt(page, 150f, 20f)
        assertTrue("凹口应可落光标，实际 $hit", hit is PageHit.Caret)
        // 直接输入：应落在宽度约 140..160 的凹口 span，而不是左列/整行
        assertTrue(s.insertText("ab", page))
        val p2 = s.layout(cfg, m)
        val newLine = p2.streams.asSequence().flatMap { it.lines.asSequence() }
            .firstOrNull { l -> l.blockId != b && l.glyphs.isNotEmpty() }
            ?: p2.streams.asSequence().flatMap { it.lines.asSequence() }.firstOrNull { it.glyphs.isNotEmpty() && it.x0 >= 139f }
        assertNotNull("凹口输入后应有文字行", newLine)
        assertTrue("凹口行 x0 应在中间 span，实际 ${newLine!!.x0}", newLine.x0 >= 139.5f && newLine.x0 <= 141.0f)
        assertTrue("凹口行不能越过右臂，实际 ${newLine.x1}", newLine.x1 <= 160.5f)
    }
}
