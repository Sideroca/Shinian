package com.sideroca.shinian.core.flow

import com.sideroca.shinian.core.edit.EditorSession
import com.sideroca.shinian.core.layout.CaretPosition
import com.sideroca.shinian.core.layout.LayoutMode
import com.sideroca.shinian.core.layout.PageHit
import com.sideroca.shinian.core.layout.StreamLayoutConfig
import com.sideroca.shinian.core.layout.TextMeasurer
import com.sideroca.shinian.core.layout.TextMetrics
import com.sideroca.shinian.core.model.*
import org.junit.Assert.*
import org.junit.Test

class FlowCapacityAndUndoTest {
    /** 字宽/行高都随 fontSizePx 缩放的真实测量代理：小字号能装更多字/行，大字号更少。 */
    private val scalingMeas = object : TextMeasurer {
        override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
        override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) =
            TextMetrics(fontSizePx * 0.5f, -fontSizePx, fontSizePx * 0.3f)
    }

    private fun region(
        id: String = "r", width: Float = 100f, height: Float = 60f,
        top: Float = 0f, order: Int = 0, page: Int = 0
    ) = FlowRegion(
        id, page, listOf(FlowRing(listOf(
            FlowPoint(0f, top), FlowPoint(width, top),
            FlowPoint(width, top + height), FlowPoint(0f, top + height)
        ))), order, referenceWidth = width
    )

    private fun layoutWithFont(
        textLen: Int, fontScale: Float,
        width: Float = 100f, height: Float = 60f,
        multiplier: Float = 1f, lineSpacingExtra: Float = 0f
    ): FlowLayoutResult {
        val b = BlockId("b")
        val text = "a".repeat(textLen)
        val block = TextBlock(b, text, spans = listOf(TextSpan(0, text.length, TextStyle(fontScale = fontScale))))
        val r = region("r", width, height)
        val article = Article(
            "a", blocks = mapOf(b to block), logicalOrder = listOf(b),
            streams = emptyList(), mediaPlacements = emptyMap(), flowRegions = listOf(r)
        )
        val opt = FlowLayoutEngine.Options(
            contentWidth = width, baseFontPx = 10f,
            lineSpacingMultiplier = multiplier, lineSpacingExtra = lineSpacingExtra,
            defaultLineHeight = 13f * multiplier + lineSpacingExtra
        )
        return FlowLayoutEngine.layoutSequence(listOf(r), listOf(b to (0 until textLen)), article, opt, scalingMeas)
    }

    private fun visibleChars(res: FlowLayoutResult): Int = res.lines.sumOf { it.glyphs.size }
    private fun pendingChars(res: FlowLayoutResult): Int = res.pending.sumOf { it.end - it.start }

    @Test fun fixedRegionSmallFontFitsMoreCharsThanLargeFontAndKeepsAllText() {
        val textLen = 1000
        val small = layoutWithFont(textLen, fontScale = 1f)
        val big = layoutWithFont(textLen, fontScale = 3f)

        val smallVisible = visibleChars(small)
        val bigVisible = visibleChars(big)
        assertTrue("小字号应比大字号容纳更多字: small=$smallVisible big=$bigVisible", smallVisible > bigVisible)
        assertTrue(bigVisible > 0)

        for (res in listOf(small, big)) {
            assertTrue("固定区域必须 overflow", res.overflow)
            assertTrue("固定区域不得产生 extension", res.extensions.isEmpty())
            assertNull("固定区域不得产生 autoExtendedBottom", res.autoExtendedBottom)
            assertTrue("所有行必须落在区域边界内", res.lines.all { it.y >= -0.01f && it.y + it.height <= 60f + 0.5f })
            assertEquals("可见字符 + pending 必须等于原文长度", textLen, visibleChars(res) + pendingChars(res))
        }
    }

    @Test fun shrinkingFontRevealsMoreTextInSameRegion() {
        val textLen = 1000
        val big = layoutWithFont(textLen, fontScale = 3f)
        val medium = layoutWithFont(textLen, fontScale = 1.5f)
        val small = layoutWithFont(textLen, fontScale = 0.75f)
        val vBig = visibleChars(big)
        val vMedium = visibleChars(medium)
        val vSmall = visibleChars(small)
        assertTrue("缩字号后可见字数应增加: $vBig -> $vMedium -> $vSmall", vBig < vMedium && vMedium < vSmall)
        assertTrue(pendingChars(big) > pendingChars(medium) && pendingChars(medium) > pendingChars(small))
        assertEquals(textLen, vSmall + pendingChars(small))
    }

    @Test fun regionWidthAndHeightChangesRecomputeCapacityDynamically() {
        val textLen = 1000
        val base = layoutWithFont(textLen, fontScale = 1f, width = 100f, height = 60f)
        val taller = layoutWithFont(textLen, fontScale = 1f, width = 100f, height = 80f)
        val wider = layoutWithFont(textLen, fontScale = 1f, width = 200f, height = 60f)
        val vBase = visibleChars(base)
        val vTaller = visibleChars(taller)
        val vWider = visibleChars(wider)
        assertTrue("加高区域应容纳更多字: $vBase -> $vTaller", vTaller > vBase)
        assertTrue("加宽区域应容纳更多字: $vBase -> $vWider", vWider > vBase)
        assertTrue(taller.lines.all { it.y + it.height <= 80f + 0.5f })
        assertTrue(wider.lines.all { it.y + it.height <= 60f + 0.5f })
    }

    @Test fun lineSpacingChangeRecomputesCapacity() {
        val textLen = 1000
        val normal = layoutWithFont(textLen, fontScale = 1f, multiplier = 1f)
        val loose = layoutWithFont(textLen, fontScale = 1f, multiplier = 2f)
        assertTrue("增大行距后可见字数应变少", visibleChars(loose) < visibleChars(normal))
        assertEquals(textLen, visibleChars(loose) + pendingChars(loose))
    }

    @Test fun fontFamilyChangeRecomputesCapacity() {
        val b = BlockId("b")
        val text = "a".repeat(500)
        val r = region("r", width = 100f, height = 60f)
        val familyMeas = object : TextMeasurer {
            override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
            override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle): TextMetrics {
                val w = if (style.fontFamily == "wide") 20f else 10f
                return TextMetrics(w, -fontSizePx, fontSizePx * 0.3f)
            }
        }
        fun layout(family: String?): FlowLayoutResult {
            val block = TextBlock(b, text, spans = listOf(TextSpan(0, text.length, TextStyle(fontFamily = family))))
            val article = Article("a", blocks = mapOf(b to block), logicalOrder = listOf(b),
                streams = emptyList(), mediaPlacements = emptyMap(), flowRegions = listOf(r))
            val opt = FlowLayoutEngine.Options(contentWidth = 100f, baseFontPx = 10f, defaultLineHeight = 13f)
            return FlowLayoutEngine.layoutSequence(listOf(r), listOf(b to (0 until text.length)), article, opt, familyMeas)
        }
        val normal = layout(null)
        val wide = layout("wide")
        assertTrue("更宽字体应容纳更少字: normal=${visibleChars(normal)} wide=${visibleChars(wide)}",
            visibleChars(wide) < visibleChars(normal))
        assertEquals(text.length, visibleChars(wide) + pendingChars(wide))
    }

    @Test fun anchoredFixedRegionDoesNotAutoGrowByDefault() {
        val b = BlockId("b")
        val text = "a".repeat(500)
        val r = region("r", width = 100f, height = 40f).copy(
            anchors = listOf(FlowAnchor("a1", "r", 0f, 0f, 1))
        )
        val article = Article("a", blocks = mapOf(b to TextBlock(b, text)), logicalOrder = listOf(b),
            streams = emptyList(), mediaPlacements = emptyMap(), flowRegions = listOf(r))
        val opt = FlowLayoutEngine.Options(contentWidth = 100f, baseFontPx = 10f, defaultLineHeight = 13f)
        val res = FlowLayoutEngine.layoutSequence(listOf(r), listOf(b to (0 until text.length)), article, opt, scalingMeas)
        assertTrue(res.anchorErrors.toString(), res.anchorErrors.isEmpty())
        assertTrue(res.overflow)
        assertTrue("锚点区域也不得延长", res.extensions.isEmpty())
        assertNull(res.autoExtendedBottom)
        assertTrue(res.lines.all { it.y + it.height <= 40f + 0.5f })
        assertTrue(visibleChars(res) > 0)
        assertEquals(text.length, visibleChars(res) + pendingChars(res))
    }

    @Test fun tinyFixedRegionWithTextStaysInsideBoundsAndKeepsPending() {
        val b = BlockId("b")
        val text = "a".repeat(100)
        val r = region("r", width = 100f, height = 5f)
        val article = Article("a", blocks = mapOf(b to TextBlock(b, text)), logicalOrder = listOf(b),
            streams = emptyList(), mediaPlacements = emptyMap(), flowRegions = listOf(r))
        val opt = FlowLayoutEngine.Options(contentWidth = 100f, baseFontPx = 10f, defaultLineHeight = 13f)
        val res = FlowLayoutEngine.layoutSequence(listOf(r), listOf(b to (0 until text.length)), article, opt, scalingMeas)
        assertTrue("放不下一行时全部进 pending，不丢字", res.overflow)
        assertEquals(0, visibleChars(res))
        assertEquals(text.length, pendingChars(res))
        assertTrue("ghost 行也不得超出区域边界", res.lines.all { it.y + it.height <= 5f + 0.5f })
        assertTrue(res.extensions.isEmpty())
        assertNull(res.autoExtendedBottom)
    }

    @Test fun flowPageAdapterFixedRegionNoExtensionNoInfinitePageHeight() {
        val b = BlockId("b")
        val text = "a".repeat(100)
        val r = region("r", width = 100f, height = 30f)
        val article = Article(
            "a", blocks = mapOf(b to TextBlock(b, text)), logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("s"), 0, StreamAnchor(1f, 1f), listOf(b))),
            mediaPlacements = emptyMap(), flowRegions = listOf(r),
            flowBlockRegions = mapOf(b to "r")
        )
        val s = EditorSession(article)
        val cfg = StreamLayoutConfig(
            contentWidth = 100f, baseFontPx = 10f, lineSpacingMultiplier = 1f, lineSpacingExtra = 0f,
            layoutMode = LayoutMode.POLYGON_V2, simpleFlow = true
        )
        val page = s.layout(cfg, scalingMeas)
        val fp = s.flowPageFor(page)!!
        assertTrue(fp.flow.pending.isNotEmpty())
        assertTrue(fp.flow.overflow)
        assertTrue("flow page 不得产生 extension", fp.flow.extensions.isEmpty())
        assertNull("flow page 不得产生 autoExtendedBottom", fp.flow.autoExtendedBottom)
        val lines = fp.stories.flatMap { it.flow.lines }
        assertTrue(lines.isNotEmpty())
        assertTrue("所有行必须画在区域内", lines.all { it.y + it.height <= 30f + 0.5f })
        val tr = page.regions.first { it.key == "flow:r" }
        assertEquals("区域高度不得被延长", 30f, tr.y1, 0.01f)
        val visible = lines.sumOf { it.glyphs.size }
        assertEquals(text.length, visible + fp.flow.pending.sumOf { it.end - it.start })
        assertTrue("区域外点击不应吸成 flow 光标", FlowPageAdapter.hit(fp, 10f, 35f) is PageHit.None)
    }

    @Test fun pastingLongTextKeepsFullSourceClampsVisualAndUndoRedoRestores() {
        val r = region("r", width = 100f, height = 30f)
        val s = EditorSession(Article(
            "a", blocks = emptyMap(), logicalOrder = emptyList(),
            streams = emptyList(), mediaPlacements = emptyMap(), flowRegions = listOf(r)
        ))
        val cfg = StreamLayoutConfig(
            contentWidth = 100f, baseFontPx = 10f, lineSpacingMultiplier = 1f, lineSpacingExtra = 0f,
            layoutMode = LayoutMode.POLYGON_V2, simpleFlow = true
        )
        val page = s.layout(cfg, scalingMeas)
        assertTrue(s.placeCaretAt(page, 10f, 5f) is PageHit.Caret)
        val longText = "x".repeat(500)
        assertTrue(s.insertText(longText, page))
        val block = s.article.blocks.values.filterIsInstance<TextBlock>().single()
        assertEquals("粘贴原文不得被硬裁", longText, block.text)
        assertEquals("r", s.article.flowBlockRegions[block.id])

        val page2 = s.layout(cfg, scalingMeas)
        val fp2 = s.flowPageFor(page2)!!
        val visible = fp2.flow.lines.sumOf { it.glyphs.size }
        assertTrue("固定小区域只显示容量内文字", visible < longText.length)
        assertEquals(longText.length, visible + fp2.flow.pending.sumOf { it.end - it.start })
        assertTrue(fp2.flow.lines.all { it.y + it.height <= 30f + 0.5f })
        assertTrue(fp2.flow.extensions.isEmpty())
        assertNull(fp2.flow.autoExtendedBottom)

        assertTrue(s.undo())
        assertTrue(s.article.blocks.isEmpty())
        assertTrue(s.article.streams.isEmpty())
        assertTrue(s.article.flowBlockRegions.isEmpty())
        assertTrue(s.redo())
        assertEquals(longText, (s.article.blocks.values.filterIsInstance<TextBlock>().single()).text)
        assertTrue(s.article.flowBlockRegions.containsKey(s.article.blocks.keys.single()))
    }

    private fun rawSquare(x0: Float, y0: Float, x1: Float, y1: Float) = listOf(
        FlowPoint(x0, y0), FlowPoint(x1, y0), FlowPoint(x1, y1), FlowPoint(x0, y1)
    )

    @Test fun flowRegionOperationsUndoRedoRestoreArticleExactly() {
        val initial = Article("a", blocks = emptyMap(), logicalOrder = emptyList(),
            streams = emptyList(), mediaPlacements = emptyMap())
        val s = EditorSession(initial)
        val raw = rawSquare(0f, 0f, 80f, 60f)
        val created = FlowRegionCorrection.createFromStroke(
            "r1", 0, 1, raw, SketchCorrectionMode.POLYGONIZE,
            SketchCorrectionOptions(), referenceWidth = 80f
        )!!.region
        assertTrue(s.addFlowRegion(created))
        val afterCreate = s.article
        assertEquals(1, s.undoDepth)

        // 无变化 replace 不得塞空撤销步
        assertTrue(s.replaceFlowRegion(created))
        assertEquals(1, s.undoDepth)
        // 重复 id 添加拒绝且不入撤销
        assertFalse(s.addFlowRegion(created))
        assertEquals(1, s.undoDepth)

        // 改纠正档（sourceStroke 不变，effective rings 变）
        val fill = FlowRegionCorrection.correct(
            s.article.flowRegions.single(), SketchCorrectionMode.FILL,
            SketchCorrectionOptions(cellSize = 10f)
        )!!.region
        assertEquals(raw, fill.sourceStroke)
        assertTrue(s.replaceFlowRegion(fill))
        val afterFill = s.article
        assertTrue(s.undo()); assertEquals(afterCreate, s.article); assertTrue(s.redo()); assertEquals(afterFill, s.article)

        // 拖区域整体移动（rings/sourceStroke/anchors/start/end 一起）
        fun shift(p: FlowPoint, dx: Float, dy: Float) = FlowPoint(p.x + dx, p.y + dy)
        val r1 = s.article.flowRegions.single()
        val moved = r1.copy(
            rings = r1.rings.map { FlowRing(it.points.map { p -> shift(p, 10f, 10f) }) },
            sourceStroke = r1.sourceStroke?.map { shift(it, 10f, 10f) },
            anchors = r1.anchors.map { it.copy(x = it.x + 10f, y = it.y + 10f) },
            start = r1.start?.let { shift(it, 10f, 10f) },
            end = r1.end?.let { shift(it, 10f, 10f) }
        )
        assertTrue(s.replaceFlowRegion(moved))
        val afterMove = s.article
        assertTrue(s.undo()); assertEquals(afterFill, s.article); assertTrue(s.redo()); assertEquals(afterMove, s.article)

        // 加锚点 / 拖锚点
        val anchor = FlowAnchor("a1", "r1", 20f, 30f, 1)
        assertTrue(s.addFlowAnchor("r1", anchor))
        val afterAnchor = s.article
        assertTrue(s.undo()); assertEquals(afterMove, s.article); assertTrue(s.redo()); assertEquals(afterAnchor, s.article)
        val movedAnchorRegion = s.article.flowRegions.single().let { r ->
            r.copy(anchors = listOf(r.anchors.first().copy(x = 30f, y = 40f)))
        }
        assertTrue(s.replaceFlowRegion(movedAnchorRegion))
        val afterAnchorMove = s.article
        assertTrue(s.undo()); assertEquals(afterAnchor, s.article); assertTrue(s.redo()); assertEquals(afterAnchorMove, s.article)

        // 拖顶点（UI 路径：rings + sourceStroke，并切 RAW）
        val rv = s.article.flowRegions.single()
        val outerPts = rv.rings.first().points.toMutableList()
        outerPts[0] = FlowPoint(outerPts[0].x + 1f, outerPts[0].y + 1f)
        val newRings = listOf(FlowRing(outerPts)) + rv.rings.drop(1)
        val newSource = (rv.sourceStroke ?: rv.rings.first().points).mapIndexed { i, p ->
            if (i == 0) FlowPoint(p.x + 1f, p.y + 1f) else p
        }
        val vertexEdited = rv.copy(rings = newRings, sourceStroke = newSource, correctionMode = SketchCorrectionMode.RAW)
        assertTrue(s.replaceFlowRegion(vertexEdited))
        val afterVertex = s.article
        assertTrue(s.undo()); assertEquals(afterAnchorMove, s.article); assertTrue(s.redo()); assertEquals(afterVertex, s.article)

        // 隐藏顶点开关
        val hidden = s.article.flowRegions.single().copy(hiddenVertices = true)
        assertTrue(s.replaceFlowRegion(hidden))
        val afterHidden = s.article
        assertTrue(s.undo()); assertEquals(afterVertex, s.article); assertTrue(s.redo()); assertEquals(afterHidden, s.article)

        // 区域 order 调整（加第二区域后 setFlowRegionOrders 一步撤销）
        val r2 = region("r2", width = 80f, height = 60f, top = 100f, order = 2)
        assertTrue(s.addFlowRegion(r2))
        val afterAddR2 = s.article
        assertTrue(s.undo()); assertEquals(afterHidden, s.article); assertTrue(s.redo()); assertEquals(afterAddR2, s.article)
        val errs = s.setFlowRegionOrders(listOf("r1" to 5, "r2" to 3))
        assertTrue(errs.toString(), errs.isEmpty())
        val afterOrder = s.article
        assertTrue(s.undo()); assertEquals(afterAddR2, s.article); assertTrue(s.redo()); assertEquals(afterOrder, s.article)

        // 删除区域（含归属/断点/合成流清理）undo/redo
        assertTrue(s.removeFlowRegion("r1"))
        val afterRemove = s.article
        assertTrue(s.undo()); assertEquals(afterOrder, s.article); assertTrue(s.redo()); assertEquals(afterRemove, s.article)
        assertEquals(listOf("r2"), s.article.flowRegions.map { it.id })
        // sourceStroke 随所属事务完整恢复（不被删除/纠正档切换改坏）
        assertTrue(s.undo())
        assertEquals(afterOrder.flowRegions.first { it.id == "r1" }.sourceStroke,
            s.article.flowRegions.first { it.id == "r1" }.sourceStroke)
    }
}
