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
import org.junit.Assert.assertNull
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
    fun simpleFlowBlankRightOfShortLineGoesLineEndNotNewColumn() {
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
        // 新语义（2027-01-02 修 #36/#23）：同一行右侧远处空白落行尾，不再新建会切开旧文字的窄列。
        assertEquals(t, far.position.blockId)
        assertEquals(4, far.position.offsetInBlock)
        assertNull(far.position.virtualX)
        assertTrue(s.insertText("右", page0))
        val p2 = s.layout(cfg, m)
        assertTrue("不得创建新窄列流", p2.streams.none { st -> st.lines.any { it.blockId != t && it.glyphs.isNotEmpty() } })
        val oldLines = p2.streams.asSequence().flatMap { it.lines.asSequence() }.filter { it.blockId == t }.toList()
        assertTrue(oldLines.isNotEmpty())
        assertEquals(0f, oldLines.first().x0, 0.5f)
        assertEquals(300f, oldLines.first().x1, 0.5f)
        assertEquals("ikjj右", (s.article.blocks[t] as TextBlock).text)
        val near = s.placeCaretAt(p2, 45f, 5f) as PageHit.Caret
        assertEquals(t, near.position.blockId)
        assertTrue(s.insertText("X", p2))
        assertEquals("ikjj右X", (s.article.blocks[t] as TextBlock).text)
    }

    @Test
    fun blankClickFarRightOfLineUsesLineEndWithoutNarrowColumn() {
        val b = BlockId("b")
        val article = Article(
            id = "edge", blocks = mapOf(b to TextBlock(b, "ikjj")), logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(1f, 1f), listOf(b))),
            mediaPlacements = emptyMap()
        )
        val s = EditorSession(article)
        val page = s.layout(cfg, m)
        val hit = s.placeCaretAt(page, 299f, 5f) as PageHit.Caret
        assertEquals(b, hit.position.blockId)
        assertEquals(4, hit.position.offsetInBlock)
        assertNull(hit.position.virtualX)
        assertTrue(s.insertText("Z", page))
        val p2 = s.layout(cfg, m)
        assertTrue("不得创建新窄列流", p2.streams.none { st -> st.lines.any { it.blockId != b && it.glyphs.isNotEmpty() } })
        assertEquals("ikjjZ", (s.article.blocks[b] as TextBlock).text)
    }

    @Test
    fun q24ClickInsideOldLeftColumnBelowMediaMakesOldColumnYieldAndSupportsUndoRedo() {
        val old = BlockId("old"); val mid = BlockId("m")
        val oldText = "a".repeat(80)
        val article = Article(
            id = "q24-overlap",
            blocks = mapOf(old to TextBlock(old, oldText), mid to MediaBlock(mid, MediaKind.IMAGE)),
            logicalOrder = listOf(old, mid),
            streams = listOf(TextStream(
                StreamId("left"), 0, StreamAnchor(1f, 1f), listOf(old),
                com.sideroca.shinian.core.model.StreamHome(0f, 195f, 0f, 1e7f)
            )),
            mediaPlacements = mapOf(mid to MediaPlacement(0, 200f, 0f, 100f, 100f))
        )
        val s = EditorSession(article)
        val page = s.layout(cfg, m)
        // 点在旧左列 x 范围内（100）、但位于媒体下方空白
        val hit = s.placeCaretAt(page, 100f, 105f)
        assertTrue(hit is PageHit.Caret)
        val pos = (hit as PageHit.Caret).position
        assertEquals(100f, pos.virtualX ?: -1f, 0.5f)
        assertTrue(s.insertText("新列", page))
        assertEquals("article valid", emptyList<String>(), s.article.validate())
        val newStream = s.article.streams.first { it.id == s.caret!!.streamId && it.id != StreamId("left") }
        assertEquals(100f, newStream.home!!.x0, 0.5f)
        assertEquals(300f, newStream.home!!.x1, 0.5f)
        val p2 = s.layout(cfg, m)
        // 新列占 100..300；旧左列在点击 y=100 以下只保留 0..95，不能叠字
        val newLines = p2.streams.filter { it.streamId == newStream.id }.flatMap { it.lines }
        assertTrue(newLines.isNotEmpty())
        assertTrue("新列应从 100 开始，实际 ${newLines.map { it.x0 }}", newLines.all { it.x0 >= 99.5f })
        val oldLinesBelow = p2.streams.first { it.streamId == StreamId("left") }.lines.filter { it.y >= 99.5f }
        assertTrue("旧列在点击 y 以下应让出被新列占用的部分", oldLinesBelow.all { it.x1 <= 95.6f })
        // 文字守恒 + 无行重叠
        assertCovered(s.article, p2)
        val allLines = p2.streams.flatMap { it.lines }.filter { it.glyphs.isNotEmpty() }
        for (i in allLines.indices) for (j in i + 1 until allLines.size) {
            val a = allLines[i]; val b = allLines[j]
            val overlap = a.y < b.bottom - 0.5f && b.y < a.bottom - 0.5f &&
                a.x0 < b.x1 - 0.5f && b.x0 < a.x1 - 0.5f
            assertTrue("新旧列文字行不应重叠", !overlap)
        }
        // logicalOrder / 纯文本不能丢字
        val logicalText = s.article.logicalOrder.mapNotNull { (s.article.blocks[it] as? TextBlock)?.text }.joinToString("")
        assertTrue(logicalText.contains(oldText) && logicalText.contains("新列"))
        // 撤销：整体回退新 stream + block，不留空流
        assertTrue(s.undo())
        assertEquals("撤销后新列流应消失", 1, s.article.streams.size)
        assertEquals(oldText, (s.article.blocks[old] as TextBlock).text)
        assertTrue(s.article.validate().isEmpty())
        // 重做：流/块/光标回来
        assertTrue(s.redo())
        assertEquals(2, s.article.streams.size)
        assertEquals("新列", (s.article.blocks[s.caret!!.blockId] as TextBlock).text)
        assertEquals(2, s.caret!!.offsetInBlock)
        val p3 = s.layout(cfg, m)
        assertNotNull(p3.resolveCaret(s.caret!!))
    }

    @Test
    fun a7a8MediaOnBlankParagraphPushesFollowingParagraphBelowVideoWithoutMovingMedia() {
        val b = BlockId("b"); val mid = BlockId("m")
        val txt = "url\n\n134697979\n\n111111"
        val off = 4 // 空行起点（前后都是换行）
        val article = Article(
            id = "a7a8",
            blocks = mapOf(b to TextBlock(b, txt)),
            logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(1f, 1f), listOf(b))),
            mediaPlacements = emptyMap()
        )
        val s = EditorSession(article, CaretPosition(0, StreamId("main"), b, off))
        val page0 = s.layout(cfg, m)
        val slot = com.sideroca.shinian.core.media.SimpleMediaAreaSolver.solve(page0, s.caret!!, 240f, 240f, 300f, 5f)!!
        // 媒体不是满宽，右侧仍有可用 span（才会复现旧 bug：后续段落绕到视频右侧顶部）
        assertTrue(slot.width < 295f)
        val pl = MediaPlacement(0, slot.x, slot.y, slot.width, slot.height, anchorBlockId = b, anchorOffset = off)
        val beforeW = pl.width; val beforeH = pl.height; val beforeX = pl.x; val beforeY = pl.y
        assertTrue(s.insertMedia(MediaBlock(mid, MediaKind.VIDEO), pl, 300f, 7f, 5f))
        val after = s.article.mediaPlacements[mid]!!
        // 1) 媒体尺寸/比例/位置完全不变
        assertEquals(beforeX, after.x, 0.01f); assertEquals(beforeY, after.y, 0.01f)
        assertEquals(beforeW, after.width, 0.01f); assertEquals(beforeH, after.height, 0.01f)
        val page = s.layout(cfg, m)
        val lines = page.stream(StreamId("main"))!!.lines
        val line134 = lines.first { it.startOffset == 5 && it.endOffset == 14 }
        // 2) 后续段落从视频底部之后开始，而不是在视频右侧顶部
        assertTrue("后续段落应在视频底部之下：y=${line134.y} bottom=${after.y + after.occupancyHeight}",
            line134.y >= after.y + after.occupancyHeight - 0.5f)
        assertEquals(0f, line134.x0, 0.5f)
        // 空行由媒体独占，不再留一条 ghost 行
        assertTrue(lines.none { it.startOffset == 4 && it.endOffset == 4 })
        // 文字都不丢
        assertCovered(s.article, page)
    }

    @Test
    fun a9ClickBelowRightMediaWhenMainStreamHasLinesAboveGoesToClickXNotLeftColumn() {
        val b = BlockId("b"); val mid = BlockId("m")
        val article = Article(
            id = "a9",
            blocks = mapOf(b to TextBlock(b, "a".repeat(80)), mid to MediaBlock(mid, MediaKind.VIDEO)),
            logicalOrder = listOf(b, mid),
            streams = listOf(TextStream(
                StreamId("main"), 0, StreamAnchor(1f, 1f), listOf(b),
                com.sideroca.shinian.core.model.StreamHome(0f, 300f, 0f, 1e7f)
            )),
            mediaPlacements = mapOf(mid to MediaPlacement(0, 200f, 10f, 100f, 120f))
        )
        val s = EditorSession(article)
        val page = s.layout(cfg, m)
        val hit = s.placeCaretAt(page, 250f, 140f) // 媒体底 130 下方、右侧点击
        assertTrue(hit is PageHit.Caret)
        val pos = (hit as PageHit.Caret).position
        assertEquals("点击 x 不应被夹回左列", 250f, pos.virtualX ?: -1f, 0.5f)
        assertTrue("虚拟行应在媒体底部之下，实际 ${pos.virtualY}", (pos.virtualY ?: 0f) >= 130f - 0.5f)
        assertTrue(s.insertText("X", page))
        val p2 = s.layout(cfg, m)
        val line = p2.streams.flatMap { it.lines }.firstOrNull { it.blockId == s.caret!!.blockId }
        assertNotNull(line)
        assertEquals("文字应从点击处(媒体下方)开始", 250f, line!!.x0, 0.5f)
        assertTrue("文字应在媒体底部下方", line.y >= 130f - 0.5f)
    }
}
