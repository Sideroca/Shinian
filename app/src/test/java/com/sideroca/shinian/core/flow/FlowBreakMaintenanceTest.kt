package com.sideroca.shinian.core.flow

import com.sideroca.shinian.core.edit.EditorSession
import com.sideroca.shinian.core.layout.CaretAffinity
import com.sideroca.shinian.core.layout.CaretPosition
import com.sideroca.shinian.core.layout.TextMeasurer
import com.sideroca.shinian.core.layout.TextMetrics
import com.sideroca.shinian.core.model.*
import org.junit.Assert.*
import org.junit.Test

class FlowBreakMaintenanceTest {
    private val b = BlockId("b")

    @Test fun insertBeforeBreakShiftsAfterBreakDoesNot() {
        val br = listOf(FlowBreak(b, 10))
        assertEquals(listOf(FlowBreak(b, 12)), FlowBreakMaintenance.afterEdit(br, b, 5, 5, 2))
        assertEquals(listOf(FlowBreak(b, 10)), FlowBreakMaintenance.afterEdit(br, b, 12, 12, 2))
    }

    @Test fun deleteBeforeShiftsInsideRemovesAtBoundaryStays() {
        val br = listOf(FlowBreak(b, 10))
        assertEquals(listOf(FlowBreak(b, 8)), FlowBreakMaintenance.afterEdit(br, b, 4, 6, 0))
        // 删除区间 [8,12) 包含断点10内部 → 移除
        assertEquals(emptyList<FlowBreak>(), FlowBreakMaintenance.afterEdit(br, b, 8, 12, 0))
        // 删除恰好到断点边界 [8,10) → 断点前移2到8
        assertEquals(listOf(FlowBreak(b, 8)), FlowBreakMaintenance.afterEdit(br, b, 8, 10, 0))
    }

    @Test fun mergeRemapsDropBreakIntoKeepAndSanitizeBadData() {
        val drop = BlockId("d")
        val br = listOf(FlowBreak(b, 10), FlowBreak(drop, 3), FlowBreak(BlockId("ghost"), 2))
        val mapped = FlowBreakMaintenance.remapOnMerge(br, b, drop, keepOldLen = 10, mergedLen = 20)
        assertTrue(mapped.any { it.blockId == b && it.offset == 13 })
        val cleaned = FlowBreakMaintenance.sanitize(
            listOf(FlowBreak(b, 99), FlowBreak(b, -5), FlowBreak(b, 5), FlowBreak(b, 5), FlowBreak(BlockId("none"), 1)),
            mapOf(b to TextBlock(b, "0123456789"))
        )
        assertEquals(listOf(FlowBreak(b, 5)), cleaned)
    }

    @Test fun editorInsertShiftsBreakAndUndoRedoRestoresTogether() {
        val region = FlowRegion("r", 0, listOf(FlowRing(listOf(
            FlowPoint(0f,0f), FlowPoint(300f,0f), FlowPoint(300f,40f), FlowPoint(0f,40f)
        ))), 0, referenceWidth = 300f)
        val article = Article("a", blocks = mapOf(b to TextBlock(b, "abcdefghijkl")), logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("s"), 0, StreamAnchor(1f,1f), listOf(b))),
            mediaPlacements = emptyMap(), flowRegions = listOf(region), flowBreaks = listOf(FlowBreak(b, 10)))
        val s = EditorSession(article, CaretPosition(0, StreamId("s"), b, 5))
        assertTrue(s.insertText("X"))
        assertTrue(s.article.flowBreaks.any { it.blockId == b && it.offset == 11 })
        assertTrue(s.undo())
        assertTrue(s.article.flowBreaks.any { it.blockId == b && it.offset == 10 })
        assertEquals("abcdefghijkl", (s.article.blocks[b] as TextBlock).text)
        assertTrue(s.redo())
        assertTrue(s.article.flowBreaks.any { it.blockId == b && it.offset == 11 })
    }

    @Test fun selectionDeleteRemovesBreakInsideDeletedRange() {
        val region = FlowRegion("r", 0, listOf(FlowRing(listOf(
            FlowPoint(0f,0f), FlowPoint(300f,0f), FlowPoint(300f,40f), FlowPoint(0f,40f)
        ))), 0, referenceWidth = 300f)
        val article = Article("a", blocks = mapOf(b to TextBlock(b, "abcdefghijkl")), logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("s"), 0, StreamAnchor(1f,1f), listOf(b))),
            mediaPlacements = emptyMap(), flowRegions = listOf(region), flowBreaks = listOf(FlowBreak(b, 10)))
        val s = EditorSession(article)
        s.setSelection(CaretPosition(0, StreamId("s"), b, 8), CaretPosition(0, StreamId("s"), b, 12))
        assertTrue(s.deleteSelection())
        assertTrue(s.article.flowBreaks.none { it.blockId == b && it.offset == 10 })
        assertEquals("abcdefgh", (s.article.blocks[b] as TextBlock).text)
    }

    @Test fun existingBreakAtInsertPointRightSideStaysSingleNotSplit() {
        val br = listOf(FlowBreak(b, 10))
        // run1 开头（断点右侧）插入：旧断点留 10，不产生 11
        assertEquals(listOf(FlowBreak(b, 10)), FlowBreakMaintenance.afterEdit(br, b, 10, 10, 1, breakAtStartStays = true))
        // run0 末尾（断点左侧）插入：旧断点后移到 11
        assertEquals(listOf(FlowBreak(b, 11)), FlowBreakMaintenance.afterEdit(br, b, 10, 10, 1, breakAtStartStays = false))
    }

    @Test fun afterDeletedRangesMergesOverlappingRanges() {
        val br = listOf(FlowBreak(b, 10))
        // 重叠 [4,8) 与 [6,12) 合并后仅删 [4,12)，断点10内部移除（不能重复位移）
        val out = FlowBreakMaintenance.afterDeletedRanges(br, b, listOf(4..7, 6..11), newLen = 5)
        assertTrue(out.isEmpty())
    }

    @Test fun crossBlockSelectionDeleteMaintainsBreaksAndDropsRemovedBlocks() {
        val b1 = BlockId("b1"); val b2 = BlockId("b2"); val b3 = BlockId("b3")
        val region = FlowRegion("r", 0, listOf(FlowRing(listOf(
            FlowPoint(0f,0f), FlowPoint(300f,0f), FlowPoint(300f,40f), FlowPoint(0f,40f)
        ))), 0, referenceWidth = 300f)
        val article = Article("a", blocks = mapOf(
            b1 to TextBlock(b1, "abcdef"), b2 to TextBlock(b2, "GHIJ"), b3 to TextBlock(b3, "klmnop")
        ), logicalOrder = listOf(b1, b2, b3), streams = listOf(
            TextStream(StreamId("s"), 0, StreamAnchor(1f,1f), listOf(b1, b2, b3))
        ), mediaPlacements = emptyMap(), flowRegions = listOf(region),
            flowBreaks = listOf(FlowBreak(b1, 2), FlowBreak(b1, 5), FlowBreak(b2, 1), FlowBreak(b3, 4), FlowBreak(b3, 1)))
        val s = EditorSession(article)
        // 删除 b1 offset2 到 b3 offset3：跨三块
        s.setSelection(CaretPosition(0, StreamId("s"), b1, 2), CaretPosition(0, StreamId("s"), b3, 3))
        assertTrue(s.deleteSelection())
        val a = s.article
        // b1 剩 "ab"；b3 剩 "nop"（offset3..5删除）→ 合并 "abnop"
        assertEquals("abnop", (a.blocks[b1] as TextBlock).text)
        assertFalse(a.blocks.containsKey(b2))
        // 断点：b1:2 保留；b1:5 删除；b2 丢弃；b3:4>=3 映射到 prefix2+(4-3)=3；b3:1<3 丢弃
        val bs = a.flowBreaks
        assertTrue(bs.any { it.blockId == b1 && it.offset == 2 })
        assertTrue(bs.any { it.blockId == b1 && it.offset == 3 })
        assertTrue(bs.none { it.blockId == b2 })
        assertTrue(bs.none { it.blockId == b3 })
    }

    @Test fun multiCharCommitAddsSingleBreakAndStaysInRun() {
        val br = FlowBreakMaintenance.addBreak(listOf(FlowBreak(b, 10)), b, 10)
        assertEquals(1, br.count { it.blockId == b && it.offset == 10 })
    }

    @Test fun sanitizeDropsBoundaryAndAdjacentNewlineOrObjectBreaks() {
        val obj = BlockId("o")
        val block = TextBlock(b, "ab\ncdef", objects = listOf(InlineObject(obj, 3, 4, 10f, -10f, 3f, "fold", emptyMap())))
        val raw = listOf(
            FlowBreak(b, 0), FlowBreak(b, 2), FlowBreak(b, 3), FlowBreak(b, 4), FlowBreak(b, 7), FlowBreak(b, 99)
        )
        val out = FlowBreakMaintenance.sanitize(raw, mapOf(b to block))
        // 0、末尾7、贴换行2、贴换行且对象起点3、越界 全过滤；4=对象终点边界允许保留
        assertEquals(listOf(FlowBreak(b, 4)), out)
    }

    @Test fun staleBreakIgnoredWhenRegionOnlyHasOneSpan() {
        val region = FlowRegion("r", 0, listOf(FlowRing(listOf(
            FlowPoint(0f,0f), FlowPoint(300f,0f), FlowPoint(300f,40f), FlowPoint(0f,40f)
        ))), 0, referenceWidth = 300f)
        val article = Article("a", blocks = mapOf(b to TextBlock(b, "abcdef")), logicalOrder = listOf(b),
            streams = emptyList(), mediaPlacements = emptyMap(), flowRegions = listOf(region),
            flowBreaks = listOf(FlowBreak(b, 3)))
        val res = FlowLayoutEngine.layoutSequence(listOf(region), listOf(b to 0..5), article, 300f,
            object : TextMeasurer {
                override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
                override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) = TextMetrics(10f, -10f, 3f)
            }, 10f, 13f)
        assertEquals(1, res.lines.size)
        val line = res.lines.first()
        assertEquals(1, line.runs.size)
        assertTrue("单 span 区域应忽略旧断点，6 字全在同一 run", line.runs[0].glyphs.size == 6)
    }

    @Test fun crossBlockDeleteBoundaryBreaksAtFirstStartAndLastEndMapOrDrop() {
        val b1 = BlockId("b1"); val b2 = BlockId("b2")
        val region = FlowRegion("r", 0, listOf(FlowRing(listOf(
            FlowPoint(0f,0f), FlowPoint(300f,0f), FlowPoint(300f,40f), FlowPoint(0f,40f)
        ))), 0, referenceWidth = 300f)
        val article = Article("a", blocks = mapOf(b1 to TextBlock(b1, "abcdef"), b2 to TextBlock(b2, "ghijkl")),
            logicalOrder = listOf(b1, b2),
            streams = listOf(TextStream(StreamId("s"), 0, StreamAnchor(1f,1f), listOf(b1, b2))),
            mediaPlacements = emptyMap(), flowRegions = listOf(region),
            flowBreaks = listOf(FlowBreak(b1, 2), FlowBreak(b2, 4), FlowBreak(b2, 3)))
        val s = EditorSession(article)
        // 删除 b1 offset2 到 b2 offset4：b1:2==firstStart 保留；b2:4==lastEnd 映射到 prefix2+0=2（与 b1:2 去重）；b2:3 删除
        s.setSelection(CaretPosition(0, StreamId("s"), b1, 2), CaretPosition(0, StreamId("s"), b2, 4))
        assertTrue(s.deleteSelection())
        val br = s.article.flowBreaks
        assertEquals(1, br.size)
        assertEquals(FlowBreak(b1, 2), br[0])
        assertEquals("abkl", (s.article.blocks[b1] as TextBlock).text)
    }

    @Test fun overflowDoesNotDropCharactersReturnsPending() {
        val region = FlowRegion("r", 0, listOf(FlowRing(listOf(
            FlowPoint(0f,0f), FlowPoint(300f,0f), FlowPoint(300f,20f), FlowPoint(0f,20f)
        ))), 0, referenceWidth = 300f)
        val text = "abcdefghijklmnopqrstuvwxyz0123456789"
        val article = Article("a", blocks = mapOf(b to TextBlock(b, text)), logicalOrder = listOf(b),
            streams = emptyList(), mediaPlacements = emptyMap(), flowRegions = listOf(region))
        val meas = object : TextMeasurer {
            override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
            override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) = TextMetrics(10f, -10f, 3f)
        }
        val res = FlowLayoutEngine.layoutSequence(listOf(region), listOf(b to 0..(text.length - 1)), article,
            FlowLayoutEngine.Options(300f, 10f, defaultLineHeight = 13f, autoGrowLastRegion = false), meas)
        assertTrue("固定区域写不下应 overflow", res.overflow)
        assertTrue(res.pending.isNotEmpty())
        // 守恒：每个非换行字符恰好出现在 glyphs 或 pending 一次
        val fromGlyphs = res.lines.flatMap { it.glyphs }.filter { it.inlineObjectId == null }.map { it.from }.sorted()
        val fromPending = res.pending.flatMap { fr -> (fr.start until fr.end).toList() }.sorted()
        val all = (fromGlyphs + fromPending).sorted()
        assertEquals((0 until text.length).toList(), all)
        assertEquals(text.length, all.size)
    }

    @Test fun tooNarrowSpanDoesNotSkipCharacters() {
        val region = FlowRegion("r", 0, listOf(FlowRing(listOf(
            FlowPoint(0f,0f), FlowPoint(5f,0f), FlowPoint(5f,100f), FlowPoint(0f,100f)
        ))), 0, referenceWidth = 300f)
        val text = "abcd"
        val article = Article("a", blocks = mapOf(b to TextBlock(b, text)), logicalOrder = listOf(b),
            streams = emptyList(), mediaPlacements = emptyMap(), flowRegions = listOf(region))
        val meas = object : TextMeasurer {
            override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
            override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) = TextMetrics(10f, -10f, 3f)
        }
        val res = FlowLayoutEngine.layoutSequence(listOf(region), listOf(b to 0..3), article,
            FlowLayoutEngine.Options(300f, 10f, defaultLineHeight = 13f, autoGrowLastRegion = false), meas)
        assertTrue(res.overflow)
        assertEquals(listOf(FlowTextFragment(b, 0, 4)), res.pending)
        assertTrue(res.lines.flatMap { it.glyphs }.isEmpty())
    }

    @Test fun pendingKeepsParagraphNewlineAndCanContinueInNextRegion() {
        val b = BlockId("b")
        val text = "aaa\nbbb\nccc"
        val block = TextBlock(b, text)
        val article = Article("a", blocks = mapOf(b to block), logicalOrder = listOf(b), streams = emptyList(), mediaPlacements = emptyMap())
        val r1 = FlowRegion("r1", 0, listOf(FlowRing(listOf(
            FlowPoint(0f,0f), FlowPoint(300f,0f), FlowPoint(300f,18f), FlowPoint(0f,18f)
        ))), 0, referenceWidth = 300f)
        val r2 = FlowRegion("r2", 0, listOf(FlowRing(listOf(
            FlowPoint(0f,100f), FlowPoint(300f,100f), FlowPoint(300f,200f), FlowPoint(0f,200f)
        ))), 1, FlowRegionMode.CHAINED, referenceWidth = 300f)
        val meas = object : TextMeasurer {
            override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
            override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) = TextMetrics(10f, -10f, 3f)
        }
        val opt = FlowLayoutEngine.Options(300f, 10f, defaultLineHeight = 13f, autoGrowLastRegion = false)
        val p1 = FlowLayoutEngine.layoutSequence(listOf(r1), listOf(b to 0..(text.length - 1)), article, opt, meas)
        assertTrue(p1.overflow)
        assertTrue("pending 必须保留段落换行信息: ${p1.pending}", p1.pending.any { it.newlineAfter })
        // 把 pending 交给下一区域：按原段落边界单独成行，不粘成一行
        val p2 = FlowLayoutEngine.layoutFromPending(listOf(r2), p1.pending, article, opt, meas)
        assertFalse(p2.overflow)
        val texts = p2.lines.filter { it.glyphs.isNotEmpty() }.map { ln -> ln.glyphs.joinToString("") { g -> text.substring(g.from, g.to) } }
        assertTrue("段落不能被粘成一行: $texts", texts.any { it == "bbb" } && texts.any { it == "ccc" })
    }

    @Test fun autoGrowLastRegionMakesOverflowTextVisibleAndEditableNoPending() {
        val region = FlowRegion("r", 0, listOf(FlowRing(listOf(
            FlowPoint(0f,0f), FlowPoint(300f,0f), FlowPoint(300f,20f), FlowPoint(0f,20f)
        ))), 0, referenceWidth = 300f)
        val text = "abcdefghijklmnopqrstuvwxyz0123456789"
        val article = Article("a", blocks = mapOf(b to TextBlock(b, text)), logicalOrder = listOf(b),
            streams = emptyList(), mediaPlacements = emptyMap(), flowRegions = listOf(region))
        val meas = object : TextMeasurer {
            override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
            override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) = TextMetrics(10f, -10f, 3f)
        }
        val opt = FlowLayoutEngine.Options(contentWidth = 300f, baseFontPx = 10f, defaultLineHeight = 13f, autoGrowLastRegion = true)
        val res = FlowLayoutEngine.layoutSequence(listOf(region), listOf(b to 0..(text.length - 1)), article, opt, meas)
        assertFalse("显式 AUTO_GROW 不应留不可见 pending", res.overflow)
        assertEquals(text.length, res.lines.flatMap { it.glyphs }.size)
        assertNotNull(res.autoExtendedBottom)
        assertTrue(res.autoExtendedBottom!! > 20f)
    }

    @Test fun autoGrowWorksWhenRegionShorterThanOneLine() {
        val b = BlockId("b")
        val region = FlowRegion("r", 0, listOf(FlowRing(listOf(
            FlowPoint(0f,0f), FlowPoint(300f,0f), FlowPoint(300f,5f), FlowPoint(0f,5f)
        ))), 0, referenceWidth = 300f)
        val article = Article("a", blocks = mapOf(b to TextBlock(b, "abc")), logicalOrder = listOf(b),
            streams = emptyList(), mediaPlacements = emptyMap(), flowRegions = listOf(region))
        val meas = object : TextMeasurer {
            override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
            override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) = TextMetrics(10f, -10f, 3f)
        }
        val opt = FlowLayoutEngine.Options(contentWidth = 300f, baseFontPx = 10f, defaultLineHeight = 13f, autoGrowLastRegion = true)
        val res = FlowLayoutEngine.layoutSequence(listOf(region), listOf(b to 0..2), article, opt, meas)
        assertFalse(res.overflow)
        assertEquals(3, res.lines.flatMap { it.glyphs }.size)
        assertNotNull(res.autoExtendedBottom)
        assertTrue(res.autoExtendedBottom!! > 5f)
    }

    @Test fun extendedAreaIsWritableAndHitTestableForCaret() {
        val b = BlockId("b")
        val region = FlowRegion("r", 0, listOf(FlowRing(listOf(
            FlowPoint(0f,0f), FlowPoint(300f,0f), FlowPoint(300f,20f), FlowPoint(0f,20f)
        ))), 0, referenceWidth = 300f)
        val text = "abcdefghijklmnopqrstuvwxyz0123456789"
        val article = Article("a", blocks = mapOf(b to TextBlock(b, text)), logicalOrder = listOf(b),
            streams = emptyList(), mediaPlacements = emptyMap(), flowRegions = listOf(region))
        val meas = object : TextMeasurer {
            override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
            override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) = TextMetrics(10f, -10f, 3f)
        }
        val opt = FlowLayoutEngine.Options(contentWidth = 300f, baseFontPx = 10f, defaultLineHeight = 13f, autoGrowLastRegion = true)
        val res = FlowLayoutEngine.layoutSequence(listOf(region), listOf(b to 0..(text.length - 1)), article, opt, meas)
        val ext = res.extensions["r"]
        assertNotNull(ext)
        val yInExt = (ext!!.originalBottom + ext.extendedBottom) / 2f
        assertTrue(res.spansAt(region, yInExt, 300f).isNotEmpty())
        val hit = res.hitCaretAt("r", 10f, yInExt, 300f)
        assertNotNull("延长区域里的行必须能命中光标", hit)
    }

    @Test fun pendingPreservesEmptyParagraphStructure() {
        val b = BlockId("b")
        val text = "aaa\n\nbbb\nccc"
        val article = Article("a", blocks = mapOf(b to TextBlock(b, text)), logicalOrder = listOf(b),
            streams = emptyList(), mediaPlacements = emptyMap())
        val r = FlowRegion("r", 0, listOf(FlowRing(listOf(
            FlowPoint(0f,0f), FlowPoint(300f,0f), FlowPoint(300f,13f), FlowPoint(0f,13f)
        ))), 0, referenceWidth = 300f)
        val meas = object : TextMeasurer {
            override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
            override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) = TextMetrics(10f, -10f, 3f)
        }
        val opt = FlowLayoutEngine.Options(300f, 10f, defaultLineHeight = 13f, autoGrowLastRegion = false)
        val res = FlowLayoutEngine.layoutSequence(listOf(r), listOf(b to 0..(text.length - 1)), article, opt, meas)
        assertTrue(res.overflow)
        assertTrue("pending 必须保留空段落 newlineAfter", res.pending.any { it.start == it.end && it.newlineAfter })
    }

    @Test fun hitCaretAtReturnsExactOffsetInsideLongRunAndNullOutside() {
        val b = BlockId("b")
        val region = FlowRegion("r", 0, listOf(FlowRing(listOf(
            FlowPoint(0f,0f), FlowPoint(300f,0f), FlowPoint(300f,40f), FlowPoint(0f,40f)
        ))), 0, referenceWidth = 300f)
        val text = "abcdefgh"
        val article = Article("a", blocks = mapOf(b to TextBlock(b, text)), logicalOrder = listOf(b),
            streams = emptyList(), mediaPlacements = emptyMap(), flowRegions = listOf(region))
        val meas = object : TextMeasurer {
            override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
            override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) = TextMetrics(10f, -10f, 3f)
        }
        val res = FlowLayoutEngine.layoutSequence(listOf(region), listOf(b to 0..7), article, 300f, meas, 10f, 13f)
        // 点在第4个字 d 的左半（x=33）→ offset=3，UPSTREAM
        val c = res.hitCaretAt("r", 33f, 5f, 300f)
        assertNotNull(c)
        assertEquals(3, c!!.offset)
        assertEquals(CaretAffinity.UPSTREAM, c.affinity)
        // 点在第5个字 e 右半（x=47）→ offset=5
        val c2 = res.hitCaretAt("r", 47f, 5f, 300f)
        assertEquals(5, c2!!.offset)
        // 区域/行外（x=500）→ null，不被 nearest 吸回
        assertNull(res.hitCaretAt("r", 500f, 5f, 300f))
    }

    @Test fun autoGrowExtensionUsesActualLineHeightNotEstimate() {
        val b = BlockId("b")
        val region = FlowRegion("r", 0, listOf(FlowRing(listOf(
            FlowPoint(0f,0f), FlowPoint(300f,0f), FlowPoint(300f,20f), FlowPoint(0f,20f)
        ))), 0, referenceWidth = 300f)
        val block = TextBlock(b, "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789",
            spans = listOf(TextSpan(0, 36, TextStyle(fontScale = 3f))))
        val article = Article("a", blocks = mapOf(b to block), logicalOrder = listOf(b),
            streams = emptyList(), mediaPlacements = emptyMap(), flowRegions = listOf(region))
        val bigM = object : TextMeasurer {
            override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
            override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) = TextMetrics(fontSizePx, -fontSizePx, fontSizePx * 0.3f)
        }
        val opt = FlowLayoutEngine.Options(contentWidth = 300f, baseFontPx = 10f, defaultLineHeight = 13f, autoGrowLastRegion = true)
        val res = FlowLayoutEngine.layoutSequence(listOf(region), listOf(b to 0..35), article, opt, bigM)
        val ext = res.extensions["r"]
        assertNotNull(ext)
        val lastLine = res.lines.last { it.regionId == "r" }
        assertTrue("extension bottom 应覆盖最后一行实际底部", ext!!.extendedBottom >= lastLine.y + lastLine.height - 0.01f)
    }

    @Test fun emptyRegionGhostLineClickableInsideRejectsOutside() {
        val region = FlowRegion("r", 0, listOf(FlowRing(listOf(
            FlowPoint(100f,0f), FlowPoint(220f,0f), FlowPoint(220f,60f), FlowPoint(100f,60f)
        ))), 0, referenceWidth = 300f)
        val meas = object : TextMeasurer {
            override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
            override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) = TextMetrics(10f, -10f, 3f)
        }
        val article = Article("a", blocks = emptyMap(), logicalOrder = emptyList(), streams = emptyList(), mediaPlacements = emptyMap())
        val res = FlowLayoutEngine.layoutSequence(listOf(region), emptyList(), article, 300f, meas, 10f, 13f)
        assertTrue(res.lines.isNotEmpty())
        val inside = res.hitCaretAt("r", 150f, 5f, 300f)
        assertNotNull("空区域内部应能点出光标", inside)
        assertEquals(100f, inside!!.x, 0.5f)
        assertEquals(0, inside.offset)
        assertNull("区域右侧外部不能被 contentWidth 吸进来", res.hitCaretAt("r", 350f, 5f, 300f))
    }

    @Test fun glyphRightHalfAffinityIsDownstream() {
        val b = BlockId("b")
        val region = FlowRegion("r", 0, listOf(FlowRing(listOf(
            FlowPoint(0f,0f), FlowPoint(300f,0f), FlowPoint(300f,40f), FlowPoint(0f,40f)
        ))), 0, referenceWidth = 300f)
        val article = Article("a", blocks = mapOf(b to TextBlock(b, "abcd")), logicalOrder = listOf(b),
            streams = emptyList(), mediaPlacements = emptyMap(), flowRegions = listOf(region))
        val meas = object : TextMeasurer {
            override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
            override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) = TextMetrics(10f, -10f, 3f)
        }
        val res = FlowLayoutEngine.layoutSequence(listOf(region), listOf(b to 0..3), article, 300f, meas, 10f, 13f)
        val rightHalf = res.hitCaretAt("r", 17f, 5f, 300f)!!
        assertEquals(2, rightHalf.offset)
        assertEquals(CaretAffinity.DOWNSTREAM, rightHalf.affinity)
        val leftHalf = res.hitCaretAt("r", 11f, 5f, 300f)!!
        assertEquals(1, leftHalf.offset)
        assertEquals(CaretAffinity.UPSTREAM, leftHalf.affinity)
    }

    @Test fun secondEmptyRegionStillHasGhostLineWhenFirstRegionHasText() {
        val b = BlockId("b")
        val r1 = FlowRegion("r1", 0, listOf(FlowRing(listOf(
            FlowPoint(0f,0f), FlowPoint(300f,0f), FlowPoint(300f,40f), FlowPoint(0f,40f)
        ))), 0, FlowRegionMode.CHAINED, referenceWidth = 300f)
        val r2 = FlowRegion("r2", 0, listOf(FlowRing(listOf(
            FlowPoint(0f,100f), FlowPoint(300f,100f), FlowPoint(300f,160f), FlowPoint(0f,160f)
        ))), 1, FlowRegionMode.CHAINED, referenceWidth = 300f)
        val article = Article("a", blocks = mapOf(b to TextBlock(b, "abc")), logicalOrder = listOf(b),
            streams = emptyList(), mediaPlacements = emptyMap(), flowRegions = listOf(r1, r2))
        val meas = object : TextMeasurer {
            override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
            override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) = TextMetrics(10f, -10f, 3f)
        }
        val res = FlowLayoutEngine.layoutSequence(listOf(r1, r2), listOf(b to 0..2), article, 300f, meas, 10f, 13f)
        assertTrue(res.lines.any { it.regionId == "r1" && it.glyphs.isNotEmpty() })
        assertTrue("第二个空区域也必须有 ghost line", res.lines.any { it.regionId == "r2" })
        val hit = res.hitCaretAt("r2", 120f, 105f, 300f)
        assertNotNull("第二个空区域应能点出光标", hit)
    }

    @Test fun tinyTriangleGhostUsesRealSpanNotBoundingBox() {
        val region = FlowRegion("tri", 0, listOf(FlowRing(listOf(
            FlowPoint(0f,0f), FlowPoint(300f,0f), FlowPoint(0f,5f)
        ))), 0, referenceWidth = 300f)
        val article = Article("a", blocks = emptyMap(), logicalOrder = emptyList(), streams = emptyList(), mediaPlacements = emptyMap())
        val meas = object : TextMeasurer {
            override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
            override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) = TextMetrics(10f, -10f, 3f)
        }
        val res = FlowLayoutEngine.layoutSequence(listOf(region), emptyList(), article, 300f, meas, 10f, 13f)
        val line = res.lines.firstOrNull { it.regionId == "tri" }
        assertNotNull(line)
        // 三角形底部很窄：ghost span 右缘不应是整个外接框 300
        assertTrue("ghost 应使用真实 span 不是 bounding box，right=${line!!.fallbackRight}", line.fallbackRight < 300f)
    }
}
