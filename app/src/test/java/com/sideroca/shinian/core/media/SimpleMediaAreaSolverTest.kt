package com.sideroca.shinian.core.media

import com.sideroca.shinian.core.edit.EditorSession
import com.sideroca.shinian.core.layout.ArticleLayout
import com.sideroca.shinian.core.layout.CaretAffinity
import com.sideroca.shinian.core.layout.CaretPosition
import com.sideroca.shinian.core.layout.StreamLayoutConfig
import com.sideroca.shinian.core.layout.TextMeasurer
import com.sideroca.shinian.core.layout.TextMetrics
import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.MediaBlock
import com.sideroca.shinian.core.model.MediaGeometry
import com.sideroca.shinian.core.model.MediaKind
import com.sideroca.shinian.core.model.MediaPlacement
import com.sideroca.shinian.core.model.StreamAnchor
import com.sideroca.shinian.core.model.StreamId
import com.sideroca.shinian.core.model.TextBlock
import com.sideroca.shinian.core.model.TextStream
import com.sideroca.shinian.core.model.TextStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** simpleFlow 单向几何媒体面积求解回归（不读 hasTextBelow / ghost / 行高）。 */
class SimpleMediaAreaSolverTest {

    private class M : TextMeasurer {
        override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
        override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) =
            TextMetrics(10f, -10f, 3f)
    }

    private val cfg = StreamLayoutConfig(
        contentWidth = 300f,
        baseFontPx = 10f,
        lineSpacingMultiplier = 1f,
        lineSpacingExtra = 0f,
        textMediaGapPx = 5f,
        minTextWidth = 7f,
        mediaVerticalPad = 0f,
        simpleFlow = true
    )
    private val m = M()
    private val gap = 5f
    private val cw = 300f

    private fun article(
        text: String,
        media: Map<BlockId, MediaPlacement> = emptyMap(),
        extraBlocks: Map<BlockId, com.sideroca.shinian.core.model.ContentBlock> = emptyMap(),
        blockId: BlockId = BlockId("t0"),
        streamId: StreamId = StreamId("main")
    ): Article {
        val blocks = LinkedHashMap<BlockId, com.sideroca.shinian.core.model.ContentBlock>()
        blocks[blockId] = TextBlock(blockId, text)
        blocks.putAll(extraBlocks)
        val order = ArrayList<BlockId>()
        order.add(blockId)
        order.addAll(media.keys)
        return Article(
            id = "audit",
            blocks = blocks,
            logicalOrder = order,
            streams = listOf(TextStream(streamId, 0, StreamAnchor(1f, 1f), listOf(blockId))),
            mediaPlacements = media
        )
    }

    private fun layout(a: Article) = ArticleLayout.layout(a, 0, cfg, m)

    private fun caretAtLine(
        page: com.sideroca.shinian.core.layout.PageLayoutResult,
        blockId: BlockId,
        streamId: StreamId,
        offset: Int,
        rowIndex: Int
    ) = CaretPosition(0, streamId, blockId, offset, CaretAffinity.DOWNSTREAM, rowHint = rowIndex)

    @Test
    fun emptyNotePortraitVideoUsesNaturalRatioNotLineHeight() {
        val b = BlockId("t0")
        val page = layout(article("", blockId = b))
        val caret = caretAtLine(page, b, StreamId("main"), 0, 0)
        val r = SimpleMediaAreaSolver.solve(page, caret, 1080f, 1920f, cw, gap) ?: error("solve null")
        assertEquals(0f, r.x, 0.01f)
        assertEquals(0f, r.y, 0.01f)
        assertEquals(cw - gap, r.width, 0.01f)
        assertEquals((cw - gap) * 1920f / 1080f, r.height, 0.05f)
        assertEquals(1080f / 1920f, r.width / r.height, 0.001f)
        assertTrue("高度不能塌成一行行高(13)，实际 ${r.height}", r.height > 13f * 5f)
    }

    @Test
    fun emptyNoteLandscapeVideoUsesNaturalRatioNotLineHeight() {
        val b = BlockId("t0")
        val page = layout(article("", blockId = b))
        val caret = caretAtLine(page, b, StreamId("main"), 0, 0)
        val r = SimpleMediaAreaSolver.solve(page, caret, 1920f, 1080f, cw, gap) ?: error("solve null")
        assertEquals(cw - gap, r.width, 0.01f)
        assertEquals((cw - gap) * 1080f / 1920f, r.height, 0.05f)
        assertEquals(1920f / 1080f, r.width / r.height, 0.001f)
        assertTrue("高度不能塌成一行行高，实际 ${r.height}", r.height > 13f * 2f)
    }

    @Test
    fun emptyNoteRotatedVideoDimensionsKeepRatioAndDoNotShrinkToOneGlyph() {
        // 竖屏视频经方向归一化后的显示尺寸 1080x1920；不得被行高上限压成一行字高。
        val b = BlockId("t0")
        val page = layout(article("", blockId = b))
        val caret = caretAtLine(page, b, StreamId("main"), 0, 0)
        val r = SimpleMediaAreaSolver.solve(page, caret, 1080f, 1920f, cw, gap) ?: error("solve null")
        assertEquals(1080f / 1920f, r.width / r.height, 0.001f)
        assertTrue(r.height > 13f * 5f)
        // 再模拟 device 已旋转 + 代码再交换的横屏尺寸：仍按宽度等比，不能变成一字高。
        val swapped = SimpleMediaAreaSolver.solve(page, caret, 1920f, 1080f, cw, gap) ?: error("swapped null")
        assertTrue(swapped.height > 13f * 2f)
        assertEquals(1920f / 1080f, swapped.width / swapped.height, 0.001f)
    }

    @Test
    fun firstLineTextSecondBlankLineVideoNotLimitedByLineHeight() {
        // 第三行还有文字（模拟 hasTextBelow=true 的旧触发条件）：新模型不得压成单字大小。
        val b = BlockId("t0")
        val page = layout(article("hello\n\nworld", blockId = b))
        val lines = page.stream(StreamId("main"))!!.lines
        assertEquals(3, lines.size)
        val blank = lines.first { it.glyphs.isEmpty() }
        val caret = caretAtLine(page, b, StreamId("main"), blank.startOffset, blank.rowIndex)
        val r = SimpleMediaAreaSolver.solve(page, caret, 1080f, 1920f, cw, gap) ?: error("solve null")
        assertEquals(blank.y, r.y, 0.01f)
        assertEquals(cw - gap, r.width, 0.01f)
        assertEquals((cw - gap) * 1920f / 1080f, r.height, 0.05f)
        assertTrue("空行插视频不应被行高限成单字高，实际 ${r.height}", r.height > 13f * 5f)
    }

    @Test
    fun existingRightMediaInsertLeftStaysLeftWithoutOverlap() {
        val b = BlockId("t0")
        val mid = BlockId("m0")
        val media = mapOf(mid to MediaPlacement(0, 180f, 0f, 100f, 60f))
        val page = layout(
            article(
                "abcdefghij",
                media = media,
                extraBlocks = mapOf(mid to MediaBlock(mid, MediaKind.IMAGE)),
                blockId = b
            )
        )
        val line = page.stream(StreamId("main"))!!.lines.first { it.glyphs.isNotEmpty() }
        assertEquals(175f, line.x1, 0.01f)
        val caret = caretAtLine(page, b, StreamId("main"), 3, line.rowIndex)
        val anchor = SimpleMediaAreaSolver.anchorFor(page, caret, gap) ?: error("anchor null")
        assertEquals(35f, anchor.mediaX, 0.01f) // caretX=30 + gap 5
        val r = SimpleMediaAreaSolver.solve(page, caret, 200f, 100f, cw, gap) ?: error("solve null")
        assertEquals(35f, r.x, 0.01f)
        assertEquals(35f + 140f, r.x + r.width, 0.01f)
        assertEquals(200f / 100f, r.width / r.height, 0.001f)
        val mediaBox = MediaGeometry.occupancyBox(media[mid]!!)
        assertTrue("新媒体不能压到右侧已有媒体", r.x + r.width <= 175f + 0.01f)
        assertTrue(r.x + r.width <= mediaBox.left - gap + 0.01f)
        assertTrue(r.x + r.width <= cw + 0.01f)
    }

    @Test
    fun betweenGlyphsUsesMediaXEqualsCaretXPlusGapAndNaturalSize() {
        val b = BlockId("t0")
        val page = layout(article("abcdef", blockId = b))
        val line = page.stream(StreamId("main"))!!.lines.first()
        val caret = caretAtLine(page, b, StreamId("main"), 3, line.rowIndex)
        val anchor = SimpleMediaAreaSolver.anchorFor(page, caret, gap) ?: error("anchor null")
        assertFalse(anchor.caretAtLineStart)
        assertEquals(30f, anchor.caretX, 0.01f)
        assertEquals(35f, anchor.mediaX, 0.01f)
        val r = SimpleMediaAreaSolver.solve(page, caret, 200f, 100f, cw, gap) ?: error("solve null")
        assertEquals(35f, r.x, 0.01f)
        assertEquals(200f, r.width, 0.01f)
        assertEquals(100f, r.height, 0.01f)
        assertEquals(1f, r.scale, 0.001f)
    }

    @Test
    fun mediaBelowCapsHeightBeforeObstacleInsteadOfJumpingDown() {
        val b = BlockId("t0")
        val mid = BlockId("m0")
        val media = mapOf(mid to MediaPlacement(0, 0f, 20f, 100f, 50f))
        val page = layout(
            article(
                "",
                media = media,
                extraBlocks = mapOf(mid to MediaBlock(mid, MediaKind.IMAGE)),
                blockId = b
            )
        )
        val ghost = page.stream(StreamId("main"))!!.lines.first()
        val caret = caretAtLine(page, b, StreamId("main"), 0, ghost.rowIndex)
        val r = SimpleMediaAreaSolver.solve(page, caret, 100f, 100f, cw, gap)
            ?: error("当前 span 能算出正尺寸应保留当前结果，不跳下方")
        assertEquals(0f, r.x, 0.01f)
        assertEquals(0f, r.y, 0.01f)
        assertTrue("底部不能压到下方媒体顶部 20", r.y + r.height <= 20f + 0.01f)
        assertEquals(20f, r.height, 0.01f)
        assertEquals(20f, r.width, 0.01f)
        assertEquals(100f / 100f, r.width / r.height, 0.001f)
    }

    @Test
    fun insertingRotatedVideoBelowFirstLineLeavesFirstLineUnchanged() {
        val b = BlockId("t0")
        val base = article("top\n", blockId = b)
        val s = EditorSession(base)
        val before = s.layout(cfg, m)
        val firstBefore = before.stream(StreamId("main"))!!.lines.first()
        val ghost = before.stream(StreamId("main"))!!.lines.first { it.glyphs.isEmpty() }
        val caret = caretAtLine(before, b, StreamId("main"), ghost.startOffset, ghost.rowIndex)
        s.setSelection(caret, caret)
        val page = s.layout(cfg, m)
        val slot = SimpleMediaAreaSolver.solve(page, s.caret, 1080f, 1920f, cw, gap) ?: error("slot null")
        val mid = BlockId("video1")
        val media = MediaBlock(mid, MediaKind.VIDEO, "/tmp/v.mp4", baseRotationDeg = 90)
        assertTrue(s.insertMedia(media, MediaPlacement(0, slot.x, slot.y, slot.width, slot.height), cw, 7f, gap))
        val after = s.layout(cfg, m)
        val firstAfter = after.stream(StreamId("main"))!!.lines.first()
        assertEquals("第一行 y 不应被下方视频推走", firstBefore.y, firstAfter.y, 0.01f)
        assertEquals(firstBefore.x0, firstAfter.x0, 0.01f)
        assertEquals(firstBefore.x1, firstAfter.x1, 0.01f)
        assertEquals(firstBefore.endOffset, firstAfter.endOffset)
        val pl = after.media.single { it.blockId == mid }.placement
        assertEquals(slot.width, pl.width, 0.01f)
        assertEquals(slot.height, pl.height, 0.01f)
        assertTrue(pl.height > 13f * 5f)
    }

    @Test
    fun lineEndWithoutRightSpaceFallsToNextSpanBelow() {
        val b = BlockId("t0")
        val page = layout(article("a".repeat(30), blockId = b))
        val line = page.stream(StreamId("main"))!!.lines.first()
        assertEquals(30, line.endOffset)
        val caret = caretAtLine(page, b, StreamId("main"), 30, line.rowIndex)
        val r = SimpleMediaAreaSolver.solve(page, caret, 100f, 100f, cw, gap)
        assertNotNull(r)
        r!!
        assertEquals(0f, r.x, 0.01f)
        assertEquals(line.bottom, r.y, 0.01f)
        assertEquals(100f, r.width, 0.01f)
        assertEquals(100f, r.height, 0.01f)
    }

    @Test
    fun insertMediaMovesCaretToRightSlotFromCoreAndTypingStaysInRightColumn() {
        val b = BlockId("t0")
        val session = EditorSession(article("", blockId = b))
        val before = session.layout(cfg, m)
        val ghost = before.stream(StreamId("main"))!!.lines.first()
        val caret = caretAtLine(before, b, StreamId("main"), 0, ghost.rowIndex)
        session.setSelection(caret, caret)
        val page = session.layout(cfg, m)
        val slot = SimpleMediaAreaSolver.solve(page, session.caret, 100f, 80f, cw, gap) ?: error("slot null")
        val mid = BlockId("m1")
        val media = MediaBlock(mid, MediaKind.VIDEO, "/tmp/v.mp4")
        assertTrue(session.insertMedia(media, MediaPlacement(0, slot.x, slot.y, slot.width, slot.height), cw, 7f, gap))
        val after = session.layout(cfg, m)
        val c = session.caret ?: error("caret null")
        assertNull("插媒体后核心应把光标放到右侧虚拟槽", c.blockId)
        assertNotNull(c.virtualX)
        assertTrue("光标 x 应在媒体右缘之后", c.virtualX!! >= 100f + gap - 0.5f)
        val geo = after.resolveCaret(c)
        assertNotNull(geo)
        assertTrue(geo!!.x >= 100f + gap - 0.5f)
        assertTrue(session.insertText("R", after))
        val page2 = session.layout(cfg, m)
        val newBlock = session.caret!!.blockId ?: error("typing should materialize block")
        val line = page2.streams.flatMap { it.lines }.first { it.blockId == newBlock }
        assertTrue("输入文字应保持右侧固定列: x0=${line.x0} x1=${line.x1}", line.x0 >= 100f + gap - 0.5f)
        assertEquals("R", (session.article.blocks[newBlock] as TextBlock).text)
    }

    @Test
    fun mediaAtRightEdgeReturnsZeroWidthRightCaretSlot() {
        val b = BlockId("t0")
        val session = EditorSession(article("", blockId = b))
        val before = session.layout(cfg, m)
        val ghost = before.stream(StreamId("main"))!!.lines.first()
        val caret = caretAtLine(before, b, StreamId("main"), 0, ghost.rowIndex)
        session.setSelection(caret, caret)
        session.layout(cfg, m)
        val mid = BlockId("mEdge")
        val media = MediaBlock(mid, MediaKind.IMAGE, "/tmp/i.png")
        // 贴右缘但不是满宽：媒体右侧没有像素，但应保留零宽右光标槽。
        assertTrue(session.insertMedia(media, MediaPlacement(0, 150f, 0f, 150f, 80f), cw, 7f, gap))
        val c = session.caret ?: error("caret null")
        assertNull(c.blockId)
        assertEquals(cw, c.virtualX ?: -1f, 0.5f)
        val page = session.layout(cfg, m)
        val geo = page.resolveCaret(c)
        assertNotNull(geo)
        assertEquals(cw, geo!!.x, 0.5f)
        // 零宽槽只用于光标；直接输入应回退到媒体插入 anchor，不能建 1px 永久窄列
        assertTrue(session.insertText("x", page))
        assertEquals(1, session.article.streams.size)
        val tb = session.article.blocks[b] as TextBlock
        assertEquals("x", tb.text)
        assertEquals(b, session.caret!!.blockId)
        assertEquals(1, session.caret!!.offsetInBlock)
    }

    @Test
    fun fullWidthMediaFallsBackToOriginalCaret() {
        val b = BlockId("t0")
        val session = EditorSession(article("hi", blockId = b))
        val pageBefore = session.layout(cfg, m)
        val caret = caretAtLine(pageBefore, b, StreamId("main"), 2, 0)
        session.setSelection(caret, caret)
        session.layout(cfg, m)
        val mid = BlockId("mFull")
        val media = MediaBlock(mid, MediaKind.IMAGE, "/tmp/i.png")
        assertTrue(session.insertMedia(media, MediaPlacement(0, 0f, 0f, cw, 100f), cw, 7f, gap))
        val c = session.caret ?: error("caret null")
        assertEquals("满宽媒体无右区应回退插入前光标", b, c.blockId)
        assertEquals(2, c.offsetInBlock)
        assertNull(c.virtualX)
    }

    @Test
    fun noCaretReturnsNull() {
        val page = layout(article(""))
        assertNull(SimpleMediaAreaSolver.solve(page, null, 100f, 100f, cw, gap))
        assertNull(MediaPlacementSolver.solve(null, 100f, 100f, cw, gap, 1f, 1f))
    }
}
