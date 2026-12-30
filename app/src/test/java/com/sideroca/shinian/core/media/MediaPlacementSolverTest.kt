package com.sideroca.shinian.core.media

import com.sideroca.shinian.core.layout.*
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.StreamId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 规范 §5 验收：媒体面积与插入位置（纯 JVM）。 */
class MediaPlacementSolverTest {

    private fun anchor(
        lineLeft: Float = 0f,
        lineRight: Float = 300f,
        lineTop: Float = 100f,
        lineHeight: Float = 20f,
        caretX: Float = 0f,
        isGhost: Boolean = false,
        hasTextBelow: Boolean = false,
        between: Boolean = false,
        obstacleTop: Float? = null
    ) = MediaInsertionAnchor(
        lineLeft = lineLeft, lineRight = lineRight, lineTop = lineTop, lineHeight = lineHeight,
        caretX = caretX, isGhostLine = isGhost, hasTextBelow = hasTextBelow,
        isBetweenGlyphs = between, belowObstacleTop = obstacleTop
    )

    private fun fit(
        a: MediaInsertionAnchor,
        nw: Float, nh: Float,
        cw: Float = 300f, gap: Float = 5f,
        minW: Float = 1f, minH: Float = 1f,
        allowPush: Boolean = true
    ) = MediaPlacementSolver.fitOnLine(a, nw, nh, cw, gap, minW, minH, allowPush)

    @Test
    fun rightSpaceSmallShrinksInSameLineNotBelowOrAbove() {
        // 行左边有文字，光标在 x=250，右边只有 45 宽；下方有文字 → 高度也受 20 行高约束
        val r = fit(
            anchor(lineLeft = 0f, lineRight = 300f, lineTop = 100f, lineHeight = 20f,
                caretX = 250f, hasTextBelow = true),
            nw = 200f, nh = 100f
        ) as MediaPlacementSolver.Result.Placed
        assertEquals(45f, r.width, 0.01f)    // 光标在文字行右侧：按可用宽度等比缩放，不按行高硬缩成字大小
        assertEquals(22.5f, r.height, 0.01f)
        assertEquals(255f, r.x, 0.01f)       // 文字后留 gap
        assertEquals(100f, r.y, 0.01f)       // 贴本行顶，不往上/不跳下一行
        assertFalse(r.usedPush)
        assertEquals(2f, r.width / r.height, 0.01f)
    }

    @Test
    fun emptyPageBlankLineUsesNaturalSizeWhenNoTextBelow() {
        val r = fit(
            anchor(lineLeft = 0f, lineRight = 300f, lineTop = 0f, lineHeight = 20f,
                caretX = 0f, isGhost = true, hasTextBelow = false),
            nw = 120f, nh = 80f
        ) as MediaPlacementSolver.Result.Placed
        assertEquals(120f, r.width, 0.01f)
        assertEquals(80f, r.height, 0.01f)
        assertEquals(0f, r.x, 0.01f)
        assertEquals(0f, r.y, 0.01f)
    }

    @Test
    fun paragraphBlankLineWithTextBelowIsLimitedByLineHeight() {
        val r = fit(
            anchor(lineLeft = 0f, lineRight = 300f, lineTop = 100f, lineHeight = 20f,
                caretX = 0f, isGhost = true, hasTextBelow = true),
            nw = 120f, nh = 80f
        ) as MediaPlacementSolver.Result.Placed
        assertEquals(30f, r.width, 0.01f)   // 20/80 = 0.25
        assertEquals(20f, r.height, 0.01f)
        assertEquals(100f, r.y, 0.01f)
    }

    @Test
    fun visualLineEndUsesCaretXNotLogicalBlockEnd() {
        // 段中某一视觉行的行尾：caretX=280 不是逻辑块末尾；不允许掉到整段下方
        val r = fit(
            anchor(lineRight = 300f, lineTop = 60f, lineHeight = 20f,
                caretX = 280f, hasTextBelow = true),
            nw = 150f, nh = 100f
        ) as MediaPlacementSolver.Result.Placed
        assertEquals(15f, r.width, 0.01f)   // availW = 15
        assertEquals(10f, r.height, 0.01f)
        assertEquals(285f, r.x, 0.01f)
        assertEquals(60f, r.y, 0.01f)       // 仍在 (截断后的) 本行
    }

    @Test
    fun betweenGlyphsAllowsPushAtOriginalSizeUpToContentWidth() {
        val a = anchor(lineLeft = 0f, lineRight = 300f, lineTop = 40f, lineHeight = 20f,
            caretX = 150f, hasTextBelow = true, between = true)
        val pushed = fit(a, 200f, 100f, allowPush = true) as MediaPlacementSolver.Result.Placed
        assertTrue(pushed.usedPush)
        assertEquals(150f, pushed.x, 0.01f)
        assertEquals(150f, pushed.width, 0.01f)  // maxW = CW - caretX = 150
        assertEquals(75f, pushed.height, 0.01f)
        assertEquals(40f, pushed.y, 0.01f)

        val normal = fit(a, 200f, 100f, allowPush = false) as MediaPlacementSolver.Result.Placed
        assertFalse(normal.usedPush)
        // 光标在文字行右侧：不再按行高强制缩小到字大小，按可用宽度等比缩放
        assertEquals(72.5f, normal.height, 0.01f)
    }

    @Test
    fun minSizeFailureNeedsNextLineAndSolveMovesOnlyDown() {
        val ctx = MediaInsertionContext(
            anchor = anchor(lineRight = 120f, lineTop = 100f, lineHeight = 20f,
                caretX = 100f, hasTextBelow = true),
            below = listOf(
                anchor(lineLeft = 0f, lineRight = 300f, lineTop = 130f, lineHeight = 20f,
                    caretX = 0f, isGhost = true, hasTextBelow = false)
            )
        )
        val single = MediaPlacementSolver.fitOnLine(
            ctx.anchor, 200f, 100f, 300f, 5f, 20f, 1f
        )
        assertTrue(single is MediaPlacementSolver.Result.NeedsNextLineBelow)

        val solved = MediaPlacementSolver.solve(ctx, 200f, 100f, 300f, 5f, 20f, 1f)!!
        assertEquals(130f, solved.y, 0.01f)
        assertTrue(solved.y >= ctx.anchor.lineTop + ctx.anchor.lineHeight)
        assertEquals(200f, solved.width, 0.01f)
        assertEquals(100f, solved.height, 0.01f)
    }

    @Test
    fun solverNeverJumpsToWiderColumnOnSameHeightBand() {
        // 同一高度带但右侧列更宽：锚点行右界只有 160（媒体挡住了），不能在 300 级列另找位置
        val r = fit(
            anchor(lineRight = 160f, lineTop = 20f, lineHeight = 16f,
                caretX = 150f, hasTextBelow = true),
            nw = 100f, nh = 50f, minW = 10f
        )
        assertTrue(r is MediaPlacementSolver.Result.NeedsNextLineBelow)
    }

    @Test
    fun belowObstacleCapsUnlimitedHeight() {
        // 页面末尾无文字（不按行高限制），但本列下方 200 处有已有媒体
        val r = fit(
            anchor(lineLeft = 0f, lineRight = 300f, lineTop = 100f, lineHeight = 20f,
                caretX = 0f, isGhost = true, hasTextBelow = false, obstacleTop = 200f),
            nw = 300f, nh = 300f
        ) as MediaPlacementSolver.Result.Placed
        assertEquals(100f, r.width, 0.01f)  // 高度只到障碍 200 → scale = 100/300
        assertEquals(100f, r.height, 0.01f) // 200-100
        assertEquals(200f, r.y + r.height, 0.01f)
    }

    @Test
    fun invariantsRatioBoundsTop() {
        val cases = listOf(
            Triple(anchor(caretX = 120f, hasTextBelow = true, lineTop = 50f), 180f, 90f),
            Triple(anchor(caretX = 0f, isGhost = true, lineTop = 0f), 120f, 240f),
            Triple(anchor(lineRight = 300f, caretX = 200f, hasTextBelow = false, lineTop = 30f), 500f, 300f)
        )
        for ((a, nw, nh) in cases) {
            val r = MediaPlacementSolver.fitOnLine(a, nw, nh, 300f, 5f, 1f, 1f)
            if (r is MediaPlacementSolver.Result.Placed) {
                assertEquals(nw / nh, r.width / r.height, 0.02f)
                assertTrue(r.x >= 0f && r.x + r.width <= 300.01f)
                assertTrue(r.y >= a.lineTop - 0.01f)
            }
        }
    }

    @Test
    fun resolverReturnsNullWithoutCaret() {
        val (page, _) = twoColumnPage(withFullWidthBelow = false)
        assertNull(MediaInsertionAnchorResolver.resolve(page, null, 300f))
        assertNull(MediaPlacementSolver.solve(null, 100f, 50f, 300f, 5f, 1f, 1f))
    }

    @Test
    fun hasTextBelowIsLimitedToSameColumnRange() {
        // 左侧空行；右侧栏下面有字（x 205..300）——不能把左侧空行误判为“下面有字”
        val (pageLeft, leftCaret) = twoColumnPage(withFullWidthBelow = false)
        val left = MediaInsertionAnchorResolver.resolve(pageLeft, leftCaret, 300f)
        assertNotNull(left)
        assertFalse(left!!.anchor.hasTextBelow)

        // 下方出现整行文字（x 0..300）→ 会被媒体影响，必须限制
        val (pageFull, leftCaret2) = twoColumnPage(withFullWidthBelow = true)
        val leftFull = MediaInsertionAnchorResolver.resolve(pageFull, leftCaret2, 300f)
        assertNotNull(leftFull)
        assertTrue(leftFull!!.anchor.hasTextBelow)
    }

    @Test
    fun resolverDetectsBetweenGlyphsOnlyWhenGapIsZero() {
        val b = BlockId("b")
        val sid = StreamId("s")
        val g1 = GlyphBox(b, 0, 1, 0f, 10f, -10f, 3f)
        val g2 = GlyphBox(b, 1, 2, 12f, 10f, -10f, 3f) // 与 g1 间距 2px > 1px 容差
        val line = LineBox(0, sid, 0, 0f, 300f, 0f, 20f, 15f,
            listOf(g1, g2), b, 0, 2, isGhost = false)
        val region = TextRegion(0f, 300f, 0f, 100f)
        val page = PageLayoutResult(
            0, StreamLayoutConfig(300f, 10f), listOf(region),
            listOf(StreamLayoutResult(sid, region, listOf(line))),
            emptyList(), emptyList(), TextMetrics(0f, -10f, 3f)
        )
        val caret = CaretPosition(0, sid, b, 1, rowHint = 0)
        val a = MediaInsertionAnchorResolver.resolve(page, caret, 300f)!!.anchor
        assertFalse(a.isBetweenGlyphs) // 字距 2px，不算≈0

        val g2tight = g2.copy(x = 10f)
        val line2 = line.copy(glyphs = listOf(g1, g2tight))
        val page2 = PageLayoutResult(
            0, StreamLayoutConfig(300f, 10f), listOf(region),
            listOf(StreamLayoutResult(sid, region, listOf(line2))),
            emptyList(), emptyList(), TextMetrics(0f, -10f, 3f)
        )
        val a2 = MediaInsertionAnchorResolver.resolve(page2, caret, 300f)!!.anchor
        assertTrue(a2.isBetweenGlyphs)
    }

    @Test
    fun shortLineEndWithWideWritableRegionUsesRegionRightNotTextRight() {
        // 短行文字右缘只到 x=80，可写区域右缘到 300；光标在文字末尾 x=80。
        // 旧实现用 LineBox.x1 当右界 → availW≈0 被缩成字大小/掉下一行；新实现用 regionRight。
        val page = shortLinePage(withTextBelow = false)
        val b = BlockId("b")
        val caret = CaretPosition(0, StreamId("s"), b, 4, rowHint = 0)
        val ctx = MediaInsertionAnchorResolver.resolve(page, caret, 300f)!!
        assertEquals(80f, ctx.anchor.lineRight, 0.01f)
        assertEquals(300f, ctx.anchor.regionRight, 0.01f)

        val r = MediaPlacementSolver.fitOnLine(
            ctx.anchor, naturalWidth = 150f, naturalHeight = 60f,
            contentWidth = 300f, gap = 5f, minWidth = 1f, minHeight = 1f
        ) as MediaPlacementSolver.Result.Placed
        assertEquals(150f, r.width, 0.01f)
        assertEquals(60f, r.height, 0.01f)
        assertEquals(85f, r.x, 0.01f)
        assertEquals(0f, r.y, 0.01f)
    }

    @Test
    fun shortLineEndStillLimitedByLineHeightWhenTextBelow() {
        // 同样的短行+右侧大片空白，但行下方有文字 → 高度仍受本行行高约束，不会压走下方文字
        val page = shortLinePage(withTextBelow = true)
        val b = BlockId("b")
        val caret = CaretPosition(0, StreamId("s"), b, 4, rowHint = 0)
        val ctx = MediaInsertionAnchorResolver.resolve(page, caret, 300f)!!
        assertTrue(ctx.anchor.hasTextBelow)
        val r = MediaPlacementSolver.fitOnLine(
            ctx.anchor, naturalWidth = 150f, naturalHeight = 60f,
            contentWidth = 300f, gap = 5f, minWidth = 1f, minHeight = 1f
        ) as MediaPlacementSolver.Result.Placed
        // 光标在文字行右侧：按可写区域宽度等比缩放，不按行高强制变成字大小
        assertEquals(150f, r.width, 0.01f)
        assertEquals(60f, r.height, 0.01f)
        assertEquals(85f, r.x, 0.01f)
        assertEquals(0f, r.y, 0.01f)
    }

    /** 短行文字宽到 80；region 可写右缘 300；可选在 y=40 放一行下方文字。 */
    private fun shortLinePage(withTextBelow: Boolean): PageLayoutResult {
        val b = BlockId("b")
        val sid = StreamId("s")
        val glyphs = listOf(0, 1, 2, 3).map { i ->
            GlyphBox(b, i, i + 1, i * 20f, 20f, -10f, 3f)
        }
        val l = LineBox(0, sid, 0, 0f, 80f, 0f, 20f, 15f, glyphs, b, 0, 4, isGhost = false)
        val region = TextRegion(0f, 300f, 0f, Float.MAX_VALUE)
        val streams = ArrayList<StreamLayoutResult>()
        streams.add(StreamLayoutResult(sid, region, listOf(l)))
        if (withTextBelow) {
            val b2 = BlockId("b2")
            val sid2 = StreamId("s2")
            val g2 = GlyphBox(b2, 0, 1, 0f, 10f, -10f, 3f)
            val l2 = LineBox(0, sid2, 0, 0f, 80f, 40f, 20f, 35f, listOf(g2), b2, 0, 1, isGhost = false)
            streams.add(StreamLayoutResult(sid2, TextRegion(0f, 80f, 40f, 60f), listOf(l2)))
        }
        return PageLayoutResult(
            0, StreamLayoutConfig(300f, 10f), listOf(region), streams,
            emptyList(), emptyList(), TextMetrics(0f, -10f, 3f)
        )
    }

    private fun line(
        sid: StreamId, row: Int, x0: Float, x1: Float, y: Float, h: Float,
        glyphs: List<GlyphBox>, blockId: BlockId, start: Int, end: Int
    ) = LineBox(
        pageIndex = 0, streamId = sid, rowIndex = row, x0 = x0, x1 = x1,
        y = y, height = h, baseline = y - (-10f), glyphs = glyphs,
        blockId = blockId, startOffset = start, endOffset = end,
        isGhost = glyphs.isEmpty()
    )

    /** 左列(0..95) 有一个空行；右列(205..300) y=40 有字；可选：y=120 加一行整行文字。 */
    private fun twoColumnPage(withFullWidthBelow: Boolean): Pair<PageLayoutResult, CaretPosition> {
        val leftId = StreamId("left"); val rightId = StreamId("right"); val belowId = StreamId("below")
        val leftBlock = BlockId("lb"); val rightBlock = BlockId("rb"); val belowBlock = BlockId("bb")
        val leftLine = line(leftId, 0, 0f, 95f, 0f, 20f, emptyList(), leftBlock, 0, 0)
        val rg = GlyphBox(rightBlock, 0, 1, 205f, 10f, -10f, 3f)
        val rightLine = line(rightId, 0, 205f, 300f, 40f, 20f, listOf(rg), rightBlock, 0, 1)
        val leftRegion = TextRegion(0f, 95f, 0f, 100f)
        val rightRegion = TextRegion(205f, 300f, 0f, 100f)
        val streams = ArrayList<StreamLayoutResult>()
        streams.add(StreamLayoutResult(leftId, leftRegion, listOf(leftLine)))
        streams.add(StreamLayoutResult(rightId, rightRegion, listOf(rightLine)))
        val regions = ArrayList<TextRegion>()
        regions.add(leftRegion); regions.add(rightRegion)
        if (withFullWidthBelow) {
            val bg = GlyphBox(belowBlock, 0, 1, 0f, 10f, -10f, 3f)
            val bl = line(belowId, 0, 0f, 300f, 120f, 20f, listOf(bg), belowBlock, 0, 1)
            val br = TextRegion(0f, 300f, 120f, 140f)
            regions.add(br)
            streams.add(StreamLayoutResult(belowId, br, listOf(bl)))
        }
        val page = PageLayoutResult(
            0, StreamLayoutConfig(300f, 10f), regions, streams,
            emptyList(), emptyList(), TextMetrics(0f, -10f, 3f)
        )
        val caret = CaretPosition(0, leftId, leftBlock, 0, rowHint = 0)
        return page to caret
    }
}
