package com.sideroca.shinian.core.flow

import com.sideroca.shinian.core.edit.EditorSession
import com.sideroca.shinian.core.layout.CaretAffinity
import com.sideroca.shinian.core.layout.LayoutMode
import com.sideroca.shinian.core.layout.PageHit
import com.sideroca.shinian.core.layout.StreamLayoutConfig
import com.sideroca.shinian.core.layout.TextMeasurer
import com.sideroca.shinian.core.layout.TextMetrics
import com.sideroca.shinian.core.model.*
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import org.junit.Assert.*
import org.junit.Test

class FlowFrameIntegrationTest {
    private val meas = object : TextMeasurer {
        override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
        override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) = TextMetrics(10f, -10f, 3f)
    }

    private fun rectRegion(
        id: String = "r", x0: Float, y0: Float, x1: Float, y1: Float,
        frame: FlowFrameSpec? = null, refWidth: Float = x1 - x0,
        anchors: List<FlowAnchor> = emptyList()
    ) = FlowRegion(
        id, 0, listOf(FlowRing(listOf(
            FlowPoint(x0, y0), FlowPoint(x1, y0), FlowPoint(x1, y1), FlowPoint(x0, y1)
        ))), 0, referenceWidth = refWidth, flowFrame = frame, anchors = anchors
    )

    private fun articleFor(blockId: BlockId, text: String, region: FlowRegion, owned: Boolean = false) = Article(
        "a", blocks = mapOf(blockId to TextBlock(blockId, text)), logicalOrder = listOf(blockId),
        streams = emptyList(), mediaPlacements = emptyMap(), flowRegions = listOf(region),
        flowBlockRegions = if (owned) mapOf(blockId to region.id) else emptyMap()
    )

    @Test fun defaultHorizontalUnchangedWithNullOrExplicitHorizontalFrame() {
        val b = BlockId("b")
        val text = "abcdefghijklmnopqrstuvwxyz0123456789"
        val rNull = rectRegion(x0 = 0f, y0 = 0f, x1 = 100f, y1 = 60f, frame = null)
        val rExplicit = rectRegion(x0 = 0f, y0 = 0f, x1 = 100f, y1 = 60f, frame = FlowFrameSpec.HORIZONTAL_LTR)
        val opt = FlowLayoutEngine.Options(contentWidth = 100f, baseFontPx = 10f, defaultLineHeight = 13f)
        val a = FlowLayoutEngine.layoutSequence(listOf(rNull), listOf(b to (0 until text.length)), articleFor(b, text, rNull), opt, meas)
        val c = FlowLayoutEngine.layoutSequence(listOf(rExplicit), listOf(b to (0 until text.length)), articleFor(b, text, rExplicit), opt, meas)
        assertEquals(a.lines.map { Triple(it.y, it.startOffset, it.endOffset) },
            c.lines.map { Triple(it.y, it.startOffset, it.endOffset) })
        assertEquals(0f, c.lines.first().directionDeg, 0.01f)
        assertEquals(a.lines.first().glyphs.map { it.x }, c.lines.first().glyphs.map { it.x })
        // 默认仍是横排左上→右下（第一行字向右，行向下）
        val g0 = c.lines.first().glyphs[0]
        val g1 = c.lines.first().glyphs[1]
        assertTrue(g1.pageX > g0.pageX && abs(g1.pageY - g0.pageY) < 0.01f)
        assertTrue(c.lines.isNotEmpty())
        assertEquals(a.lines.size, c.lines.size)
    }

    @Test fun verticalLtrColumnsTopToBottomAndLeftToRightWithHit() {
        val b = BlockId("b")
        val text = "ABCDEFGHIJ"
        val r = rectRegion(x0 = 0f, y0 = 0f, x1 = 40f, y1 = 60f, frame = FlowFrameSpec.verticalLtr())
        val article = articleFor(b, text, r)
        val opt = FlowLayoutEngine.Options(contentWidth = 40f, baseFontPx = 10f, defaultLineHeight = 13f)
        val res = FlowLayoutEngine.layoutSequence(listOf(r), listOf(b to (0 until text.length)), article, opt, meas)
        assertEquals(3, res.lines.size)
        assertEquals(10, res.lines.sumOf { it.glyphs.size })
        assertTrue(res.pending.isEmpty())
        // 列左→右：pageStartX 单调递增；每列字上→下：pageY 递增
        assertTrue(res.lines[0].pageStartX < res.lines[1].pageStartX && res.lines[1].pageStartX < res.lines[2].pageStartX)
        val col0 = res.lines[0].glyphs
        val col1 = res.lines[1].glyphs
        assertTrue(col0.map { it.pageY }.zipWithNext().all { (a, b) -> b > a })
        assertTrue(col0.all { abs(it.pageX - col0[0].pageX) < 0.01f })
        assertTrue("第二列应在第一列右侧", col1[0].pageX > col0[0].pageX)
        assertEquals(text.substring(0, 4), col0.joinToString("") { text.substring(it.from, it.to) })
        assertTrue(res.lines.all { it.directionDeg == 90f })
        // 命中第一列第二个字 B 的上半/下半
        val gB = col0[1]
        val hitUp = res.hitCaretAt("r", gB.pageCenterX, gB.pageY + 1f, 40f)
        assertNotNull(hitUp)
        assertEquals(b, hitUp!!.blockId)
        assertEquals(1, hitUp.offset)
        assertEquals(CaretAffinity.UPSTREAM, hitUp.affinity)
        val hitDown = res.hitCaretAt("r", gB.pageCenterX, gB.pageY + gB.pageHeight - 1f, 40f)
        assertEquals(2, hitDown!!.offset)
        assertEquals(CaretAffinity.DOWNSTREAM, hitDown.affinity)
        assertEquals(90f, hitDown.pageAngleDeg, 0.01f)
        assertNull(res.hitCaretAt("r", 5f, 200f, 40f))
    }

    @Test fun verticalRtlStartsRightmostColumnAndMovesLeft() {
        val b = BlockId("b")
        val text = "ABCDEFGHIJ"
        val r = rectRegion(x0 = 0f, y0 = 0f, x1 = 40f, y1 = 60f, frame = FlowFrameSpec.verticalRtl())
        val opt = FlowLayoutEngine.Options(contentWidth = 40f, baseFontPx = 10f, defaultLineHeight = 13f)
        val res = FlowLayoutEngine.layoutSequence(listOf(r), listOf(b to (0 until text.length)), articleFor(b, text, r), opt, meas)
        assertEquals(3, res.lines.size)
        // 古式竖排：第一列在最右，后续列递减向左
        assertTrue(res.lines[0].pageStartX > res.lines[1].pageStartX && res.lines[1].pageStartX > res.lines[2].pageStartX)
        val firstGlyph = res.lines[0].glyphs.first()
        assertEquals(text.substring(0, 1), text.substring(firstGlyph.from, firstGlyph.to))
        assertTrue("第一列应在页面右侧", firstGlyph.pageX > 25f)
        assertTrue(res.lines[0].glyphs.map { it.pageY }.zipWithNext().all { (a, b) -> b > a })
        val gB = res.lines[0].glyphs[1]
        val hit = res.hitCaretAt("r", gB.pageCenterX, gB.pageY + gB.pageHeight - 1f, 40f)
        assertNotNull(hit)
        assertEquals(2, hit!!.offset)
    }

    @Test fun angled30DegreesLayoutsAlongSlantedDirectionAndHitWorks() {
        val b = BlockId("b")
        val text = "abcdefghijklmnopqrstuvwxyz0123" // 30 chars
        val f = FlowFrame.angled(FlowPoint(0f, 0f), 30f)
        val corners = listOf(f.toPage(0f, 0f), f.toPage(120f, 0f), f.toPage(120f, 40f), f.toPage(0f, 40f))
        val r = FlowRegion("r", 0, listOf(FlowRing(corners)), 0, referenceWidth = 120f,
            flowFrame = FlowFrameSpec.angled(30f))
        val opt = FlowLayoutEngine.Options(contentWidth = 120f, baseFontPx = 10f, defaultLineHeight = 13f)
        val res = FlowLayoutEngine.layoutSequence(listOf(r), listOf(b to (0 until text.length)), articleFor(b, text, r), opt, meas)
        assertEquals(3, res.lines.size)
        assertEquals(30, res.lines.sumOf { it.glyphs.size })
        assertTrue("行方向应为30°: ${res.lines[0].directionDeg}", abs(res.lines[0].directionDeg - 30f) < 0.5f)
        val g0 = res.lines[0].glyphs[0]
        val g1 = res.lines[0].glyphs[1]
        val dx = g1.pageCenterX - g0.pageCenterX
        val dy = g1.pageCenterY - g0.pageCenterY
        assertTrue("字形应沿30°斜线前进: dx=$dx dy=$dy", dx > 5f && dy > 3f)
        assertEquals(30f, Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat(), 0.6f)
        // 命中：字形中心应落对应字/后半
        val g5 = res.lines[0].glyphs[5]
        val space = FlowFrameSpace.of(r, 120f)
        val centerPt = space.flowToPage(g5.x + g5.width / 2f, res.lines[0].y + res.lines[0].height / 2f)
        val hit = res.hitCaretAt("r", centerPt.x, centerPt.y, 120f)
        assertNotNull(hit)
        assertEquals(6, hit!!.offset)
        assertEquals(CaretAffinity.DOWNSTREAM, hit.affinity)
        val leftPt = space.flowToPage(g5.x + 1f, res.lines[0].y + res.lines[0].height / 2f)
        val hitLeft = res.hitCaretAt("r", leftPt.x, leftPt.y, 120f)
        assertEquals(5, hitLeft!!.offset)
        assertEquals(CaretAffinity.UPSTREAM, hitLeft.affinity)
    }

    @Test fun angledWithShearRoundTripsAndLayouts() {
        val b = BlockId("b")
        val f = FlowFrame.angled(FlowPoint(10f, 10f), 15f, shearDeg = 10f)
        val corners = listOf(f.toPage(0f, 0f), f.toPage(100f, 0f), f.toPage(100f, 40f), f.toPage(0f, 40f))
        val r = FlowRegion("r", 0, listOf(FlowRing(corners)), 0, referenceWidth = 100f,
            flowFrame = FlowFrameSpec.angled(15f, shearDeg = 10f, origin = FlowPoint(10f, 10f)))
        val opt = FlowLayoutEngine.Options(contentWidth = 100f, baseFontPx = 10f, defaultLineHeight = 13f)
        val res = FlowLayoutEngine.layoutSequence(listOf(r), listOf(b to (0 until 40)), articleFor(b, "x".repeat(40), r), opt, meas)
        assertTrue(res.lines.isNotEmpty())
        assertTrue(res.lines.sumOf { it.glyphs.size } > 0)
        val space = FlowFrameSpace.of(r, 100f)
        val p = space.flowToPage(20f, 10f)
        val back = space.pageToFlow(p.x, p.y)!!
        assertEquals(20f, back.x, 0.1f)
        assertEquals(10f, back.y, 0.1f)
    }

    private fun ribbonRegion(followPath: Boolean): FlowRegion {
        val pathPts = listOf(FlowPoint(0f, 50f), FlowPoint(200f, 100f))
        val path = FlowRibbonPath.straight(pathPts[0], pathPts[1])
        val half = 15f
        val L = path.totalLength
        val ring = listOf(
            path.sample(0f, -half)!!.page, path.sample(0f, half)!!.page,
            path.sample(L, half)!!.page, path.sample(L, -half)!!.page
        )
        return FlowRegion("rb", 0, listOf(FlowRing(ring)), 0, referenceWidth = 200f,
            flowFrame = FlowFrameSpec.ribbon(pathPts, width = 30f, glyphFollowPath = followPath))
    }

    @Test fun ribbonCylinderLayoutsAlongPathWithProjectionAndFollowPath() {
        val b = BlockId("b")
        val text = "abcdefghijklmnopqrstuvwxyzABCD"
        val r = ribbonRegion(followPath = true)
        val opt = FlowLayoutEngine.Options(contentWidth = 200f, baseFontPx = 10f, defaultLineHeight = 13f)
        val res = FlowLayoutEngine.layoutSequence(listOf(r), listOf(b to (0 until text.length)), articleFor(b, text, r), opt, meas)
        assertEquals(2, res.lines.size)
        assertEquals(30, res.lines.sumOf { it.glyphs.size })
        val pathAngle = Math.toDegrees(atan2(50.0, 200.0)).toFloat()
        assertEquals(pathAngle, res.lines[0].directionDeg, 0.2f)
        val g0 = res.lines[0].glyphs[0]
        val g1 = res.lines[0].glyphs[1]
        assertTrue(g1.pageCenterX > g0.pageCenterX && g1.pageCenterY > g0.pageCenterY)
        assertEquals("followPath 应随切线旋转", pathAngle, g0.rotationDeg, 0.3f)
        val path = FlowRibbonPath.straight(FlowPoint(0f, 50f), FlowPoint(200f, 100f))
        val proj = path.project(FlowPoint(g0.pageCenterX, g0.pageCenterY))!!
        assertTrue("glyph 中心应在带状宽度内: t=${proj.t}", abs(proj.t) <= 15.5f)
        assertEquals(10f, hypot((g1.pageCenterX - g0.pageCenterX).toDouble(), (g1.pageCenterY - g0.pageCenterY).toDouble()).toFloat(), 0.6f)
        // 命中路径上的字
        val g5 = res.lines[0].glyphs[5]
        val space = FlowFrameSpace.of(r, 200f)
        val center = space.flowToPage(g5.x + g5.width / 2f, res.lines[0].y + res.lines[0].height / 2f)
        val hit = res.hitCaretAt("rb", center.x, center.y, 200f)
        assertNotNull(hit)
        assertEquals(6, hit!!.offset)
        assertEquals(CaretAffinity.DOWNSTREAM, hit.affinity)
    }

    @Test fun ribbonWithoutFollowPathKeepsGlyphsUpright() {
        val b = BlockId("b")
        val r = ribbonRegion(followPath = false)
        val opt = FlowLayoutEngine.Options(contentWidth = 200f, baseFontPx = 10f, defaultLineHeight = 13f)
        val res = FlowLayoutEngine.layoutSequence(listOf(r), listOf(b to (0 until 10)), articleFor(b, "abcdefghij", r), opt, meas)
        assertTrue(res.lines.isNotEmpty())
        assertTrue(res.lines.flatMap { it.glyphs }.all { abs(it.rotationDeg) < 0.01f })
    }

    @Test fun verticalAnchorsUseFrameGridAndSnapPoint() {
        val r = rectRegion(x0 = 0f, y0 = 0f, x1 = 40f, y1 = 60f, frame = FlowFrameSpec.verticalLtr())
        // 竖排左起：锚点 page y 是沿线 u，page x 是列 v；列网格从 flow v top=0 起每 13 一列
        val ok = r.copy(anchors = listOf(FlowAnchor("a1", "r", 0f, 0f, 1)))
        assertTrue(FlowAnchorPlan.validateStructure(ok).isEmpty())
        assertTrue("竖排网格对齐锚点应合法: ${FlowAnchorPlan.validate(ok, 40f, 13f)}",
            FlowAnchorPlan.validate(ok, 40f, 13f).isEmpty())
        val bad = r.copy(anchors = listOf(FlowAnchor("a1", "r", 10f, 0f, 1)))
        assertTrue("竖排 v=10 不对齐 13 网格应报错", FlowAnchorPlan.validate(bad, 40f, 13f).isNotEmpty())
        val flow = FlowAnchorPlan.anchorToFlow(ok, 40f, ok.anchors.single())!!
        assertEquals(0f, flow.x, 0.01f)
        assertEquals(0f, flow.y, 0.01f)
        val snapped = FlowAnchorPlan.snapAnchorPoint(r, 40f, 13f, 10f, 25f)!!
        assertEquals(13f, snapped.x, 0.1f)
        assertEquals(25f, snapped.y, 0.1f)
        assertEquals(1, FlowAnchorPlan.rowIndexForPoint(r, 40f, 13f, 13f, 25f))
        val plan = FlowAnchorPlan.plan(ok, 40f, 13f)
        assertTrue(plan.errors.toString(), plan.errors.isEmpty())
        assertTrue(plan.chunks.any { it.claimedByAnchor })
    }

    @Test fun angledAndRibbonAnchorsTransformThroughFrame() {
        // 30°斜向：把 flow 坐标 (10,13) 的合法锚点映射成页面锚点再校验
        val f = FlowFrame.angled(FlowPoint(0f, 0f), 30f)
        val corners = listOf(f.toPage(0f, 0f), f.toPage(120f, 0f), f.toPage(120f, 40f), f.toPage(0f, 40f))
        val ar = FlowRegion("ar", 0, listOf(FlowRing(corners)), 0, referenceWidth = 120f,
            flowFrame = FlowFrameSpec.angled(30f))
        val pValid = f.toPage(10f, 13f)
        val valid = ar.copy(anchors = listOf(FlowAnchor("a", "ar", pValid.x, pValid.y, 1)))
        assertTrue("斜向 frame 合法网格锚点: ${FlowAnchorPlan.validate(valid, 120f, 13f)}",
            FlowAnchorPlan.validate(valid, 120f, 13f).isEmpty())
        val pBad = f.toPage(10f, 20f)
        val bad = ar.copy(anchors = listOf(FlowAnchor("a", "ar", pBad.x, pBad.y, 1)))
        assertTrue("斜向 frame 未对齐网格锚点应拒绝", FlowAnchorPlan.validate(bad, 120f, 13f).isNotEmpty())

        // ribbon：流坐标 t=-15 对齐 top grid；t=0 不对齐
        val rb = ribbonRegion(followPath = false)
        val path = FlowRibbonPath.straight(FlowPoint(0f, 50f), FlowPoint(200f, 100f))
        val pRibbonOk = path.sample(30f, -15f)!!.page
        val rbOk = rb.copy(anchors = listOf(FlowAnchor("a", "rb", pRibbonOk.x, pRibbonOk.y, 1)))
        assertTrue("ribbon 合法锚点: ${FlowAnchorPlan.validate(rbOk, 200f, 13f)}",
            FlowAnchorPlan.validate(rbOk, 200f, 13f).isEmpty())
        val pRibbonBad = path.sample(30f, 0f)!!.page
        val rbBad = rb.copy(anchors = listOf(FlowAnchor("a", "rb", pRibbonBad.x, pRibbonBad.y, 1)))
        assertTrue("ribbon 未对齐 t 网格锚点应拒绝", FlowAnchorPlan.validate(rbBad, 200f, 13f).isNotEmpty())
    }

    @Test fun verticalFlowBreakWithHoleKeepsRunsAndPageCoordinates() {
        val b = BlockId("b")
        val outer = FlowRing(listOf(
            FlowPoint(0f, 0f), FlowPoint(40f, 0f), FlowPoint(40f, 100f), FlowPoint(0f, 100f)
        ))
        val hole = FlowRing(listOf(
            FlowPoint(1f, 30f), FlowPoint(13f, 30f), FlowPoint(13f, 50f), FlowPoint(1f, 50f)
        ))
        val r = FlowRegion("r", 0, listOf(outer, hole), 0, referenceWidth = 40f,
            flowFrame = FlowFrameSpec.verticalLtr())
        val article = Article("a", blocks = mapOf(b to TextBlock(b, "abcdef")), logicalOrder = listOf(b),
            streams = emptyList(), mediaPlacements = emptyMap(), flowRegions = listOf(r),
            flowBreaks = listOf(FlowBreak(b, 1)))
        val opt = FlowLayoutEngine.Options(contentWidth = 40f, baseFontPx = 10f, defaultLineHeight = 13f)
        val res = FlowLayoutEngine.layoutSequence(listOf(r), listOf(b to (0 until 6)), article, opt, meas)
        val firstLine = res.lines.firstOrNull { it.runs.size >= 2 }
        assertNotNull("竖排洞/断点应在同一列形成两 run", firstLine)
        assertEquals(2, firstLine!!.runs.size)
        assertEquals(1, firstLine.runs[0].endOffset)
        assertEquals(1, firstLine.runs[1].startOffset)
        val g0 = firstLine.runs[0].glyphs.first()
        val g1 = firstLine.runs[1].glyphs.first()
        assertTrue("run0 在洞上方", g0.pageY + g0.pageHeight <= 31f)
        assertTrue("run1 在洞下方", g1.pageY >= 49f)
        // 洞内不能有字形中心
        assertTrue(res.lines.flatMap { it.glyphs }.none { g ->
            g.pageCenterX in 1.5f..12.5f && g.pageCenterY in 31f..49f
        })
    }

    @Test fun verticalAndRibbonFixedCapacityPreservePendingAndBounds() {
        val b = BlockId("b")
        val text = "a".repeat(60)
        val vr = rectRegion(x0 = 0f, y0 = 0f, x1 = 26f, y1 = 30f, frame = FlowFrameSpec.verticalLtr())
        val optV = FlowLayoutEngine.Options(contentWidth = 26f, baseFontPx = 10f, defaultLineHeight = 13f)
        val vres = FlowLayoutEngine.layoutSequence(listOf(vr), listOf(b to (0 until text.length)), articleFor(b, text, vr), optV, meas)
        val vVisible = vres.lines.sumOf { it.glyphs.size }
        assertTrue(vVisible > 0 && vVisible < text.length)
        assertEquals(text.length, vVisible + vres.pending.sumOf { it.end - it.start })
        assertTrue(vres.extensions.isEmpty())
        assertNull(vres.autoExtendedBottom)
        assertTrue(vres.lines.flatMap { it.glyphs }.all { it.pageY + it.pageHeight <= 30f + 0.5f && it.pageX + it.pageWidth <= 26f + 1f })

        val rr = ribbonRegion(followPath = false)
        val optR = FlowLayoutEngine.Options(contentWidth = 200f, baseFontPx = 10f, defaultLineHeight = 13f)
        val rres = FlowLayoutEngine.layoutSequence(listOf(rr), listOf(b to (0 until text.length)), articleFor(b, text, rr), optR, meas)
        val rVisible = rres.lines.sumOf { it.glyphs.size }
        assertTrue(rVisible > 0 && rVisible < text.length)
        assertEquals(text.length, rVisible + rres.pending.sumOf { it.end - it.start })
        assertTrue(rres.extensions.isEmpty())
        assertNull(rres.autoExtendedBottom)
    }

    @Test fun editorMoveAndRemoveVerticalRegionPreservesFlowFrameAndUndo() {
        val r = rectRegion("r", x0 = 0f, y0 = 0f, x1 = 40f, y1 = 60f, frame = FlowFrameSpec.verticalLtr())
        val s = EditorSession(Article("a", blocks = emptyMap(), logicalOrder = emptyList(),
            streams = emptyList(), mediaPlacements = emptyMap()))
        val cfg = StreamLayoutConfig(40f, 10f, 1f, 0f, layoutMode = LayoutMode.POLYGON_V2, simpleFlow = true)
        assertTrue(s.addFlowRegion(r))
        val added = s.article
        assertTrue(s.replaceFlowRegion(r.copy(rings = listOf(FlowRing(r.outer!!.points.map {
            FlowPoint(it.x, it.y + 10f)
        })), flowFrame = FlowFrameSpec.verticalLtr())))
        val moved = s.article
        assertEquals(FlowFramePreset.VERTICAL_LTR, s.article.flowRegions.single().flowFrame!!.preset)
        // 移动后的竖排区域仍可 flow 排版
        val page = s.layout(cfg, meas)
        assertNotNull(s.flowPageFor(page))
        assertTrue(s.undo())
        assertEquals(added, s.article)
        assertTrue(s.redo())
        assertEquals(moved, s.article)
        assertTrue(s.removeFlowRegion("r"))
        assertTrue(s.article.flowRegions.isEmpty())
        assertTrue(s.undo())
        assertEquals(moved, s.article)
        assertTrue(s.redo())
        assertTrue(s.article.flowRegions.isEmpty())
    }

    @Test fun flowPageAdapterVerticalHitHintsSelectionAndMixedLegacy() {
        val bOld = BlockId("old")
        val bNew = BlockId("new")
        val text = "ABCDEFGHIJ"
        val vertical = rectRegion("r", x0 = 0f, y0 = 100f, x1 = 60f, y1 = 160f, frame = FlowFrameSpec.verticalLtr())
        val article = Article(
            "a",
            blocks = mapOf(bOld to TextBlock(bOld, "oldtext"), bNew to TextBlock(bNew, text)),
            logicalOrder = listOf(bOld, bNew),
            streams = listOf(TextStream(StreamId("s"), 0, StreamAnchor(1f, 1f), listOf(bOld, bNew))),
            mediaPlacements = emptyMap(), flowRegions = listOf(vertical),
            flowBlockRegions = mapOf(bNew to "r")
        )
        val s = EditorSession(article)
        val cfg = StreamLayoutConfig(
            contentWidth = 40f, baseFontPx = 10f, lineSpacingMultiplier = 1f, lineSpacingExtra = 0f,
            layoutMode = LayoutMode.POLYGON_V2, simpleFlow = true
        )
        val page = s.layout(cfg, meas)
        val fp = s.flowPageFor(page)!!
        // 旧文字仍在 legacy 原位
        val legacyLine = page.streams.flatMap { it.lines }.firstOrNull { it.blockId == bOld }
        assertNotNull("未归属旧文字仍走旧排版", legacyLine)
        assertTrue(legacyLine!!.y < 50f)
        // 竖排 flow 文字：命中第一列第二个字 B
        val story = fp.stories.first { it.regions.any { r -> r.id == "r" } }
        val line = story.flow.lines.first()
        val gB = line.glyphs[1]
        val hit = FlowPageAdapter.hit(fp, gB.pageCenterX, gB.pageY + gB.pageHeight - 1f)
        assertTrue(hit is PageHit.Caret)
        val pos = (hit as PageHit.Caret).position
        assertEquals(bNew, pos.blockId)
        assertEquals(2, pos.offsetInBlock)
        assertTrue(pos.flowLineIndex >= 0)
        assertTrue(page.resolveCaret(pos) != null)
        // 选区/复制（同一块跨列）
        val gF = story.flow.lines[1].glyphs[1] // 第二列第二个字 F
        s.setSelection(
            pos.copy(offsetInBlock = 1, affinity = CaretAffinity.UPSTREAM, rowHint = pos.rowHint),
            pos.copy(offsetInBlock = 6, affinity = CaretAffinity.DOWNSTREAM, rowHint = story.flow.lines[1].lineIndex)
        )
        assertEquals("BCDEF", s.selectedTextForCopy())
        val rects = com.sideroca.shinian.core.edit.SelectionHighlight.rects(s.article, page, s.selectedTextRanges())
        assertTrue("竖排选区高亮应非空", rects.isNotEmpty())
        // 旧文字命中仍走 legacy
        val hitLegacy = FlowPageAdapter.hit(fp, legacyLine!!.x0 + 2f, legacyLine.y + 2f)
        assertTrue(hitLegacy is PageHit.Caret && (hitLegacy as PageHit.Caret).position.blockId == bOld)
        // 点击竖排区域空白列给虚拟光标（不吸回旧排版）
        val blank = FlowPageAdapter.hit(fp, 50f, 155f)
        assertTrue(blank is PageHit.Caret)
        assertNull((blank as PageHit.Caret).position.blockId)
    }
}
