package com.sideroca.shinian.core.layout

import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.InlineObject
import com.sideroca.shinian.core.model.MediaBlock
import com.sideroca.shinian.core.model.MediaKind
import com.sideroca.shinian.core.model.MediaPlacement
import com.sideroca.shinian.core.model.StreamAnchor
import com.sideroca.shinian.core.model.StreamId
import com.sideroca.shinian.core.model.TextBlock
import com.sideroca.shinian.core.model.TextSpan
import com.sideroca.shinian.core.model.TextStream
import com.sideroca.shinian.core.model.TextStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 终局核心 C1 验收：多文字流独立排版 + 完整光标命中。
 * 纯 JVM 测试，不依赖 Android/Robolectric。
 */
class ArticleLayoutTest {

    private class FixedMeasurer : TextMeasurer {
        override fun base(fontSizePx: Float): TextMetrics =
            TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)

        override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle): TextMetrics =
            TextMetrics(fontSizePx, -fontSizePx, fontSizePx * 0.3f)
    }

    private val cfg = StreamLayoutConfig(
        contentWidth = 300f,
        baseFontPx = 10f,
        lineSpacingMultiplier = 1f,
        lineSpacingExtra = 0f,
        textMediaGapPx = 5f,
        minTextWidth = 7f,
        mediaVerticalPad = 0f
    )

    private val measurer = FixedMeasurer()
    private val leftId = StreamId("left")
    private val rightId = StreamId("right")
    private val belowId = StreamId("below")

    private fun mediaBlockAndPlacement(
        id: BlockId = BlockId("m"),
        x: Float = 100f, y: Float = 0f, w: Float = 100f, h: Float = 80f
    ): Pair<MediaBlock, MediaPlacement> =
        MediaBlock(id, MediaKind.IMAGE) to MediaPlacement(0, x, y, w, h)

    private fun articleWithMiddleMedia(
        leftText: String? = null,
        rightText: String? = null,
        belowText: String? = null,
        mediaH: Float = 80f,
        extraBlocks: List<TextBlock> = emptyList()
    ): Article {
        val (mb, mp) = mediaBlockAndPlacement(h = mediaH)
        val blocks = LinkedHashMap<BlockId, com.sideroca.shinian.core.model.ContentBlock>()
        val order = ArrayList<BlockId>()
        val streams = ArrayList<TextStream>()

        val leftBlocks = ArrayList<BlockId>()
        if (leftText != null) {
            val b = TextBlock(BlockId("leftText"), leftText)
            blocks[b.id] = b; order.add(b.id); leftBlocks.add(b.id)
        }
        blocks[mb.id] = mb; order.add(mb.id)
        val rightBlocks = ArrayList<BlockId>()
        if (rightText != null) {
            val b = TextBlock(BlockId("rightText"), rightText)
            blocks[b.id] = b; order.add(b.id); rightBlocks.add(b.id)
        }
        val belowBlocks = ArrayList<BlockId>()
        if (belowText != null) {
            val b = TextBlock(BlockId("belowText"), belowText)
            blocks[b.id] = b; order.add(b.id); belowBlocks.add(b.id)
        }
        for (b in extraBlocks) { blocks[b.id] = b; order.add(b.id); belowBlocks.add(b.id) }

        streams.add(TextStream(leftId, 0, StreamAnchor(1f, 1f), leftBlocks))
        streams.add(TextStream(rightId, 0, StreamAnchor(299f, 1f), rightBlocks))
        streams.add(TextStream(belowId, 0, StreamAnchor(1f, mediaH + 5f), belowBlocks))
        return Article(
            id = "a",
            blocks = blocks,
            logicalOrder = order,
            streams = streams,
            mediaPlacements = mapOf(mb.id to mp)
        )
    }

    private fun layout(
        article: Article,
        fallback: Map<StreamId, StreamId> = emptyMap()
    ): PageLayoutResult = ArticleLayout.layout(article, 0, cfg, measurer, fallback)

    @Test
    fun blankClickInRightRegionKeepsClickedRowAndSnapsToRegionLeft() {
        val article = articleWithMiddleMedia()
        assertTrue(article.validate().toString(), article.validate().isEmpty())
        val page = layout(article)

        // 右区 x=205..300，行高 13；点击右区第 3 行内部（y=35），横坐标手指在 250。
        val hit = page.hitTest(250f, 35f)
        assertTrue(hit is PageHit.Caret)
        val pos = (hit as PageHit.Caret).position
        assertEquals(rightId, pos.streamId)
        assertEquals(null, pos.blockId)
        assertTrue(pos.isVirtual)
        assertEquals(2, pos.virtualRowIndex)
        assertNotNull(pos.virtualY)

        val geo = page.resolveCaret(pos)!!
        assertTrue(geo.isVirtual)
        assertEquals(205f, geo.x, 0.01f)   // 归到右区最左，不是手指 x=250
        assertEquals(26f, geo.top, 0.01f)  // 第 3 行（0,13,26），不是第 1 行 0
        assertEquals(13f, (geo.bottom - geo.top), 0.01f)
    }

    @Test
    fun existingTextClickMapsPreciselyToOffsetAndRow() {
        val article = articleWithMiddleMedia(leftText = "abcd")
        val page = layout(article)
        // 左区 x=0..95；a=0..10,b=10..20,c=20..30,d=30..40。x=24 在 c 左半 → offset=2。
        val pos = page.caretForClick(24f, 5f)!!
        assertEquals(leftId, pos.streamId)
        assertEquals(BlockId("leftText"), pos.blockId)
        assertEquals(2, pos.offsetInBlock)
        assertEquals(0, pos.rowHint)
        val geo = page.resolveCaret(pos)!!
        assertEquals(20f, geo.x, 0.01f)

        // x=36 在 d 右半 → offset=4（行尾）。
        val end = page.caretForClick(36f, 5f)!!
        assertEquals(4, end.offsetInBlock)
        val endGeo = page.resolveCaret(end)!!
        assertEquals(40f, endGeo.x, 0.01f)
    }

    @Test
    fun leftAndRightStreamsLayoutIndependentlyFromTheirOwnTops() {
        val article = articleWithMiddleMedia(
            leftText = "L".repeat(20),
            rightText = "RRRRR"
        )
        val page = layout(article)
        val left = page.stream(leftId)!!
        val right = page.stream(rightId)!!
        // 左区宽 95 → 每行 9 个字符；20 个字符 = 3 行，行顶 0,13,26。
        assertEquals(3, left.lines.size)
        assertEquals(9, left.lines[0].glyphs.size)
        assertEquals(9, left.lines[1].glyphs.size)
        assertEquals(2, left.lines[2].glyphs.size)
        assertEquals(0f, left.lines[0].y, 0.01f)
        assertEquals(13f, left.lines[1].y, 0.01f)
        assertEquals(26f, left.lines[2].y, 0.01f)
        // 右流只有一行，仍从自己区域顶部 0 开始，不被左流 3 行推走。
        assertEquals(1, right.lines.size)
        assertEquals(0f, right.lines[0].y, 0.01f)
        assertEquals(205f, right.lines[0].x0, 0.01f)

        // 两流在 y=30 处都能独立命中：点击左侧应进左流第 3 行，点击右侧应进右流。
        val leftHit = page.caretForClick(20f, 30f)!!
        assertEquals(leftId, leftHit.streamId)
        assertEquals(2, leftHit.rowHint)
        val rightHit = page.caretForClick(220f, 5f)!!
        assertEquals(rightId, rightHit.streamId)
        assertEquals(0, rightHit.rowHint)
    }

    @Test
    fun softOverflowLineRoutesRemainingFragmentToBelowStreamAfterOverflowBottom() {
        val article = articleWithMiddleMedia(leftText = "a".repeat(70))
        val page = layout(article, fallback = mapOf(leftId to belowId))
        val left = page.stream(leftId)!!
        val below = page.stream(belowId)!!

        // 左区高 80、行高 13：行顶 0,13,26,39,52,65,78 共 7 行；第 7 行底 91 越过 80。
        assertEquals(7, left.lines.size)
        assertTrue(left.lines.last().softOverflow)
        assertEquals(78f, left.lines.last().y, 0.01f)
        assertEquals(91f, left.lines.last().bottom, 0.01f)

        // 剩余 7 字交给媒体下方整行流，从越界行底部 91 开始，不压进特殊带。
        assertTrue(left.pending.isNotEmpty())
        assertEquals(1, below.lines.size)
        assertEquals(91f, below.lines[0].y, 0.01f)
        assertEquals(BlockId("leftText"), below.lines[0].blockId)
        assertEquals(63, below.lines[0].startOffset)
        assertEquals(70, below.lines[0].endOffset)
        assertEquals(0, page.issues.size)
    }

    @Test
    fun clickBelowExistingTextInStreamKeepsRelativeRowNotTop() {
        val b = BlockId("t")
        val article = Article(
            id = "plain",
            blocks = mapOf(b to TextBlock(b, "abc")),
            logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(0f, 0f), listOf(b))),
            mediaPlacements = emptyMap()
        )
        val page = layout(article)
        // 文本一行 y=0..13；点 y=35 → 距内容底 22，floor(22/13)=1 → 虚拟行顶 13+13=26。
        val pos = page.caretForClick(120f, 35f)!!
        assertTrue(pos.isVirtual)
        assertEquals(StreamId("main"), pos.streamId)
        val geo = page.resolveCaret(pos)!!
        assertEquals(0f, geo.x, 0.01f)
        assertEquals(26f, geo.top, 0.01f)
        assertEquals(2, pos.virtualRowIndex)
    }

    @Test
    fun emptyTextBlockProducesClickableGhostLine() {
        val b = BlockId("empty")
        val article = Article(
            id = "empty",
            blocks = mapOf(b to TextBlock(b, "")),
            logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(0f, 0f), listOf(b))),
            mediaPlacements = emptyMap()
        )
        val page = layout(article)
        val s = page.stream(StreamId("main"))!!
        assertEquals(1, s.lines.size)
        assertTrue(s.lines[0].isGhost)
        assertEquals(0, s.lines[0].startOffset)
        assertEquals(0, s.lines[0].endOffset)
        val hit = page.hitTest(50f, 4f)
        assertTrue(hit is PageHit.Caret)
        val pos = (hit as PageHit.Caret).position
        assertEquals(b, pos.blockId)
        assertEquals(0, pos.offsetInBlock)
        assertFalse(pos.isVirtual)
    }

    @Test
    fun mixedFontSizeUsesActualLineHeight() {
        val b = BlockId("mix")
        val block = TextBlock(
            id = b,
            text = "ab",
            spans = listOf(TextSpan(0, 1, TextStyle(fontScale = 2f)))
        )
        val article = Article(
            id = "mix",
            blocks = mapOf(b to block),
            logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(0f, 0f), listOf(b))),
            mediaPlacements = emptyMap()
        )
        val line = layout(article).stream(StreamId("main"))!!.lines.single()
        assertEquals(20f, line.glyphs[0].width, 0.01f)
        assertEquals(10f, line.glyphs[1].width, 0.01f)
        // 行高按最高字符：20 + 6 = 26（不是基准 13）。
        assertEquals(26f, line.height, 0.01f)
        assertEquals(-20f, line.glyphs[0].ascent, 0.01f)
    }

    @Test
    fun inlineObjectParticipatesInWidthAndLineHeight() {
        val b = BlockId("obj")
        val objId = BlockId("fold1")
        val block = TextBlock(
            id = b,
            text = "a\uFFFCb",
            objects = listOf(InlineObject(objId, 1, 2, width = 40f, ascent = -18f, descent = 2f, kind = "fold"))
        )
        val article = Article(
            id = "obj",
            blocks = mapOf(b to block),
            logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(0f, 0f), listOf(b))),
            mediaPlacements = emptyMap()
        )
        val line = layout(article).stream(StreamId("main"))!!.lines.single()
        assertEquals(3, line.glyphs.size)
        assertEquals(40f, line.glyphs[1].width, 0.01f)
        assertEquals(objId, line.glyphs[1].inlineObjectId)
        // ascent min(-10,-18)=-18，descent max(3,2)=3 → 行高 21。
        assertEquals(21f, line.height, 0.01f)
    }

    @Test
    fun mediaHitTakesPriorityOverTextRegions() {
        val page = layout(articleWithMiddleMedia(leftText = "abc"))
        val hit = page.hitTest(140f, 40f)
        assertTrue(hit is PageHit.Media)
        assertEquals(BlockId("m"), (hit as PageHit.Media).blockId)
        assertTrue(hit.before)
    }
}
