package com.sideroca.shinian.core.edit

import com.sideroca.shinian.core.flow.FlowPageAdapter
import com.sideroca.shinian.core.flow.FlowRegion
import com.sideroca.shinian.core.flow.FlowRing
import com.sideroca.shinian.core.flow.FlowPoint
import com.sideroca.shinian.core.layout.CaretPosition
import com.sideroca.shinian.core.layout.LayoutMode
import com.sideroca.shinian.core.layout.PageHit
import com.sideroca.shinian.core.layout.StreamLayoutConfig
import com.sideroca.shinian.core.layout.TextMeasurer
import com.sideroca.shinian.core.layout.TextMetrics
import com.sideroca.shinian.core.model.*
import org.junit.Assert.*
import org.junit.Test

/** 核心恶性 bug 回归：#36/#22b/#23/#6/#21/#3 + 样式 #18/#19/#16 + 性能 #22/#31。 */
class CoreMalignantBugTest {
    private class M(var count: Int = 0) : TextMeasurer {
        override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
        override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle): TextMetrics {
            count++
            return TextMetrics(10f, -10f, 3f)
        }
    }
    private val cfg = StreamLayoutConfig(
        contentWidth = 300f, baseFontPx = 10f, lineSpacingMultiplier = 1f, lineSpacingExtra = 0f,
        textMediaGapPx = 5f, minTextWidth = 7f, mediaVerticalPad = 0f,
        layoutMode = LayoutMode.POLYGON_V2, simpleFlow = true
    )

    private fun single(text: String): Article {
        val b = BlockId("b")
        return Article("a", blocks = mapOf(b to TextBlock(b, text)), logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("s"), 0, StreamAnchor(1f, 1f), listOf(b))),
            mediaPlacements = emptyMap())
    }

    private fun pageTexts(s: EditorSession, page: com.sideroca.shinian.core.layout.PageLayoutResult): List<String> =
        page.streams.flatMap { it.lines }.map { ln ->
            ln.glyphs.joinToString("") { g -> (s.article.blocks[g.blockId] as TextBlock).text.substring(g.from, g.to) }
        }

    @Test fun bug36EnterAtRightBlankKeepsOldTextFullWidthVisible() {
        val b = BlockId("b")
        val text = "hello world\nsecond line here\nthird line here"
        val s = EditorSession(single(text))
        val m = M()
        val page = s.layout(cfg, m)
        val hit = s.placeCaretAt(page, 200f, 5f)
        assertTrue("同行右侧空白应落行尾而不是虚拟新列: $hit", hit is PageHit.Caret)
        val pos = (hit as PageHit.Caret).position
        assertEquals(b, pos.blockId)
        assertNull(pos.virtualX)
        assertTrue(s.insertNewline(page))
        val page2 = s.layout(cfg, m)
        assertEquals("不得新建文字流窄列", 1, s.article.streams.size)
        assertTrue(s.article.blocks.values.filterIsInstance<TextBlock>().all { it.id == b })
        val texts = pageTexts(s, page2)
        assertTrue(texts.toString(), texts.any { it == "hello world" })
        assertTrue(texts.toString(), texts.any { it == "second line here" })
        assertTrue(texts.toString(), texts.any { it == "third line here" })
        // 旧文字仍在全宽（300）内排，不再被压成左侧窄列、右边空白。
        assertTrue(page2.streams.flatMap { it.lines }.all { it.x1 >= 299.5f })
        // 再回车/退格不应让任何旧文字隐身
        assertTrue(s.insertNewline(page2))
        val page3 = s.layout(cfg, m)
        assertTrue(pageTexts(s, page3).any { it == "second line here" })
        assertTrue(s.deleteBackward(1))
        assertTrue(pageTexts(s, s.layout(cfg, m)).any { it == "third line here" })
    }

    @Test fun bug23StyledInputAtRightBlankDoesNotCreateNarrowColumns() {
        val b = BlockId("b")
        val s = EditorSession(single("hi\nsecond line"))
        val m = M()
        val page = s.layout(cfg, m)
        assertTrue(s.applyOrStoreStyle { it.copy(shadow = true) })
        assertEquals(b, (s.placeCaretAt(page, 200f, 5f) as? PageHit.Caret)?.position?.blockId)
        assertTrue(s.insertText("新", page))
        assertEquals("hi新\nsecond line", (s.article.blocks[b] as TextBlock).text)
        val page2 = s.layout(cfg, m)
        assertEquals(1, s.article.streams.size)
        assertTrue(page2.streams.flatMap { it.lines }.filter { it.glyphs.isNotEmpty() }.all { it.x1 >= 299.5f })
    }

    @Test fun bug21PasteFarBelowLandsNearClickedRowNotTextEnd() {
        val b = BlockId("b")
        val s = EditorSession(single("hi"))
        val m = M()
        val page = s.layout(cfg, m)
        val hit = s.placeCaretAt(page, 2f, 100f)
        assertTrue(hit is PageHit.Caret)
        val pos = (hit as PageHit.Caret).position
        assertNull(pos.blockId)
        val vy = pos.virtualY ?: 0f
        assertTrue("虚拟光标应跟踪点击行: $vy", vy >= 70f)
        assertTrue(s.insertText("PASTE", page))
        val page2 = s.layout(cfg, m)
        val changed = s.article.blocks.values.filterIsInstance<TextBlock>().first { it.text.endsWith("PASTE") }
        val line = page2.streams.flatMap { it.lines }.first { it.blockId == changed.id && it.glyphs.isNotEmpty() }
        assertTrue("粘贴应落在点击行附近而不是上方末尾: y=${line.y} vy=$vy", kotlin.math.abs(line.y - vy) <= 14f)
        // 旧文字行仍在
        assertTrue(pageTexts(s, page2).any { it == "hi" })
        assertTrue("不应建窄列", s.article.streams.size == 1)
    }

    @Test fun bug22bTypeOnNextLineKeepsPreviousLinesVisible() {
        val b = BlockId("b")
        val s = EditorSession(single("hi"))
        val m = M()
        val page = s.layout(cfg, m)
        val hit = s.placeCaretAt(page, 5f, 20f)
        assertTrue(hit is PageHit.Caret && (hit as PageHit.Caret).position.blockId == null)
        assertTrue(s.insertText("new", page))
        assertEquals("hi", (s.article.blocks[b] as TextBlock).text)
        val page2 = s.layout(cfg, m)
        val texts = pageTexts(s, page2)
        assertTrue(texts.contains("hi"))
        assertTrue(texts.any { it == "new" })
        val newLine = page2.streams.flatMap { it.lines }.first { ln ->
            ln.glyphs.isNotEmpty() && (s.article.blocks[ln.blockId] as TextBlock).text.contains("new")
        }
        assertTrue(newLine.y >= 12f)
        assertEquals(1, s.article.streams.size)
    }

    @Test fun bug6AutoPairPasteInsideBracketsInMixedFlowPageStaysAtOldText() {
        val b = BlockId("b")
        val old = TextBlock(b, "hello world")
        val region = FlowRegion("r", 0, listOf(FlowRing(listOf(
            FlowPoint(0f, 0f), FlowPoint(300f, 0f), FlowPoint(300f, 200f), FlowPoint(0f, 200f)
        ))), 0, referenceWidth = 300f)
        val article = Article(
            "a", blocks = mapOf(b to old), logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("s"), 0, StreamAnchor(1f, 1f), listOf(b))),
            mediaPlacements = emptyMap(), flowRegions = listOf(region)
        )
        val s = EditorSession(article)
        val m = M()
        val page = s.layout(cfg, m)
        val fp = s.flowPageFor(page)
        assertNotNull(fp)
        // 旧文字在 flow 区域内（未归属）仍应优先命中旧文字块，而不是 flow 空区幽灵光标。
        val hit = FlowPageAdapter.hit(fp!!, 20f, 5f)
        assertTrue("旧文字不应被 flow 空区抢走: $hit", hit is PageHit.Caret)
        assertEquals(b, (hit as PageHit.Caret).position.blockId)
        s.placeCaretAt(page, 20f, 5f)
        assertTrue(s.insertAutoPairedText("《", page))
        val blockBeforePaste = s.article.blocks[b] as TextBlock
        val inner = blockBeforePaste.text.indexOf("《")
        assertTrue(inner >= 0)
        assertTrue(s.insertText("PASTE", page))
        val text = (s.article.blocks[b] as TextBlock).text
        assertTrue("粘贴应留在《》内: $text", text.contains("《PASTE》"))
        assertEquals("不应新建 flow 块吞并输入", 1, s.article.blocks.size)
        assertTrue("不应产生 flow 归属", s.article.flowBlockRegions.isEmpty())
    }

    @Test fun bug6AutoPairPasteInNormalSimpleFlowStaysInsidePair() {
        val b = BlockId("b")
        val s = EditorSession(single("hello world"))
        val m = M()
        val page = s.layout(cfg, m)
        val hit = s.placeCaretAt(page, 62f, 5f) as PageHit.Caret
        assertEquals(b, hit.position.blockId)
        assertTrue(s.insertAutoPairedText("（", page))
        assertTrue(s.insertText("PASTE", page))
        assertTrue((s.article.blocks[b] as TextBlock).text.contains("（PASTE）"))
    }

    @Test fun bug3VirtualBackspaceFarBlankStepsOneCellNotJumpFarUp() {
        val s = EditorSession(single("hi"))
        val m = M()
        val page = s.layout(cfg, m)
        val hit = s.placeCaretAt(page, 2f, 100f) as PageHit.Caret
        val vy = hit.position.virtualY ?: error("need virtual")
        assertTrue(s.deleteBackward())
        assertNull("远处空白退格不应跳到屏幕上方文字末尾", s.caret!!.blockId)
        assertTrue("应先往前一格: ${s.caret!!.virtualY} from $vy", s.caret!!.virtualY!! < vy)
        assertTrue(s.caret!!.virtualY!! <= vy - 5f)
        // 紧邻上一行退格仍可到行尾
        val page2 = s.layout(cfg, m)
        val near = s.placeCaretAt(page2, 2f, 18f) as PageHit.Caret
        assertTrue(near.position.blockId == null)
        assertTrue(s.deleteBackward())
        assertEquals(BlockId("b"), s.caret!!.blockId)
    }

    @Test fun bug19LeftRedTextDoesNotPolluteNewInputAndDefaultsDriveStyle() {
        val b = BlockId("b")
        val red = 0xFFFF0000.toInt()
        val blue = 0xFF0000FF.toInt()
        val article = Article(
            "a",
            blocks = mapOf(b to TextBlock(b, "a", spans = listOf(TextSpan(0, 1, TextStyle(color = red))))),
            logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("s"), 0, StreamAnchor(1f, 1f), listOf(b))),
            mediaPlacements = emptyMap()
        )
        val s = EditorSession(article, CaretPosition(0, StreamId("s"), b, 1))
        s.textDefaults = TextDefaults(color = blue)
        assertEquals(blue, s.styleAtSelectionStart().color)
        assertTrue(s.applyOrStoreStyle { it.copy(shadow = true) })
        assertTrue(s.insertText("x"))
        val newPos = s.caret!!.offsetInBlock - 1
        val st = TextStyleOps.styleAt(s.article.blocks[b] as TextBlock, newPos)
        assertEquals("左邻红字不应污染新输入颜色", blue, st.color)
        assertTrue("阴影应保留", st.shadow)
    }

    @Test fun bug16ShadowAndColorBothApplyInSequence() {
        val b = BlockId("b")
        val s = EditorSession(single(""), CaretPosition(0, StreamId("s"), b, 0))
        s.textDefaults = TextDefaults(shadow = true, alpha = 200)
        assertTrue(s.applyOrStoreStyle { it.copy(color = 0xFFAA0000.toInt()) })
        assertTrue(s.applyOrStoreStyle { it.copy(fontScale = 1.4f) })
        assertTrue(s.insertText("字"))
        val st = TextStyleOps.styleAt(s.article.blocks[b] as TextBlock, 0)
        assertTrue("阴影+字色+字号应同时生效: $st", st.shadow)
        assertEquals(0xFFAA0000.toInt(), st.color)
        assertEquals(1.4f, st.fontScale, 0.001f)
        assertEquals(200, st.alpha)
    }

    @Test fun bug18PendingStyleSurvivesCaretMoveCopyPasteAndDefaultsMerge() {
        val b = BlockId("b")
        val s = EditorSession(single("abcdef"))
        val m = M()
        val page = s.layout(cfg, m)
        s.placeCaretAt(page, 25f, 5f)
        assertTrue(s.applyOrStoreStyle { it.copy(fontScale = 1.5f) })
        // 点已有文字/移动光标后待用样式仍在
        val page2 = s.layout(cfg, m)
        s.placeCaretAt(page2, 20f, 5f)
        assertNotNull(s.pendingStyle)
        // 默认设置变化后 clearPendingStyle 合并新默认字段，不把待用字号/阴影直接清掉
        s.textDefaults = TextDefaults(shadow = true, alpha = 180)
        s.clearPendingStyle()
        assertTrue(s.insertText("X"))
        val pos = s.caret!!.offsetInBlock - 1
        val st = TextStyleOps.styleAt(s.article.blocks[b] as TextBlock, pos)
        assertEquals(1.5f, st.fontScale, 0.001f)
        assertTrue(st.shadow)
        assertEquals(180, st.alpha)
    }

    @Test fun bug22MeasureCacheReusedAcrossLayoutsAndDeletes() {
        val b = BlockId("b")
        val text = "这是一个用来测试长文本排版缓存的中文句子，包含标点和数字12345。".repeat(40)
        val article = Article("a", blocks = mapOf(b to TextBlock(b, text)), logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("s"), 0, StreamAnchor(1f, 1f), listOf(b))),
            mediaPlacements = emptyMap())
        val s = EditorSession(article, CaretPosition(0, StreamId("s"), b, text.length))
        val counter = M()
        s.layout(cfg, counter)
        val first = counter.count
        assertTrue(first > 0)
        s.layout(cfg, counter)
        assertEquals("同一 measurer 第二次排版应几乎全命中缓存", first, counter.count)
        s.deleteBackward(1)
        s.layout(cfg, counter)
        assertTrue("删字后重排增量测量应很小: ${counter.count - first}", counter.count - first <= 80)
    }

    @Test fun simpleFlowPendingTextGetsVisibleRecoveryStreamNotHidden() {
        val main = BlockId("main"); val narrow = BlockId("narrow")
        val mainText = "a".repeat(120)
        val article = Article(
            "a",
            blocks = mapOf(main to TextBlock(main, mainText), narrow to TextBlock(narrow, "R")),
            logicalOrder = listOf(main, narrow),
            streams = listOf(
                TextStream(StreamId("s0"), 0, StreamAnchor(1f, 1f), listOf(main)),
                TextStream(StreamId("s1"), 0, StreamAnchor(6f, 1f), listOf(narrow),
                    StreamHome(5f, 300f, 0f, 1e7f))
            ),
            mediaPlacements = emptyMap()
        )
        val s = EditorSession(article)
        val page = s.layout(cfg, M())
        val visible = page.streams.flatMap { it.lines }.flatMap { it.glyphs }
            .filter { it.blockId == main }.map { it.from }.sorted().distinct()
        assertTrue("主文字不能被窄列挤成 pending 后隐身: visible=${visible.size}/$mainText", visible.isNotEmpty())
        // 所有非换行字都应出现在某个可见行（恢复流兜底）。
        assertTrue(visible.size >= mainText.length - 3)
    }

    @Test fun colonDefaultSpacingFromGlyphDefaultsWithUserOverridePreserved() {
        val cjk = GlyphDefaults.EMPTY.forCodePoint('：'.code)
        val latin = GlyphDefaults.EMPTY.forCodePoint(':'.code)
        assertNotNull(cjk); assertNotNull(latin)
        assertTrue(cjk!!.spaceBeforeEm > 0f && cjk.spaceAfterEm > 0f)
        assertTrue(latin!!.spaceBeforeEm > 0f && latin.spaceAfterEm > 0f)
        val custom = GlyphAdjust(spaceBeforeEm = 0.3f, spaceAfterEm = 0.4f)
        val configured = GlyphDefaults.EMPTY.withCodePoint('：'.code, custom)
        assertEquals(custom, configured.forCodePoint('：'.code))
        val category = GlyphAdjust(spaceBeforeEm = 0.2f, spaceAfterEm = 0.21f)
        val configuredCat = GlyphDefaults.EMPTY.with(GlyphCategory.CJK_PUNCT, category)
        assertEquals(category, configuredCat.forCodePoint('：'.code))
    }
}
