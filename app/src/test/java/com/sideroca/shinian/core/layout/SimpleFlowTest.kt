package com.sideroca.shinian.core.layout

import com.sideroca.shinian.core.edit.EditorSession
import com.sideroca.shinian.core.media.MediaInsertionAnchorResolver
import com.sideroca.shinian.core.media.MediaPlacementSolver
import com.sideroca.shinian.core.layout.CaretPosition
import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.MediaBlock
import com.sideroca.shinian.core.model.MediaGeometry
import com.sideroca.shinian.core.model.MediaKind
import com.sideroca.shinian.core.model.MediaPlacement
import com.sideroca.shinian.core.model.MediaShape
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

/** 收敛模式（simpleFlow）：横向区域固定 x 范围向下续写，无自动回退/续排/兜底/合成 overflow。 */
class SimpleFlowTest {
    private class M : TextMeasurer {
        override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
        override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) =
            TextMetrics(10f, -10f, 3f)
    }

    private val cfg = StreamLayoutConfig(
        contentWidth = 300f, baseFontPx = 10f, lineSpacingMultiplier = 1f, lineSpacingExtra = 0f,
        textMediaGapPx = 5f, minTextWidth = 7f, mediaVerticalPad = 0f,
        layoutMode = LayoutMode.POLYGON_V2, useDisplayShapeContour = true, simpleFlow = true
    )
    private val measurer = M()

    private fun assertCovered(article: Article, page: PageLayoutResult) {
        for ((id, b) in article.blocks) {
            if (b !is TextBlock) continue
            val len = b.text.length
            if (len == 0) continue
            val intervals = page.streams.asSequence().flatMap { it.lines.asSequence() }
                .filter { it.blockId == id && it.endOffset > it.startOffset }
                .map { it.startOffset.coerceIn(0, len) to it.endOffset.coerceIn(0, len) }
                .toList()
            for (i in 0 until len) {
                val ch = b.text[i]
                if (ch == '\n' || ch == '\r') continue
                assertTrue("char $i of ${id.value} not covered", intervals.any { i >= it.first && i < it.second })
            }
        }
    }

    @Test
    fun leftHorizontalAreaKeepsFixedXAndContinuesBelowMedia() {
        val l = BlockId("l")
        val m = BlockId("m")
        val text = "a".repeat(200)
        val article = Article(
            id = "a",
            blocks = mapOf(l to TextBlock(l, text), m to MediaBlock(m, MediaKind.IMAGE)),
            logicalOrder = listOf(l, m),
            streams = listOf(TextStream(StreamId("left"), 0, StreamAnchor(1f, 1f), listOf(l))),
            mediaPlacements = mapOf(m to MediaPlacement(0, 100f, 0f, 100f, 80f))
        )
        val page = ArticleLayout.layout(article, 0, cfg, measurer)
        val left = page.stream(StreamId("left"))
        assertTrue(left != null && left.lines.isNotEmpty())
        val lines = left!!.lines
        // 固定左侧 x 范围（媒体 100..200，pad 5 -> 左侧文字右缘 <= 95）
        assertTrue("left lines should keep x<=95: ${lines.map { it.x1 }}", lines.all { it.x1 <= 95.5f })
        // 继续向下，越过媒体底边 80
        assertTrue("should continue below media bottom", lines.any { it.y >= 80f })
        assertCovered(article, page)
        // 不产生兜底 overflow 合成流
        assertTrue(page.streams.none { it.streamId.value.startsWith("__overflow") })
    }

    @Test
    fun simpleFlowDoesNotWriteHomeDuringLayout() {
        val b = BlockId("b")
        val article = Article(
            id = "a",
            blocks = mapOf(b to TextBlock(b, "abcdef")),
            logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(1f, 1f), listOf(b))),
            mediaPlacements = emptyMap()
        )
        val s = EditorSession(article)
        val page = s.layout(cfg, measurer)
        assertTrue(page.streams.isNotEmpty())
        assertNull(s.article.streams.single().home)
    }

    @Test
    fun clickBlankRightAreaCreatesTextInRightFixedArea() {
        val l = BlockId("l")
        val m = BlockId("m")
        val article = Article(
            id = "a",
            blocks = mapOf(
                l to TextBlock(l, "left"),
                m to MediaBlock(m, MediaKind.IMAGE)
            ),
            logicalOrder = listOf(l, m),
            streams = listOf(TextStream(StreamId("left"), 0, StreamAnchor(1f, 1f), listOf(l))),
            mediaPlacements = mapOf(m to MediaPlacement(0, 100f, 0f, 100f, 80f))
        )
        val s = EditorSession(article)
        val page = s.layout(cfg, measurer)
        val hit = s.placeCaretAt(page, 250f, 10f)
        assertTrue(hit is PageHit.Caret)
        val pos = (hit as PageHit.Caret).position
        assertTrue("blank right click should be virtual caret", pos.blockId == null)
        assertTrue(s.insertText("xyz", page))
        val blockId = s.caret?.blockId
        assertTrue(blockId != null)
        val page2 = s.layout(cfg, measurer)
        val lines = page2.streams.flatMap { it.lines }.filter { it.blockId == blockId }
        assertTrue("new text should exist", lines.isNotEmpty())
        assertTrue("new right-area text should stay in right x range: ${lines.map { it.x0 }}",
            lines.all { it.x0 >= 200f })
    }

    @Test
    fun clickBlankLowerInRightAreaCreatesTextNearClickedRowWithoutLeadingNewlines() {
        val l = BlockId("l")
        val m = BlockId("m")
        val article = Article(
            id = "a",
            blocks = mapOf(
                l to TextBlock(l, "left"),
                m to MediaBlock(m, MediaKind.IMAGE)
            ),
            logicalOrder = listOf(l, m),
            streams = listOf(TextStream(StreamId("left"), 0, StreamAnchor(1f, 1f), listOf(l))),
            mediaPlacements = mapOf(m to MediaPlacement(0, 100f, 0f, 100f, 80f))
        )
        val s = EditorSession(article)
        val page = s.layout(cfg, measurer)
        val hit = s.placeCaretAt(page, 250f, 150f)
        assertTrue(hit is PageHit.Caret)
        val pos = (hit as PageHit.Caret).position
        assertTrue("virtual caret should track clicked row: ${pos.virtualY}", (pos.virtualY ?: 0f) >= 120f)
        assertTrue(s.insertText("xyz", page))
        val blockId = s.caret?.blockId!!
        assertEquals("xyz", (s.article.blocks[blockId] as TextBlock).text)
        val page2 = s.layout(cfg, measurer)
        val lines = page2.streams.flatMap { it.lines }.filter { it.blockId == blockId }
        assertTrue(lines.isNotEmpty())
        assertTrue("text should appear near clicked row, not top: ${lines.map { it.y }}", lines.any { it.y >= 120f })
        assertTrue("keep right x range: ${lines.map { it.x0 }}", lines.all { it.x0 >= 200f })
    }

    @Test
    fun simpleFlowInsertMediaDoesNotSplitBlockOrCreateStream() {
        val t = BlockId("t")
        val article = Article(
            id = "a",
            blocks = mapOf(t to TextBlock(t, "abcdef")),
            logicalOrder = listOf(t),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(1f, 1f), listOf(t))),
            mediaPlacements = emptyMap()
        )
        val s = EditorSession(article, CaretPosition(0, StreamId("main"), t, 3))
        s.layout(cfg, measurer)
        val mId = BlockId("m")
        val pl = MediaPlacement(0, 40f, 0f, 60f, 40f)
        val ok = s.insertMedia(MediaBlock(mId, MediaKind.IMAGE), pl, 300f, 7f, 5f)
        assertTrue(detailMessage(s, ok), ok)
        assertEquals("insert must not split text block", 1, s.article.streams.size)
        assertEquals(1, s.article.streams.single().blockIds.size)
        assertEquals(t, s.article.streams.single().blockIds.single())
        assertEquals("abcdef", (s.article.blocks[t] as TextBlock).text)
        assertEquals(listOf(t, mId), s.article.logicalOrder)
        val page = s.layout(cfg, measurer)
        assertCovered(article.copy(blocks = s.article.blocks), page)
        // 插入后光标仍在原内容位置，必须可解析
        val slot = s.caret?.let { page.resolveCaret(it) }
        assertTrue("caret should resolve after media insert", slot != null)
        // 删除媒体正文应完全不变、块/流也不拆
        assertTrue(s.deleteMediaBlock(mId))
        assertEquals("abcdef", (s.article.blocks[t] as TextBlock).text)
        assertEquals(1, s.article.streams.size)
        assertTrue(!s.article.blocks.containsKey(mId))
    }

    @Test
    fun simpleFlowResizeAreaKeepsMediaPosition() {
        val m = BlockId("m")
        val article = Article(
            id = "a",
            blocks = mapOf(m to MediaBlock(m, MediaKind.IMAGE)),
            logicalOrder = listOf(m),
            streams = emptyList(),
            mediaPlacements = mapOf(m to MediaPlacement(0, 60f, 20f, 50f, 50f))
        )
        val s = EditorSession(article)
        s.layout(cfg, measurer)
        assertTrue(s.updateMediaPlacement(m) { it.withOccupancy(400f, 200f) })
        val pl = s.article.mediaPlacements[m]!!
        assertEquals(60f, pl.x, 0.01f)
        assertEquals(20f, pl.y, 0.01f)
        assertEquals(400f, pl.occupancyWidth, 0.5f)
        assertEquals(200f, pl.occupancyHeight, 0.5f)
        val page = s.layout(cfg, measurer)
        val placed = page.media.single { it.blockId == m }.placement
        assertEquals("layout must keep media x fixed", 60f, placed.x, 0.01f)
        assertEquals("layout must keep media y fixed", 20f, placed.y, 0.01f)
    }

    @Test
    fun mediaStartingAtNextLineDoesNotShrinkPreviousLine() {
        val t = BlockId("t")
        val m = BlockId("m")
        val text = "a".repeat(60)
        val article = Article(
            id = "a",
            blocks = mapOf(t to TextBlock(t, text), m to MediaBlock(m, MediaKind.IMAGE)),
            logicalOrder = listOf(t, m),
            streams = listOf(
                TextStream(StreamId("main"), 0, StreamAnchor(1f, 1f), listOf(t),
                    com.sideroca.shinian.core.model.StreamHome(0f, 300f, 0f, 1e7f))
            ),
            // 媒体顶边正好贴在第一排底边（第一排行高 13）
            mediaPlacements = mapOf(m to MediaPlacement(0, 100f, 13f, 100f, 40f))
        )
        val page = ArticleLayout.layout(article, 0, cfg, measurer)
        val first = page.stream(StreamId("main"))!!.lines.first()
        assertTrue("first line should stay full width (30 chars), got ${first.endOffset}: ${first.glyphs.size}",
            first.endOffset == 30)
    }

    @Test
    fun simpleFlowClickRightOfMediaUsesRightAreaNotLeftLine() {
        val t = BlockId("t")
        val m = BlockId("m")
        val article = Article(
            id = "a",
            blocks = mapOf(
                t to TextBlock(t, "left"),
                m to MediaBlock(m, MediaKind.IMAGE)
            ),
            logicalOrder = listOf(t, m),
            streams = listOf(
                TextStream(StreamId("main"), 0, StreamAnchor(1f, 1f), listOf(t),
                    com.sideroca.shinian.core.model.StreamHome(0f, 300f, 0f, 1e7f))
            ),
            mediaPlacements = mapOf(m to MediaPlacement(0, 150f, 0f, 120f, 80f))
        )
        val s = EditorSession(article)
        val page = s.layout(cfg, measurer)
        val hit = s.placeCaretAt(page, 285f, 10f)
        assertTrue(hit is PageHit.Caret)
        val pos = (hit as PageHit.Caret).position
        assertTrue("right blank should be virtual caret, not left line: $pos", pos.blockId == null)
        val region = page.stream(pos.streamId)?.region
        assertTrue("should choose right area: region=${region?.x0}", region != null && region.x0 >= 270f)
        assertTrue(s.insertText("R", page))
        val blockId = s.caret?.blockId
        assertTrue(blockId != null)
        val page2 = s.layout(cfg, measurer)
        val lines = page2.streams.flatMap { it.lines }.filter { it.blockId == blockId }
        assertTrue(lines.isNotEmpty())
        assertTrue("new text should stay in right area: ${lines.map { it.x0 }}", lines.all { it.x0 >= 270f })
    }

    @Test
    fun simpleFlowSecondMediaAvoidsExistingMediaSpan() {
        val t = BlockId("t")
        val m = BlockId("m")
        val article = Article(
            id = "a",
            blocks = mapOf(
                t to TextBlock(t, "abcdefghij"),
                m to MediaBlock(m, MediaKind.IMAGE)
            ),
            logicalOrder = listOf(t, m),
            streams = listOf(
                TextStream(StreamId("main"), 0, StreamAnchor(1f, 1f), listOf(t),
                    com.sideroca.shinian.core.model.StreamHome(0f, 300f, 0f, 1e7f))
            ),
            mediaPlacements = mapOf(m to MediaPlacement(0, 180f, 0f, 100f, 60f))
        )
        val s = EditorSession(article)
        val page = s.layout(cfg, measurer)
        val caret = CaretPosition(0, StreamId("main"), t, 3)
        val ctx = MediaInsertionAnchorResolver.resolve(page, caret, 300f)
        assertTrue(ctx != null)
        val solved = MediaPlacementSolver.solve(
            context = ctx, naturalWidth = 200f, naturalHeight = 100f,
            contentWidth = 300f, gap = 5f, minWidth = 7f, minHeight = 1f, allowPush = true
        )
        assertTrue(solved != null)
        val r = solved!!
        assertTrue("second media must stay left of existing media: x=${r.x} w=${r.width}",
            r.x + r.width <= 180f + 0.5f)
    }

    @Test
    fun unifiedAreaCollapsesDisplayAndOccupancyIntoOneRect() {
        val pl = MediaPlacement(
            pageIndex = 0, x = 10f, y = 20f, width = 200f, height = 100f,
            placeholderWidth = 120f, placeholderHeight = 80f,
            placeholderScale = 1.5f, placeholderFixed = true
        )
        val u = MediaGeometry.unifiedArea(pl)
        assertEquals(120f, u.width, 0.01f)
        assertEquals(80f, u.height, 0.01f)
        assertFalse(u.hasPlaceholderOverride)
        assertFalse(u.placeholderFixed)
        val disp = MediaGeometry.displayBox(u)
        val occ = MediaGeometry.occupancyBox(u)
        assertEquals(occ.left, disp.left, 0.01f)
        assertEquals(occ.right, disp.right, 0.01f)
        assertEquals(occ.top, disp.top, 0.01f)
        assertEquals(occ.bottom, disp.bottom, 0.01f)
    }

    @Test
    fun unifiedAreaPreservesRatioForSinglePlaceholderAndClearsShapeAspect() {
        // 只给占位宽：另一边按原显示比例补齐，避免比例失真
        val onlyW = MediaPlacement(
            0, 0f, 0f, 200f, 100f, placeholderWidth = 120f
        )
        val u1 = MediaGeometry.unifiedArea(onlyW)
        assertEquals(120f, u1.width, 0.01f)
        assertEquals(60f, u1.height, 0.01f)
        assertEquals(2f, u1.width / u1.height, 0.001f)
        // 只给占位高
        val onlyH = MediaPlacement(
            0, 0f, 0f, 200f, 100f, placeholderHeight = 80f
        )
        val u2 = MediaGeometry.unifiedArea(onlyH)
        assertEquals(160f, u2.width, 0.01f)
        assertEquals(80f, u2.height, 0.01f)
        assertEquals(2f, u2.width / u2.height, 0.001f)
        // 形状宽高比不再缩显示框（形状只裁切）；显示框==占位框
        val circled = MediaPlacement(
            0, 0f, 0f, 200f, 100f, shape = MediaShape.CIRCLE, shapeAspectRatio = 1f
        )
        val u3 = MediaGeometry.unifiedArea(circled)
        assertEquals(0f, u3.shapeAspectRatio, 0.001f)
        val disp = MediaGeometry.displayBox(u3)
        val occ = MediaGeometry.occupancyBox(u3)
        assertEquals(occ, disp)
        // placeholderScale 统一进 width/height 后清掉
        val scaled = MediaPlacement(0, 0f, 0f, 200f, 100f, placeholderScale = 0.5f)
        val u4 = MediaGeometry.unifiedArea(scaled)
        assertEquals(100f, u4.width, 0.01f)
        assertEquals(50f, u4.height, 0.01f)
        assertEquals(1f, u4.placeholderScale, 0.001f)
        assertFalse(u4.hasPlaceholderOverride)
    }

    @Test
    fun simpleFlowDeleteMediaDoesNotMergeStreamsOrClearHomes() {
        val l = BlockId("l"); val m = BlockId("m"); val r = BlockId("r")
        val left = StreamId("left"); val right = StreamId("right")
        val article = Article(
            id = "a",
            blocks = mapOf(
                l to TextBlock(l, "left"),
                m to MediaBlock(m, MediaKind.IMAGE),
                r to TextBlock(r, "right")
            ),
            logicalOrder = listOf(l, m, r),
            streams = listOf(
                TextStream(left, 0, StreamAnchor(1f, 1f), listOf(l),
                    com.sideroca.shinian.core.model.StreamHome(0f, 95f, 0f, 1e7f)),
                TextStream(right, 0, StreamAnchor(299f, 1f), listOf(r),
                    com.sideroca.shinian.core.model.StreamHome(205f, 300f, 0f, 1e7f))
            ),
            mediaPlacements = mapOf(m to MediaPlacement(0, 100f, 0f, 100f, 80f))
        )
        val s = EditorSession(article)
        s.layout(cfg, measurer)
        assertTrue(s.deleteMediaBlock(m))
        assertEquals("simpleFlow 删媒体暂不合并文字流", 2, s.article.streams.size)
        assertEquals(left, s.article.streams.first { l in it.blockIds }.id)
        assertEquals(right, s.article.streams.first { r in it.blockIds }.id)
        assertTrue(s.article.streams.first { l in it.blockIds }.home != null)
        assertTrue(s.article.streams.first { r in it.blockIds }.home != null)
        assertEquals("left", (s.article.blocks[l] as TextBlock).text)
        assertEquals("right", (s.article.blocks[r] as TextBlock).text)
    }

    @Test
    fun rotatedVideoBelowLineDoesNotPushUpperLineGeometry() {
        val t = BlockId("t"); val m = BlockId("m")
        val article = Article(
            id = "a",
            blocks = mapOf(t to TextBlock(t, "top"), m to MediaBlock(m, MediaKind.VIDEO)),
            logicalOrder = listOf(t, m),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(1f, 1f), listOf(t))),
            mediaPlacements = mapOf(m to MediaPlacement(0, 60f, 13f, 120f, 80f, rotationDeg = 90f))
        )
        val page = ArticleLayout.layout(article, 0, cfg, measurer)
        val line = page.stream(StreamId("main"))!!.lines.first()
        assertEquals(0f, line.y, 0.01f)
        assertEquals(300f, line.x1, 0.01f) // 媒体从第二行开始，第一行不被旋转 AABB 侵占
        assertEquals(3, line.endOffset)
    }

    @Test
    fun clickBlankGapUsesNearestLineAboveNotBottomOfRegion() {
        val t = BlockId("t"); val m = BlockId("m")
        val article = Article(
            id = "gap",
            blocks = mapOf(
                t to TextBlock(t, "a".repeat(10)),
                m to MediaBlock(m, MediaKind.IMAGE)
            ),
            logicalOrder = listOf(t, m),
            streams = listOf(
                TextStream(StreamId("main"), 0, StreamAnchor(1f, 1f), listOf(t),
                    com.sideroca.shinian.core.model.StreamHome(0f, 10f, 0f, 1e7f))
            ),
            mediaPlacements = mapOf(m to MediaPlacement(0, 5f, 20f, 100f, 100f))
        )
        val s = EditorSession(article)
        val page = s.layout(cfg, measurer)
        // 点击媒体左侧 x=2、y=80 的列内空档（不在媒体本体上）
        val hit = s.placeCaretAt(page, 2f, 80f)
        assertTrue(hit is PageHit.Caret)
        val pos = (hit as PageHit.Caret).position
        assertTrue("空档点击应是虚拟光标", pos.blockId == null)
        val vy = pos.virtualY ?: -1f
        assertTrue("空白落点应在点击附近(≈78)，不能跳到区域最底行(>200): $vy", vy in 60f..100f)
        val resolved = page.resolveCaret(pos)
        assertNotNull(resolved)
        assertTrue(resolved!!.top in 60f..100f)
    }

    @Test
    fun ghostLineDoesNotStealClickFromRightColumnText() {
        val t0 = BlockId("t0"); val t1 = BlockId("t1"); val m = BlockId("m")
        val main = StreamId("main"); val right = StreamId("right")
        val article = Article(
            id = "ghost",
            blocks = mapOf(
                t0 to TextBlock(t0, "a\n"),
                t1 to TextBlock(t1, "b".repeat(20)),
                m to MediaBlock(m, MediaKind.IMAGE)
            ),
            logicalOrder = listOf(t0, m, t1),
            streams = listOf(
                TextStream(main, 0, StreamAnchor(1f, 1f), listOf(t0),
                    com.sideroca.shinian.core.model.StreamHome(0f, 300f, 0f, 1e7f)),
                TextStream(right, 0, StreamAnchor(299f, 1f), listOf(t1),
                    com.sideroca.shinian.core.model.StreamHome(205f, 300f, 0f, 1e7f))
            ),
            mediaPlacements = mapOf(m to MediaPlacement(0, 100f, 0f, 100f, 13f))
        )
        val s = EditorSession(article)
        val page = s.layout(cfg, measurer)
        // 主流的空段 ghost 行覆盖整行 x0..300；右列同一 y 有真实文字，点右列应命中右列文字。
        val hit = s.placeCaretAt(page, 288f, 18f)
        assertTrue(hit is PageHit.Caret)
        val pos = (hit as PageHit.Caret).position
        assertEquals("ghost 行不能抢走右列文字点击", t1, pos.blockId)
        assertEquals(right, pos.streamId)
    }

    @Test
    fun fullWidthStreamYieldsToRightColumnWithoutOverlap() {
        val t0 = BlockId("t0"); val t1 = BlockId("t1"); val m = BlockId("m")
        val main = StreamId("main"); val right = StreamId("right")
        val article = Article(
            id = "yield",
            blocks = mapOf(
                t0 to TextBlock(t0, "a".repeat(80)),
                t1 to TextBlock(t1, "R".repeat(20)),
                m to MediaBlock(m, MediaKind.IMAGE)
            ),
            logicalOrder = listOf(t0, m, t1),
            streams = listOf(
                TextStream(main, 0, StreamAnchor(1f, 1f), listOf(t0),
                    com.sideroca.shinian.core.model.StreamHome(0f, 300f, 0f, 1e7f)),
                TextStream(right, 0, StreamAnchor(299f, 1f), listOf(t1),
                    com.sideroca.shinian.core.model.StreamHome(205f, 300f, 0f, 1e7f))
            ),
            mediaPlacements = mapOf(m to MediaPlacement(0, 100f, 0f, 100f, 20f))
        )
        val page = ArticleLayout.layout(article, 0, cfg, measurer)
        val mainLines = page.stream(main)!!.lines
        val rightLines = page.stream(right)!!.lines
        assertTrue(mainLines.isNotEmpty() && rightLines.isNotEmpty())
        // 右侧列持续向下，整行流在下方让出列宽（右列 x0=205，gap=5 -> 主流右缘 <=200）
        assertTrue("主流应让出右侧列宽: ${mainLines.map { it.x1 }}", mainLines.all { it.x1 <= 200f + 0.5f })
        assertTrue("右列应保持固定 x 范围: ${rightLines.map { it.x0 }}", rightLines.all { it.x0 >= 205f - 0.5f })
        // 任意两条不同流的行盒在 y 重叠时不得横向重叠
        for (l1 in mainLines) for (l2 in rightLines) {
            val yOverlap = l1.y < l2.bottom - 0.5f && l2.y < l1.bottom - 0.5f
            if (yOverlap) {
                val xOverlap = kotlin.math.min(l1.x1, l2.x1) - kotlin.math.max(l1.x0, l2.x0)
                assertTrue("不同流行盒重叠: main=${l1.y}:${l1.x0}..${l1.x1} right=${l2.y}:${l2.x0}..${l2.x1}", xOverlap <= 0.5f)
            }
        }
        assertCovered(article, page)
    }

    @Test
    fun lineDoesNotJumpToRightOfMediaWhenLeftSpanStillFits() {
        val t = BlockId("t"); val m = BlockId("m")
        val article = Article(
            id = "choose",
            blocks = mapOf(
                t to TextBlock(t, "a".repeat(30) + "\nbb"),
                m to MediaBlock(m, MediaKind.IMAGE)
            ),
            logicalOrder = listOf(t, m),
            streams = listOf(
                TextStream(StreamId("main"), 0, StreamAnchor(1f, 1f), listOf(t),
                    com.sideroca.shinian.core.model.StreamHome(0f, 300f, 0f, 1e7f))
            ),
            mediaPlacements = mapOf(m to MediaPlacement(0, 30f, 13f, 200f, 100f))
        )
        val page = ArticleLayout.layout(article, 0, cfg, measurer)
        val lines = page.stream(StreamId("main"))!!.lines
        val second = lines.first { it.startOffset >= 30 }
        // 媒体右侧也有 span，但 "bb"(宽20) 放得进左侧 span[0,25]，应留在左列而不是因上一行中心偏右跳右列。
        assertEquals(0f, second.x0, 0.01f)
        assertEquals(2, second.endOffset - second.startOffset)
    }

    @Test
    fun twoFullWidthStreamsStackInsteadOfOverlapping() {
        val a = BlockId("a"); val b = BlockId("b")
        val sa = StreamId("sa"); val sb = StreamId("sb")
        val article = Article(
            id = "stack",
            blocks = mapOf(
                a to TextBlock(a, "A".repeat(12)),
                b to TextBlock(b, "B".repeat(12))
            ),
            logicalOrder = listOf(a, b),
            streams = listOf(
                TextStream(sa, 0, StreamAnchor(1f, 1f), listOf(a),
                    com.sideroca.shinian.core.model.StreamHome(0f, 300f, 0f, 1e7f)),
                TextStream(sb, 0, StreamAnchor(1f, 1f), listOf(b),
                    com.sideroca.shinian.core.model.StreamHome(0f, 300f, 0f, 1e7f))
            ),
            mediaPlacements = emptyMap()
        )
        val page = ArticleLayout.layout(article, 0, cfg, measurer)
        val la = page.stream(sa)!!.lines
        val lb = page.stream(sb)!!.lines
        assertTrue(la.isNotEmpty() && lb.isNotEmpty())
        assertTrue("第二条满宽流应从第一条下方开始，不能同位置叠字", lb.first().y >= la.last().bottom - 0.5f)
        val all = la + lb
        for (i in all.indices) for (j in i + 1 until all.size) {
            val x = all[i]; val y = all[j]
            val overlap = x.y < y.bottom - 0.5f && y.y < x.bottom - 0.5f &&
                x.x0 < y.x1 - 0.5f && y.x0 < x.x1 - 0.5f
            assertTrue("不同文字行重叠: ${x.y}:${x.x0}..${x.x1} vs ${y.y}:${y.x0}..${y.x1}", !overlap)
        }
        assertCovered(article, page)
    }

    @Test
    fun legacyRectSimpleFlowStillWorksWhenExplicitlySelected() {
        val legacyCfg = cfg.copy(layoutMode = LayoutMode.LEGACY_RECT, useDisplayShapeContour = false)
        val t = BlockId("t"); val m = BlockId("m")
        val article = Article(
            id = "legacy-flow",
            blocks = mapOf(t to TextBlock(t, "abc"), m to MediaBlock(m, MediaKind.IMAGE)),
            logicalOrder = listOf(t, m),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(1f, 1f), listOf(t))),
            mediaPlacements = mapOf(m to MediaPlacement(0, 100f, 0f, 100f, 80f))
        )
        val s = EditorSession(article, CaretPosition(0, StreamId("main"), t, 3))
        s.layout(legacyCfg, measurer)
        assertTrue(s.insertMedia(MediaBlock(BlockId("m2"), MediaKind.IMAGE), MediaPlacement(0, 40f, 50f, 60f, 40f), 300f, 7f, 5f))
        val page = s.layout(legacyCfg, measurer)
        assertTrue(page.issues.toString(), page.issues.isEmpty())
        assertCovered(s.article, page)
    }

    @Test
    fun rotatingMediaFourTimesKeepsTextLayoutUnchanged() {
        val t = BlockId("t"); val m = BlockId("m")
        val article = Article(
            id = "rot4",
            blocks = mapOf(
                t to TextBlock(t, "hello world ".repeat(10)),
                m to MediaBlock(m, MediaKind.VIDEO)
            ),
            logicalOrder = listOf(t, m),
            streams = listOf(
                TextStream(StreamId("main"), 0, StreamAnchor(1f, 1f), listOf(t),
                    com.sideroca.shinian.core.model.StreamHome(0f, 300f, 0f, 1e7f))
            ),
            mediaPlacements = mapOf(m to MediaPlacement(0, 80f, 13f, 120f, 40f))
        )
        val s = EditorSession(article)
        fun snapshot(): List<List<Float>> {
            val page = s.layout(cfg, measurer)
            return page.streams.flatMap { it.lines }.map {
                listOf(it.y, it.height, it.x0, it.x1, it.startOffset.toFloat(), it.endOffset.toFloat())
            }
        }
        val base = snapshot()
        fun assertCoveredAndNoOverlap() {
            val page = s.layout(cfg, measurer)
            assertCovered(s.article, page)
            val lines = page.streams.flatMap { it.lines }.filter { it.glyphs.isNotEmpty() }
            for (i in lines.indices) for (j in i + 1 until lines.size) {
                val a = lines[i]; val b = lines[j]
                val overlap = a.y < b.bottom - 0.5f && b.y < a.bottom - 0.5f &&
                    a.x0 < b.x1 - 0.5f && b.x0 < a.x1 - 0.5f
                assertTrue("旋转后文字行重叠", !overlap)
            }
        }
        repeat(4) {
            assertTrue(s.updateMediaPlacement(m) { pl -> pl.copy(rotationDeg = (pl.rotationDeg + 90f) % 360f) })
            assertCoveredAndNoOverlap()
            assertEquals("hello world ".repeat(10), (s.article.blocks[t] as TextBlock).text)
        }
        // 4 次 90° 后回到 0°，布局与初始一致；中间 90/270 允许轮廓空角被文字利用。
        assertEquals("旋转一圈回到初始布局", base, snapshot())
        assertEquals(0f, s.article.mediaPlacements[m]!!.rotationDeg % 360f, 0.01f)
    }

    @Test
    fun insertedMediaAnchorRoundTripsCodecAndDeleteRestoresInsertionOffset() {
        val t = BlockId("t0")
        val article = Article(
            id = "anchor",
            blocks = mapOf(t to TextBlock(t, "abcdef")),
            logicalOrder = listOf(t),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(1f, 1f), listOf(t))),
            mediaPlacements = emptyMap()
        )
        val s = EditorSession(article, CaretPosition(0, StreamId("main"), t, 3))
        s.layout(cfg, measurer)
        val m = BlockId("m1")
        assertTrue(s.insertMedia(MediaBlock(m, MediaKind.VIDEO), MediaPlacement(0, 40f, 0f, 60f, 40f), 300f, 7f, 5f))
        val pl = s.article.mediaPlacements[m]!!
        assertEquals(t, pl.anchorBlockId)
        assertEquals(3, pl.anchorOffset)
        assertTrue(s.deleteMediaBlock(m))
        assertEquals(t, s.caret!!.blockId)
        assertEquals("删媒体后光标应回到插入前的字缝 offset=3", 3, s.caret!!.offsetInBlock)
    }

    @Test
    fun mediaAnchorShiftsWithTextEditsAndBlockMerge() {
        val t1 = BlockId("t1"); val t2 = BlockId("t2")
        val article = Article(
            id = "anchor-edit",
            blocks = mapOf(t1 to TextBlock(t1, "abcdef"), t2 to TextBlock(t2, "XYZ")),
            logicalOrder = listOf(t1, t2),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(1f, 1f), listOf(t1, t2))),
            mediaPlacements = emptyMap()
        )
        val s = EditorSession(article, CaretPosition(0, StreamId("main"), t1, 3))
        s.layout(cfg, measurer)
        val m = BlockId("m1")
        assertTrue(s.insertMedia(MediaBlock(m, MediaKind.IMAGE), MediaPlacement(0, 40f, 0f, 60f, 40f), 300f, 7f, 5f))
        assertEquals(3, s.article.mediaPlacements[m]!!.anchorOffset)
        // 锚点前插字 → 锚点后移
        s.setSelection(CaretPosition(0, StreamId("main"), t1, 0), CaretPosition(0, StreamId("main"), t1, 0))
        assertTrue(s.insertText("XY"))
        assertEquals(5, s.article.mediaPlacements[m]!!.anchorOffset)
        // 锚点前删字 → 锚点前移
        s.setSelection(CaretPosition(0, StreamId("main"), t1, 2), CaretPosition(0, StreamId("main"), t1, 2))
        assertTrue(s.deleteBackward(1))
        assertEquals(4, s.article.mediaPlacements[m]!!.anchorOffset)
        // 选区删除覆盖锚点 → 夹到删除起点
        s.setSelection(CaretPosition(0, StreamId("main"), t1, 1), CaretPosition(0, StreamId("main"), t1, 5))
        assertTrue(s.deleteSelection())
        val afterSelection = s.article.mediaPlacements[m]!!.anchorOffset
        assertEquals(1, afterSelection)

        // 第二块里的媒体锚点：块首退格合并后映射到保留块偏移
        val s2 = EditorSession(
            Article(
                id = "anchor-merge",
                blocks = mapOf(t1 to TextBlock(t1, "ab"), t2 to TextBlock(t2, "cdef")),
                logicalOrder = listOf(t1, t2),
                streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(1f, 1f), listOf(t1, t2))),
                mediaPlacements = emptyMap()
            ),
            CaretPosition(0, StreamId("main"), t2, 2)
        )
        s2.layout(cfg, measurer)
        assertTrue(s2.insertMedia(MediaBlock(m, MediaKind.IMAGE), MediaPlacement(0, 10f, 20f, 40f, 30f), 300f, 7f, 5f))
        assertEquals(t2, s2.article.mediaPlacements[m]!!.anchorBlockId)
        s2.setSelection(CaretPosition(0, StreamId("main"), t2, 0), CaretPosition(0, StreamId("main"), t2, 0))
        assertTrue(s2.deleteBackward(1))
        assertEquals(t1, s2.article.mediaPlacements[m]!!.anchorBlockId)
        assertEquals(4, s2.article.mediaPlacements[m]!!.anchorOffset)
    }

    @Test
    fun simpleFlowBackspaceDoesNotDeleteBlockMedia() {
        val t = BlockId("t")
        val m = BlockId("m")
        val article = Article(
            id = "a",
            blocks = mapOf(
                t to TextBlock(t, "abc"),
                m to MediaBlock(m, MediaKind.IMAGE)
            ),
            logicalOrder = listOf(m, t),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(120f, 1f), listOf(t))),
            mediaPlacements = mapOf(m to MediaPlacement(0, 0f, 0f, 80f, 60f))
        )
        val s = EditorSession(article, CaretPosition(0, StreamId("main"), t, 0))
        s.layout(cfg, measurer)
        s.deleteBackward()
        assertTrue("simpleFlow must not delete block media via backspace", s.article.blocks.containsKey(m))
        assertEquals("abc", (s.article.blocks[t] as TextBlock).text)
    }
    private fun detailMessage(s: EditorSession, ok: Boolean): String = "ok=$ok article=${s.article}"
}

