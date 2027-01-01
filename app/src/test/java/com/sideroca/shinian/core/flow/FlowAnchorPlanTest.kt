package com.sideroca.shinian.core.flow

import org.junit.Assert.*
import com.sideroca.shinian.core.layout.TextMeasurer
import com.sideroca.shinian.core.layout.TextMetrics
import com.sideroca.shinian.core.model.*
import org.junit.Test

class FlowAnchorPlanTest {
    private fun region(rows: List<Pair<Float,Float>>) = FlowRegion("r", 0, listOf(FlowRing(listOf(
        FlowPoint(0f,0f), FlowPoint(300f,0f), FlowPoint(300f, rows.last().second), FlowPoint(0f, rows.last().second)
    ))), 0, referenceWidth = 300f)

    @Test fun noAnchorsMeansDefaultNaturalFlow() {
        val r = region(listOf(0f to 5f, 5f to 20f))
        assertTrue(FlowAnchorPlan.chunks(r, 300f).isEmpty())
        assertTrue(FlowAnchorPlan.validate(r, 300f).isEmpty())
    }

    @Test fun anchorsOverrideOrderAcrossRowsAndSameRow() {
        // 形状 6 行(示意 5/7/7/7/7/5 宽度，用不同行高表示行); 锚点: #1 第2行左, #2 第1行左, #3 第3行左（对齐 13f 行网格）
        val r = FlowRegion("r", 0, listOf(FlowRing(listOf(
            FlowPoint(0f,0f), FlowPoint(300f,0f), FlowPoint(300f,60f), FlowPoint(0f,60f)
        ))), 0, referenceWidth = 300f, anchors = listOf(
            FlowAnchor("a2", "r", 0f, 13f, 2),
            FlowAnchor("a1", "r", 0f, 26f, 1),
            FlowAnchor("a3", "r", 0f, 39f, 3),
            FlowAnchor("a4", "r", 100f, 26f, 4) // 同行第二锚点
        ))
        val chunks = FlowAnchorPlan.plan(r, 300f, 13f).chunks.filter { it.claimedByAnchor }
        assertEquals(listOf("a1", "a2", "a3", "a4"), chunks.map { it.anchorId })
        assertEquals(listOf(1, 2, 3, 4), chunks.map { it.order })
        val a4 = chunks.last()
        assertEquals(100f, a4.spans[0].x0, 0.5f)
        assertEquals(300f, a4.spans[0].x1, 0.5f)
    }

    @Test fun anchorOutsideRegionOrHoleRejectedAndNotProduced() {
        val outer = FlowRing(listOf(FlowPoint(0f,0f), FlowPoint(300f,0f), FlowPoint(300f,60f), FlowPoint(0f,60f)))
        val hole = FlowRing(listOf(FlowPoint(100f,0f), FlowPoint(200f,0f), FlowPoint(200f,60f), FlowPoint(100f,60f)))
        val r = FlowRegion("r", 0, listOf(outer, hole), 0, referenceWidth = 300f, anchors = listOf(
            FlowAnchor("inHole", "r", 150f, 26f, 1),
            FlowAnchor("outside", "r", 350f, 26f, 2),
            FlowAnchor("ok", "r", 20f, 26f, 3)
        ))
        val errors = FlowAnchorPlan.validate(r, 300f)
        assertTrue(errors.any { it.contains("inHole") })
        assertTrue(errors.any { it.contains("outside") })
        // 有锚点但存在非法锚点：plan 返回 errors 且不静默退回自然流
        val plan = FlowAnchorPlan.plan(r, 300f, 13f)
        assertTrue(plan.errors.isNotEmpty())
        assertTrue(plan.chunks.isEmpty())
    }

    @Test fun anchorsPreservedIndependentlyFromStartEnd() {
        val r = FlowRegion("r", 0, listOf(FlowRing(listOf(
            FlowPoint(0f,0f), FlowPoint(300f,0f), FlowPoint(300f,60f), FlowPoint(0f,60f)
        ))), 0, referenceWidth = 300f,
            start = FlowPoint(1f, 1f), end = FlowPoint(299f, 59f),
            anchors = listOf(FlowAnchor("a", "r", 50f, 26f, 1)))
        assertEquals(FlowPoint(1f, 1f), r.start)
        assertEquals(FlowPoint(299f, 59f), r.end)
        assertEquals(1, r.anchors.size)
        assertNotEquals(r.anchors[0].x, r.start!!.x)
    }

    @Test fun planAnchorsFirstThenUnclaimedNaturalWithoutOverlapOrDuplicate() {
        val r = FlowRegion("r", 0, listOf(FlowRing(listOf(
            FlowPoint(0f,0f), FlowPoint(300f,0f), FlowPoint(300f,78f), FlowPoint(0f,78f)
        ))), 0, referenceWidth = 300f, anchors = listOf(
            FlowAnchor("row2", "r", 0f, 13f, 1),
            FlowAnchor("row1", "r", 0f, 0f, 2),
            FlowAnchor("row2b", "r", 100f, 13f, 3)
        ))
        val res = FlowAnchorPlan.plan(r, 300f, 13f)
        assertTrue(res.errors.toString(), res.errors.isEmpty())
        val claimedChunks = res.chunks.filter { it.claimedByAnchor }
        assertEquals(listOf("row2", "row1", "row2b"), claimedChunks.map { it.anchorId })
        // 同行切分不重叠：[0,100) 和 [100,300)
        val c0 = claimedChunks.first { it.anchorId == "row2" }.spans[0]
        val c1 = claimedChunks.first { it.anchorId == "row2b" }.spans[0]
        assertEquals(0f, c0.x0, 0.01f); assertEquals(100f, c0.x1, 0.01f)
        assertEquals(100f, c1.x0, 0.01f); assertEquals(300f, c1.x1, 0.01f)
        // 尾部自然流覆盖未认领行，且 total 不重复
        val natural = res.chunks.filter { !it.claimedByAnchor }
        assertTrue(natural.isNotEmpty())
        assertTrue(natural.all { it.anchorId.startsWith("natural_") })
        assertTrue(claimedChunks.all { it.order < natural.minOf { n -> n.order } })
    }

    @Test fun invalidAnchorsReturnErrorsAndEmptyChunksNotSilentNatural() {
        val r = FlowRegion("r", 0, listOf(FlowRing(listOf(
            FlowPoint(0f,0f), FlowPoint(300f,0f), FlowPoint(300f,20f), FlowPoint(0f,20f)
        ))), 0, referenceWidth = 300f, anchors = listOf(FlowAnchor("a", "r", 50f, 0f, 1), FlowAnchor("b", "r", 50f, 0f, 1)))
        val res = FlowAnchorPlan.plan(r, 300f, 13f)
        assertTrue(res.errors.isNotEmpty())
        assertTrue(res.chunks.isEmpty())
    }

    @Test fun anchorLineBandTooLowRejected() {
        val r = FlowRegion("r", 0, listOf(FlowRing(listOf(
            FlowPoint(0f,0f), FlowPoint(300f,0f), FlowPoint(300f,20f), FlowPoint(0f,20f)
        ))), 0, referenceWidth = 300f, anchors = listOf(FlowAnchor("low", "r", 0f, 15f, 1)))
        val res = FlowAnchorPlan.plan(r, 300f, 13f)
        assertTrue(res.errors.any { it.contains("low") })
    }

    @Test fun layoutEngineUsesAnchorsFirstThenNaturalTailAndGhostAtFirstAnchor() {
        val b = BlockId("b")
        // 3 行区域，每行可放 3 字；锚点顺序 行2→行1；行3 未认领走尾部自然流
        val r = FlowRegion("r", 0, listOf(FlowRing(listOf(
            FlowPoint(0f,0f), FlowPoint(30f,0f), FlowPoint(30f,39f), FlowPoint(0f,39f)
        ))), 0, referenceWidth = 30f, anchors = listOf(
            FlowAnchor("a1", "r", 0f, 13f, 1),
            FlowAnchor("a2", "r", 0f, 0f, 2)
        ))
        val text = "123456789"
        val article = Article("a", blocks = mapOf(b to TextBlock(b, text)), logicalOrder = listOf(b),
            streams = emptyList(), mediaPlacements = emptyMap(), flowRegions = listOf(r))
        val meas = object : TextMeasurer {
            override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
            override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) = TextMetrics(10f, -10f, 3f)
        }
        val opt = FlowLayoutEngine.Options(30f, 10f, defaultLineHeight = 13f, autoGrowLastRegion = false)
        val res = FlowLayoutEngine.layoutSequence(listOf(r), listOf(b to 0..8), article, opt, meas)
        assertTrue(res.anchorErrors.toString(), res.anchorErrors.isEmpty())
        val nonEmpty = res.lines.filter { it.glyphs.isNotEmpty() }
        // 行顺序：锚点1(y=13) → 锚点2(y=0) → 尾部自然流(y=26)
        assertEquals(listOf(13f, 0f, 26f), nonEmpty.take(3).map { it.y })
        val lineTexts = nonEmpty.take(3).map { ln -> ln.glyphs.joinToString("") { g -> text.substring(g.from, g.to) } }
        assertEquals(listOf("123", "456", "789"), lineTexts)
        // 空区域 ghost 落在首锚点 y=13
        val empty = FlowLayoutEngine.layoutSequence(listOf(r), emptyList(), article, opt, meas)
        assertEquals(13f, empty.lines.first().y, 0.01f)
    }

    @Test fun unalignedOrVerticallyOverlappingAnchorsRejected() {
        val r = FlowRegion("r", 0, listOf(FlowRing(listOf(
            FlowPoint(0f,0f), FlowPoint(300f,0f), FlowPoint(300f,60f), FlowPoint(0f,60f)
        ))), 0, referenceWidth = 300f, anchors = listOf(
            FlowAnchor("x", "r", 0f, 10f, 1),
            FlowAnchor("y", "r", 0f, 20f, 2)
        ))
        val errors = FlowAnchorPlan.validate(r, 300f, 13f)
        assertTrue("未对齐/纵向重叠应报错: $errors", errors.any { it.contains("未对齐") })
        assertTrue("纵向重叠应报错: $errors", errors.any { it.contains("纵向重叠") })
        val plan = FlowAnchorPlan.plan(r, 300f, 13f)
        assertTrue(plan.errors.isNotEmpty())
        assertTrue(plan.chunks.isEmpty())
    }

    @Test fun narrowHoleInBandRejectedByVertexSampling() {
        // 上下边界 y=0/26，洞是菱形：上下尖点 y=0/26，中间最宽 y=13；行带 0..26 在顶点 y 处最窄
        val outer = FlowRing(listOf(FlowPoint(0f,0f), FlowPoint(300f,0f), FlowPoint(300f,26f), FlowPoint(0f,26f)))
        val hole = FlowRing(listOf(FlowPoint(150f,0f), FlowPoint(200f,13f), FlowPoint(150f,26f), FlowPoint(100f,13f)))
        val r = FlowRegion("r", 0, listOf(outer, hole), 0, referenceWidth = 300f)
        // 在 y=13 时 x=110 在洞外；但 y=26-ε 的洞收缩后 x=110 仍在洞内？整体行带要求所有采样点可写
        val band = FlowAnchorPlan.plan(FlowRegion("r2", 0, listOf(outer, hole), 0, referenceWidth = 300f,
            anchors = listOf(FlowAnchor("a", "r2", 110f, 0f, 1))), 300f, 13f)
        assertTrue("菱形洞顶点采样应发现 110f 处不是整行带可写", band.errors.isNotEmpty())
    }

    @Test fun anchoredRegionAutoGrowsAndConsumesOverflowText() {
        val b = BlockId("b")
        val r = FlowRegion("r", 0, listOf(FlowRing(listOf(
            FlowPoint(0f,0f), FlowPoint(30f,0f), FlowPoint(30f,39f), FlowPoint(0f,39f)
        ))), 0, referenceWidth = 30f, anchors = listOf(
            FlowAnchor("a1", "r", 0f, 13f, 1),
            FlowAnchor("a2", "r", 0f, 0f, 2)
        ))
        val text = "123456789ABC"
        val article = Article("a", blocks = mapOf(b to TextBlock(b, text)), logicalOrder = listOf(b),
            streams = emptyList(), mediaPlacements = emptyMap(), flowRegions = listOf(r))
        val meas = object : TextMeasurer {
            override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
            override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) = TextMetrics(10f, -10f, 3f)
        }
        val opt = FlowLayoutEngine.Options(30f, 10f, defaultLineHeight = 13f, autoGrowLastRegion = true)
        val res = FlowLayoutEngine.layoutSequence(listOf(r), listOf(b to 0..11), article, opt, meas)
        assertTrue(res.pending.isEmpty())
        assertFalse(res.overflow)
        val all = res.lines.flatMap { it.glyphs }.joinToString("") { g -> text.substring(g.from, g.to) }
        assertEquals(text, all)
        assertNotNull(res.extensions["r"])
        val lastBottom = res.lines.maxOf { it.y + it.height }
        assertTrue(res.extensions["r"]!!.extendedBottom >= lastBottom - 0.01f)
        assertTrue(res.lines.any { it.y >= 39f - 0.01f && it.glyphs.isNotEmpty() })
    }

    @Test fun anchoredMultiSpanNaturalTailUsesSharedFlowBreak() {
        val b = BlockId("b")
        val outer = FlowRing(listOf(FlowPoint(0f,0f), FlowPoint(90f,0f), FlowPoint(90f,26f), FlowPoint(0f,26f)))
        val hole = FlowRing(listOf(FlowPoint(25f,0f), FlowPoint(70f,0f), FlowPoint(70f,26f), FlowPoint(25f,26f)))
        val r = FlowRegion("r", 0, listOf(outer, hole), 0, referenceWidth = 90f,
            anchors = listOf(FlowAnchor("a", "r", 0f, 0f, 1)))
        val text = "abcdefghijkl"
        val article = Article("a", blocks = mapOf(b to TextBlock(b, text)), logicalOrder = listOf(b),
            streams = emptyList(), mediaPlacements = emptyMap(), flowRegions = listOf(r),
            flowBreaks = listOf(FlowBreak(b, 5)))
        val meas = object : TextMeasurer {
            override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
            override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) = TextMetrics(10f, -10f, 3f)
        }
        val opt = FlowLayoutEngine.Options(90f, 10f, defaultLineHeight = 13f, autoGrowLastRegion = true)
        val res = FlowLayoutEngine.layoutSequence(listOf(r), listOf(b to 0..11), article, opt, meas)
        assertTrue(res.anchorErrors.toString(), res.anchorErrors.isEmpty())
        assertEquals(text, res.lines.flatMap { it.glyphs }.joinToString("") { g -> text.substring(g.from, g.to) })
        assertTrue(res.pending.isEmpty())
        val y13 = res.lines.first { it.y == 13f && it.glyphs.isNotEmpty() }
        assertEquals(2, y13.runs.size)
        // 第一段因 FlowBreak(5) 只写到 offset 5，第二段从 5 开始
        assertEquals(5, y13.runs[0].endOffset)
        assertEquals(5, y13.runs[1].startOffset)
    }

    @Test fun hitCaretAtSameRowAnchorsPicksByXRange() {
        val b = BlockId("b")
        val r = FlowRegion("r", 0, listOf(FlowRing(listOf(
            FlowPoint(0f,0f), FlowPoint(80f,0f), FlowPoint(80f,13f), FlowPoint(0f,13f)
        ))), 0, referenceWidth = 80f, anchors = listOf(
            FlowAnchor("left", "r", 0f, 0f, 1),
            FlowAnchor("right", "r", 40f, 0f, 2)
        ))
        val text = "abcdef"
        val article = Article("a", blocks = mapOf(b to TextBlock(b, text)), logicalOrder = listOf(b),
            streams = emptyList(), mediaPlacements = emptyMap(), flowRegions = listOf(r))
        val meas = object : TextMeasurer {
            override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
            override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) = TextMetrics(10f, -10f, 3f)
        }
        val opt = FlowLayoutEngine.Options(80f, 10f, defaultLineHeight = 13f, autoGrowLastRegion = false)
        val res = FlowLayoutEngine.layoutSequence(listOf(r), listOf(b to 0..5), article, opt, meas)
        val rightHit = res.hitCaretAt("r", 42f, 5f, 80f)
        assertNotNull(rightHit)
        assertEquals(4, rightHit!!.offset)
        val leftHit = res.hitCaretAt("r", 5f, 5f, 80f)
        assertNotNull(leftHit)
        assertTrue(leftHit!!.offset < 4)
        assertNotEquals(leftHit.lineIndex, rightHit.lineIndex)
    }

    @Test fun firstLineSmallLaterBigUsesRegionMaxLineHeightForGrid() {
        val b = BlockId("b")
        val r = FlowRegion("r", 0, listOf(FlowRing(listOf(
            FlowPoint(0f,0f), FlowPoint(100f,0f), FlowPoint(100f,60f), FlowPoint(0f,60f)
        ))), 0, referenceWidth = 100f, anchors = listOf(
            FlowAnchor("row1", "r", 0f, 0f, 1),
            FlowAnchor("row2", "r", 0f, 30f, 2)
        ))
        val text = "a\nbcdef"
        val block = TextBlock(b, text, spans = listOf(
            TextSpan(0, 1, TextStyle(fontScale = 1f)),
            TextSpan(2, 7, TextStyle(fontScale = 3f))
        ))
        val article = Article("a", blocks = mapOf(b to block), logicalOrder = listOf(b),
            streams = emptyList(), mediaPlacements = emptyMap(), flowRegions = listOf(r))
        val meas = object : TextMeasurer {
            override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, 0f)
            override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) =
                TextMetrics(10f, -fontSizePx, 0f)
        }
        val opt = FlowLayoutEngine.Options(100f, 10f, defaultLineHeight = 13f, autoGrowLastRegion = false)
        val res = FlowLayoutEngine.layoutSequence(listOf(r), listOf(b to 0..6), article, opt, meas)
        assertTrue("区域最大行高30应让 y=30 锚点合法: ${res.anchorErrors}", res.anchorErrors.isEmpty())
        val nonEmpty = res.lines.filter { it.glyphs.isNotEmpty() }
        assertEquals(listOf(0f, 30f), nonEmpty.map { it.y })
        assertEquals(13f, nonEmpty[0].height, 0.01f)
        assertEquals(30f, nonEmpty[1].height, 0.01f)
    }

    @Test fun anchoredAutoGrowCopiesBottomFullSpanNotLastAnchorInterval() {
        val b = BlockId("b")
        val r = FlowRegion("r", 0, listOf(FlowRing(listOf(
            FlowPoint(0f,0f), FlowPoint(60f,0f), FlowPoint(60f,13f), FlowPoint(0f,13f)
        ))), 0, referenceWidth = 60f, anchors = listOf(
            FlowAnchor("right", "r", 40f, 0f, 1),
            FlowAnchor("left", "r", 0f, 0f, 2)
        ))
        val text = "abcdefghijkl"
        val article = Article("a", blocks = mapOf(b to TextBlock(b, text)), logicalOrder = listOf(b),
            streams = emptyList(), mediaPlacements = emptyMap(), flowRegions = listOf(r))
        val meas = object : TextMeasurer {
            override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
            override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) = TextMetrics(10f, -10f, 3f)
        }
        val opt = FlowLayoutEngine.Options(60f, 10f, defaultLineHeight = 13f, autoGrowLastRegion = true)
        val res = FlowLayoutEngine.layoutSequence(listOf(r), listOf(b to 0..11), article, opt, meas)
        assertTrue(res.anchorErrors.toString(), res.anchorErrors.isEmpty())
        val ext = res.extensions["r"]
        assertNotNull(ext)
        val tail = ext!!.tailSpans.first()
        assertEquals(0f, tail.x0, 0.01f)
        assertEquals(60f, tail.x1, 0.01f)
        val grown = res.lines.firstOrNull { it.y >= 13f - 0.01f && it.glyphs.isNotEmpty() }
        assertNotNull(grown)
        assertEquals(6, grown!!.glyphs.size)
    }

    @Test fun invalidAnchorRegionStillHasGhostAndErrors() {
        val b = BlockId("b")
        val r = FlowRegion("r", 0, listOf(FlowRing(listOf(
            FlowPoint(0f,0f), FlowPoint(100f,0f), FlowPoint(100f,40f), FlowPoint(0f,40f)
        ))), 0, referenceWidth = 100f, anchors = listOf(
            FlowAnchor("bad", "r", 0f, 10f, 1)
        ))
        val article = Article("a", blocks = mapOf(b to TextBlock(b, "abcdef")), logicalOrder = listOf(b),
            streams = emptyList(), mediaPlacements = emptyMap(), flowRegions = listOf(r))
        val meas = object : TextMeasurer {
            override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
            override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) = TextMetrics(10f, -10f, 3f)
        }
        val opt = FlowLayoutEngine.Options(100f, 10f, defaultLineHeight = 13f, autoGrowLastRegion = false)
        val res = FlowLayoutEngine.layoutSequence(listOf(r), listOf(b to 0..5), article, opt, meas)
        assertTrue(res.anchorErrors.any { it.contains("r") })
        assertTrue("非法锚点区域仍应有 ghost line 不消失", res.lines.any { it.regionId == "r" && it.glyphs.isEmpty() })
        assertEquals(6, res.pending.sumOf { it.end - it.start })
    }

    @Test fun structuralValidationAndSnapHelpers() {
        val r = FlowRegion("r", 0, listOf(FlowRing(listOf(
            FlowPoint(0f,0f), FlowPoint(100f,0f), FlowPoint(100f,40f), FlowPoint(0f,40f)
        ))), 0, referenceWidth = 100f, anchors = listOf(
            FlowAnchor("a", "r", 30f, 26f, 1),
            FlowAnchor("a", "r", 30f, 26f, 1),
            FlowAnchor("out", "r", 200f, 10f, 2)
        ))
        val errs = FlowAnchorPlan.validateStructure(r)
        assertTrue(errs.any { it.contains("重复") })
        assertTrue(errs.any { it.contains("out") })
        val clean = r.copy(anchors = listOf(FlowAnchor("a", "r", 30f, 25f, 1)))
        assertEquals(26f, FlowAnchorPlan.snapY(clean, 25f, 13f), 0.01f)
        assertEquals(2, FlowAnchorPlan.rowIndexForY(clean, 25f, 13f))
    }
}
