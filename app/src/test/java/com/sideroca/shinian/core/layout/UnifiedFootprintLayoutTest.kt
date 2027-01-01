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
import org.junit.Assert.assertEquals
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
        // 点击凹口中间 x=150：按“点击 x 建横向区域”，新文字从 150 开始，不回到凹口左缘 140。
        assertTrue("凹口行 x0 应从点击 x 附近开始，实际 ${newLine!!.x0}", newLine.x0 >= 149.5f && newLine.x0 <= 151.0f)
        assertTrue("凹口行不能越过右臂，实际 ${newLine.x1}", newLine.x1 <= 160.5f)
    }

    @Test
    fun rightSideMediaStillAllowsWritableFullWidthRegionBelowMedia() {
        val b = BlockId("b"); val mid = BlockId("m")
        val article = Article(
            id = "q24",
            blocks = mapOf(b to TextBlock(b, "L".repeat(80)), mid to MediaBlock(mid, MediaKind.IMAGE)),
            logicalOrder = listOf(b, mid),
            streams = listOf(TextStream(
                StreamId("left"), 0, StreamAnchor(1f, 1f), listOf(b),
                com.sideroca.shinian.core.model.StreamHome(0f, 195f, 0f, 1e7f)
            )),
            mediaPlacements = mapOf(mid to MediaPlacement(0, 200f, 0f, 100f, 100f))
        )
        val s = EditorSession(article)
        val page = s.layout(cfg, m)
        val bottomRegion = page.streams.map { it.region }.firstOrNull {
            it.x1 >= 299f && it.width > 250f && it.y0 >= 100f - 0.5f
        }
        assertTrue("媒体下方应存在全宽文字区域/合成流，实际=${page.streams.map { it.region }}", bottomRegion != null)
        val hit = s.placeCaretAt(page, 250f, 130f)
        assertTrue("点媒体下方应落光标，实际=$hit", hit is PageHit.Caret)
        val hitPos = (hit as PageHit.Caret).position
        assertTrue("点媒体下方不应被送回左侧窄列，stream=${hitPos.streamId}", hitPos.streamId != StreamId("left"))
        assertTrue(s.insertText("ABCDE", page))
        val p2 = s.layout(cfg, m)
        val newLine = p2.streams.asSequence().flatMap { it.lines.asSequence() }
            .firstOrNull { l -> l.blockId != b && l.glyphs.isNotEmpty() }
        assertNotNull("媒体下方输入应产生文字行", newLine)
        assertTrue("媒体下方文字行应可用全宽，实际 x1=${newLine!!.x1}", newLine.x1 >= 299f - 0.5f || newLine.glyphs.last().x + newLine.glyphs.last().width > 195f)
    }

    @Test
    fun q24ClickBelowRightMediaStartsNewFullWidthColumnAtClickX() {
        val b = BlockId("b"); val mid = BlockId("m")
        val article = Article(
            id = "q24-detail",
            blocks = mapOf(b to TextBlock(b, "abcde"), mid to MediaBlock(mid, MediaKind.IMAGE)),
            logicalOrder = listOf(b, mid),
            streams = listOf(TextStream(
                StreamId("left"), 0, StreamAnchor(1f, 1f), listOf(b),
                com.sideroca.shinian.core.model.StreamHome(0f, 195f, 0f, 1e7f)
            )),
            mediaPlacements = mapOf(mid to MediaPlacement(0, 200f, 0f, 100f, 100f))
        )
        val s = EditorSession(article)
        val page = s.layout(cfg, m)
        val hit = s.placeCaretAt(page, 250f, 105f)
        assertTrue(hit is PageHit.Caret)
        val pos = (hit as PageHit.Caret).position
        assertEquals(null, pos.blockId)
        assertEquals("点击 x 应被保留为 virtualX", 250f, pos.virtualX ?: -1f, 0.5f)
        assertTrue(s.insertText("测试", page))
        val p2 = s.layout(cfg, m)
        val newLine = p2.streams.asSequence().flatMap { it.lines.asSequence() }
            .firstOrNull { it.blockId != b && it.glyphs.isNotEmpty() }
        assertNotNull(newLine)
        assertEquals("新文字应从点击 x 开始（不是整行最左）", 250f, newLine!!.x0, 0.5f)
        val newStream = s.article.streams.firstOrNull { it.id == s.caret!!.streamId }
        assertNotNull("应建立固定横向区域", newStream)
        assertEquals(250f, newStream!!.home!!.x0, 0.5f)
        assertEquals(300f, newStream.home!!.x1, 0.5f)
    }

    @Test
    fun simpleFlowBlankRightOfShortLineStartsRightColumnWhileNearEndAppends() {
        val t = BlockId("t")
        val article = Article(
            id = "right-blank",
            blocks = mapOf(t to TextBlock(t, "ikjj")),
            logicalOrder = listOf(t),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(1f, 1f), listOf(t))),
            mediaPlacements = emptyMap()
        )
        val s = EditorSession(article)
        val page0 = s.layout(cfg, m)
        val far = s.placeCaretAt(page0, 200f, 5f) as PageHit.Caret
        assertEquals(null, far.position.blockId)
        assertEquals(200f, far.position.virtualX ?: -1f, 0.5f)
        assertTrue(s.insertText("右", page0))
        val p2 = s.layout(cfg, m)
        val rightLine = p2.streams.asSequence().flatMap { it.lines.asSequence() }
            .firstOrNull { it.blockId != t && it.glyphs.isNotEmpty() }
        assertNotNull(rightLine)
        assertEquals(200f, rightLine!!.x0, 0.5f)
        val oldLine = p2.streams.asSequence().flatMap { it.lines.asSequence() }.firstOrNull { it.blockId == t }
        assertNotNull(oldLine)
        assertEquals(0f, oldLine!!.x0, 0.5f)
        val near = s.placeCaretAt(p2, 45f, 5f) as PageHit.Caret
        assertEquals(t, near.position.blockId)
        assertTrue(s.insertText("X", p2))
        val oldText = (s.article.blocks[t] as TextBlock).text
        assertEquals("ikjjX", oldText)
    }

    @Test
    fun blankClickTooCloseToRightEdgeClampsToWritableWidth() {
        val b = BlockId("b")
        val article = Article(
            id = "edge", blocks = mapOf(b to TextBlock(b, "ikjj")), logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(1f, 1f), listOf(b))),
            mediaPlacements = emptyMap()
        )
        val s = EditorSession(article)
        val page = s.layout(cfg, m)
        val hit = s.placeCaretAt(page, 299f, 5f) as PageHit.Caret
        val vx = hit.position.virtualX ?: -1f
        assertTrue("太靠右应左夹到能放最小字宽的起点，实际 $vx", vx <= 300f - 7f + 0.5f && vx >= 0f)
    }
}
