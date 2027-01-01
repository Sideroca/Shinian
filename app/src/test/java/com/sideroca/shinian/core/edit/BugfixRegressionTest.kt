package com.sideroca.shinian.core.edit

import com.sideroca.shinian.core.data.ArticleCodec
import com.sideroca.shinian.core.data.ArticlePlainText
import com.sideroca.shinian.core.layout.ArticleLayout
import com.sideroca.shinian.core.layout.CaretPosition
import com.sideroca.shinian.core.layout.PageHit
import com.sideroca.shinian.core.layout.StreamLayoutConfig
import com.sideroca.shinian.core.layout.TextMeasurer
import com.sideroca.shinian.core.layout.TextMetrics
import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.InlineObject
import com.sideroca.shinian.core.model.MediaBlock
import com.sideroca.shinian.core.model.MediaKind
import com.sideroca.shinian.core.model.MediaPlacement
import com.sideroca.shinian.core.model.StreamAnchor
import com.sideroca.shinian.core.model.StreamHome
import com.sideroca.shinian.core.model.StreamId
import com.sideroca.shinian.core.model.TextBlock
import com.sideroca.shinian.core.model.TextStream
import com.sideroca.shinian.core.model.TextSpan
import com.sideroca.shinian.core.model.TextDefaults
import com.sideroca.shinian.core.model.TextStyle
import com.sideroca.shinian.core.space.CameraChannel
import com.sideroca.shinian.core.space.CameraChannelTrack
import com.sideroca.shinian.core.space.CameraState
import com.sideroca.shinian.core.space.CameraTrackScript
import com.sideroca.shinian.core.space.ChannelKeyframe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 这一轮代码审计修掉的 bug 的回归测试。 */
class BugfixRegressionTest {
    private class M : TextMeasurer {
        override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
        override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) =
            TextMetrics(10f, -10f, 3f)
    }

    @Test
    fun insertMediaIntoPlainLongNoteKeepsAllText() {
        val b = BlockId("t0")
        val text = (0 until 30).joinToString("\n") { "a" }
        val article = Article(
            id = "a",
            blocks = mapOf(b to TextBlock(b, text)),
            logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(1f, 1f), listOf(b))),
            mediaPlacements = emptyMap()
        )
        val s = EditorSession(article, CaretPosition(0, StreamId("main"), b, text.length))
        val cfg = StreamLayoutConfig(300f, 10f, textMediaGapPx = 5f, minTextWidth = 7f, mediaVerticalPad = 0f)
        val m = M()
        s.layout(cfg, m) // 记录 home（整页）
        val media = MediaBlock(BlockId("m1"), MediaKind.IMAGE, "/tmp/a.png")
        assertTrue(s.insertMedia(media, MediaPlacement(0, 150f, 80f, 100f, 100f), 300f, 7f, 5f))
        val page = ArticleLayout.layout(s.article, 0, cfg, m)
        val main = page.stream(StreamId("main"))!!
        assertEquals(30, main.lines.size)
        assertEquals(text.length, main.lines.last().endOffset)
        assertTrue(page.issues.toString(), page.issues.isEmpty())

        // 媒体下方的行仍属于 main 流，点击可精确命中
        val hit = page.caretForClick(10f, 200f)
        assertNotNull(hit)
        assertEquals(StreamId("main"), hit!!.streamId)
        assertEquals(b, hit.blockId)
    }

    @Test
    fun hitTestPrefersStreamHomeRegionOverLargerComputedRegion() {
        val l = BlockId("l")
        val r = BlockId("r")
        val m = BlockId("m")
        val left = StreamId("left")
        val right = StreamId("right")
        val article = Article(
            id = "a",
            blocks = mapOf(
                l to TextBlock(l, "abc"),
                r to TextBlock(r, "xyz"),
                m to MediaBlock(m, MediaKind.IMAGE)
            ),
            logicalOrder = listOf(l, m, r),
            streams = listOf(
                TextStream(left, 0, StreamAnchor(1f, 1f), listOf(l), StreamHome(0f, 95f, 0f, 80f)),
                TextStream(right, 0, StreamAnchor(299f, 1f), listOf(r), StreamHome(205f, 300f, 0f, 80f))
            ),
            mediaPlacements = mapOf(m to MediaPlacement(0, 100f, 300f, 100f, 80f))
        )
        val cfg = StreamLayoutConfig(300f, 10f, textMediaGapPx = 5f, minTextWidth = 7f, mediaVerticalPad = 0f)
        val page = ArticleLayout.layout(article, 0, cfg, M())
        // 计算出来的顶部整行区域 0..300 比两条流的 home（0..95 / 205..300）大，不能被它抢先命中
        val hit = page.caretForClick(20f, 5f)
        assertNotNull(hit)
        assertEquals(left, hit!!.streamId)
        assertEquals(l, hit.blockId)
    }

    @Test
    fun pendingStyleAppliesToNextTypedTextWithoutSelection() {
        val b = BlockId("t0")
        val article = Article(
            id = "a",
            blocks = mapOf(b to TextBlock(b, "ab")),
            logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(0f, 0f), listOf(b))),
            mediaPlacements = emptyMap()
        )
        val s = EditorSession(article, CaretPosition(0, StreamId("main"), b, 2))
        assertTrue(s.applyOrStoreStyle { it.copy(fontScale = 1.5f) })
        assertTrue(s.insertText("cd"))
        val nb = s.article.blocks[b] as TextBlock
        assertEquals("abcd", nb.text)
        assertEquals(1.5f, TextStyleOps.styleAt(nb, 2).fontScale, 0.001f)
        assertEquals(1.5f, TextStyleOps.styleAt(nb, 3).fontScale, 0.001f)
    }

    @Test
    fun pendingFontSizeSurvivesClickingBlankNearMediaAndAppliesToTypedText() {
        val t = BlockId("t0"); val m = BlockId("m")
        val article = Article(
            id = "a",
            blocks = mapOf(t to TextBlock(t, "abc"), m to MediaBlock(m, MediaKind.IMAGE)),
            logicalOrder = listOf(t, m),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(1f, 1f), listOf(t))),
            mediaPlacements = mapOf(m to MediaPlacement(0, 100f, 0f, 100f, 80f))
        )
        val s = EditorSession(article)
        val cfg = StreamLayoutConfig(300f, 10f, textMediaGapPx = 5f, minTextWidth = 7f, mediaVerticalPad = 0f, simpleFlow = true)
        val mtr = M()
        s.layout(cfg, mtr)
        assertTrue(s.applyOrStoreStyle { it.copy(fontScale = 0.6f) })
        val page = s.layout(cfg, mtr)
        val hit = s.placeCaretAt(page, 250f, 35f)
        assertTrue(hit is PageHit.Caret && hit.position.blockId == null)
        assertNotNull("点媒体旁空白不应丢掉待用字号", s.pendingStyle)
        assertTrue(s.insertText("x", page))
        val bid = s.caret!!.blockId!!
        val st = TextStyleOps.styleAt(s.article.blocks[bid] as TextBlock, 0)
        assertEquals(0.6f, st.fontScale, 0.001f)
    }

    @Test
    fun styleAtSelectionStartReflectsTextDefaultsAtVirtualCaretNearMedia() {
        val m = BlockId("m"); val t = BlockId("t0")
        val article = Article(
            id = "a",
            blocks = mapOf(m to MediaBlock(m, MediaKind.IMAGE), t to TextBlock(t, "abc")),
            logicalOrder = listOf(t, m),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(1f, 1f), listOf(t))),
            mediaPlacements = mapOf(m to MediaPlacement(0, 100f, 0f, 100f, 80f))
        )
        val s = EditorSession(article)
        s.textDefaults = TextDefaults(fontScale = 0.8f, alpha = 180)
        val cfg = StreamLayoutConfig(300f, 10f, textMediaGapPx = 5f, minTextWidth = 7f, mediaVerticalPad = 0f, simpleFlow = true)
        val mtr = M()
        val page = s.layout(cfg, mtr)
        val hit = s.placeCaretAt(page, 250f, 35f)
        assertTrue(hit is PageHit.Caret && hit.position.blockId == null)
        val st = s.styleAtSelectionStart()
        assertEquals(0.8f, st.fontScale, 0.001f)
        assertEquals(180, st.alpha)
    }

    @Test
    fun pendingStyleSurvivesMovingCaretToExistingText() {
        val t = BlockId("t0")
        val article = Article(
            id = "a",
            blocks = mapOf(t to TextBlock(t, "abcdef")),
            logicalOrder = listOf(t),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(1f, 1f), listOf(t))),
            mediaPlacements = emptyMap()
        )
        val s = EditorSession(article)
        val cfg = StreamLayoutConfig(300f, 10f, textMediaGapPx = 5f, minTextWidth = 7f, mediaVerticalPad = 0f, simpleFlow = true)
        val mtr = M()
        val page = s.layout(cfg, mtr)
        assertTrue(s.applyOrStoreStyle { it.copy(fontScale = 0.6f) })
        s.placeCaretAt(page, 25f, 5f)
        // 新语义：样式按钮状态（待用样式）移动光标后仍保留，下一次输入继续生效。
        assertNotNull(s.pendingStyle)
        assertTrue(s.insertText("X"))
        val st = TextStyleOps.styleAt(s.article.blocks[t] as TextBlock, s.caret!!.offsetInBlock - 1)
        assertEquals(0.6f, st.fontScale, 0.001f)
    }

    @Test
    fun pendingClearColorOverridesPreviousColoredText() {
        val b = BlockId("t0")
        val article = Article(
            id = "a",
            blocks = mapOf(b to TextBlock(b, "a", spans = listOf(TextSpan(0, 1, TextStyle(color = 0xFFFF0000.toInt()))))),
            logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(0f, 0f), listOf(b))),
            mediaPlacements = emptyMap()
        )
        val s = EditorSession(article, CaretPosition(0, StreamId("main"), b, 1))
        assertTrue(s.applyOrStoreStyle { it.copy(color = null) })
        assertTrue(s.insertText("b"))
        val nb = s.article.blocks[b] as TextBlock
        assertEquals(null, TextStyleOps.styleAt(nb, 1).color)
    }

    @Test
    fun rotatedMediaKeepsOccupancyBoundsForTextAvoidance() {
        val b = BlockId("t")
        val m = BlockId("m")
        val main = StreamId("main")
        val article = Article(
            id = "a",
            blocks = mapOf(
                b to TextBlock(b, "hello"),
                m to MediaBlock(m, MediaKind.VIDEO)
            ),
            logicalOrder = listOf(b, m),
            streams = listOf(TextStream(main, 0, StreamAnchor(299f, 50f), listOf(b))),
            mediaPlacements = mapOf(m to MediaPlacement(0, 100f, 40f, 100f, 40f, rotationDeg = 90f))
        )
        val cfg = StreamLayoutConfig(300f, 10f, textMediaGapPx = 5f, minTextWidth = 7f, mediaVerticalPad = 0f)
        val page = ArticleLayout.layout(article, 0, cfg, M())
        val region = page.stream(main)!!.region
        // 旋转只作用于视觉；布局避让仍按原占位框 100..200，加 5 pad，右区从 205 开始。
        assertEquals(205f, region.x0, 0.01f)
    }

    @Test
    fun deletePageRemovesItsContentAndRenumbersFollowingPages() {
        val s = EditorSession(com.sideroca.shinian.core.layout.ArticleBuilder.singleStream("a", "p0"))
        s.newPage()
        s.newPage()
        assertEquals(3, s.pageCount())
        assertTrue(s.deletePage(1))
        assertEquals(2, s.pageCount())
        assertTrue(s.article.streams.none { it.pageIndex > 1 })
        assertTrue(s.article.validate().toString(), s.article.validate().isEmpty())
    }

    @Test
    fun selectionHandlesResolvePerPageIndependently() {
        val t1 = BlockId("t1")
        val t2 = BlockId("t2")
        val s1 = StreamId("s1")
        val s2 = StreamId("s2")
        val article = Article(
            id = "a",
            blocks = mapOf(t1 to TextBlock(t1, "abc"), t2 to TextBlock(t2, "def")),
            logicalOrder = listOf(t1, t2),
            streams = listOf(
                TextStream(s1, 0, StreamAnchor(0f, 0f), listOf(t1)),
                TextStream(s2, 1, StreamAnchor(0f, 0f), listOf(t2))
            ),
            mediaPlacements = emptyMap()
        )
        val cfg = StreamLayoutConfig(300f, 10f, textMediaGapPx = 5f, minTextWidth = 7f, mediaVerticalPad = 0f)
        val m = M()
        val p0 = ArticleLayout.layout(article, 0, cfg, m)
        val p1 = ArticleLayout.layout(article, 1, cfg, m)
        val a = CaretPosition(0, s1, t1, 1, com.sideroca.shinian.core.layout.CaretAffinity.UPSTREAM)
        val b = CaretPosition(1, s2, t2, 1, com.sideroca.shinian.core.layout.CaretAffinity.DOWNSTREAM)
        val h0 = SelectionHandles.resolve(article, p0, a, b)
        assertNotNull(h0)
        assertNotNull(h0!!.first)
        assertNull(h0.second)
        val h1 = SelectionHandles.resolve(article, p1, a, b)
        assertNotNull(h1)
        assertNull(h1!!.first)
        assertNotNull(h1.second)
    }

    @Test
    fun collapsedSelectionDoesNotEatNextTypedChar() {
        val b = BlockId("t0")
        val article = Article(
            id = "a",
            blocks = mapOf(b to TextBlock(b, "hello")),
            logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(0f, 0f), listOf(b))),
            mediaPlacements = emptyMap()
        )
        val pos = CaretPosition(0, StreamId("main"), b, 2)
        val s = EditorSession(article, pos)
        s.setSelection(pos, pos)
        assertFalse(s.hasSelection())
        assertTrue(s.insertText("X"))
        assertTrue(s.insertText("Y"))
        assertEquals("heXYllo", (s.article.blocks[b] as TextBlock).text)
    }

    @Test
    fun deleteBackwardUtf16CountsSurrogatePairAsOneChar() {
        val b = BlockId("t0")
        val text = "a\uD83D\uDE00" // a 😀（emoji 占 2 个 UTF-16 码元）
        val article = Article(
            id = "a",
            blocks = mapOf(b to TextBlock(b, text)),
            logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(0f, 0f), listOf(b))),
            mediaPlacements = emptyMap()
        )
        val s = EditorSession(article, CaretPosition(0, StreamId("main"), b, text.length))
        // 输入法 deleteSurroundingText 对 emoji 传 2 个 UTF-16 码元，应只删这一个 emoji，不能连 a 也删掉
        assertTrue(s.deleteBackwardUtf16(2))
        assertEquals("a", (s.article.blocks[b] as TextBlock).text)
    }

    @Test
    fun expandFoldClipsObjectsCrossingFoldBoundary() {
        val b = BlockId("t0")
        val foldId = BlockId("fold")
        val otherId = BlockId("o2")
        val fold = InlineObject(foldId, 2, 3, 40f, -18f, 4f, "fold", mapOf("title" to "t", "hidden" to "XYZ"))
        val other = InlineObject(otherId, 1, 3, 20f, -10f, 3f, "math")
        val block = TextBlock(b, "ab\uE000cd", objects = listOf(fold, other))
        val article = Article(
            id = "a",
            blocks = mapOf(b to block),
            logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(0f, 0f), listOf(b))),
            mediaPlacements = emptyMap()
        )
        val s = EditorSession(article, CaretPosition(0, StreamId("main"), b, 0))
        assertTrue(s.expandFold(b, foldId))
        val nb = s.article.blocks[b] as TextBlock
        assertEquals("abXYZcd", nb.text)
        val o2 = nb.objects.first { it.id == otherId }
        assertEquals(1, o2.start)
        assertEquals(5, o2.end)
        assertTrue(s.article.validate().toString(), s.article.validate().isEmpty())
    }

    @Test
    fun deletingSelectionAcrossStreamsRemovesEmptyStream() {
        val t1 = BlockId("t1")
        val t2 = BlockId("t2")
        val s1 = StreamId("s1")
        val s2 = StreamId("s2")
        val article = Article(
            id = "a",
            blocks = mapOf(t1 to TextBlock(t1, "ab"), t2 to TextBlock(t2, "cd")),
            logicalOrder = listOf(t1, t2),
            streams = listOf(
                TextStream(s1, 0, StreamAnchor(0f, 0f), listOf(t1)),
                TextStream(s2, 0, StreamAnchor(0f, 0f), listOf(t2))
            ),
            mediaPlacements = emptyMap()
        )
        val s = EditorSession(article, CaretPosition(0, s1, t1, 1))
        s.setSelection(CaretPosition(0, s1, t1, 1), CaretPosition(0, s2, t2, 1))
        assertTrue(s.deleteSelection())
        assertEquals(1, s.article.streams.size)
        assertEquals(s1, s.article.streams.single().id)
        assertEquals("ad", (s.article.blocks[t1] as TextBlock).text)
        assertTrue(s.article.validate().toString(), s.article.validate().isEmpty())
    }

    @Test
    fun plainTextKeepsFoldedMediaPlaceholder() {
        val b = BlockId("t0")
        val obj = InlineObject(
            BlockId("o"), 1, 2, 24f, -18f, 6f, "media_fold",
            payload = mapOf("kind" to "VIDEO")
        )
        val article = Article(
            id = "a",
            blocks = mapOf(b to TextBlock(b, "a\uFFFCb", objects = listOf(obj))),
            logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(0f, 0f), listOf(b))),
            mediaPlacements = emptyMap()
        )
        val plain = ArticlePlainText.plain(article)
        assertTrue(plain.contains("［视频］"))
    }

    @Test
    fun emptyCameraTrackDoesNotOverrideDefaultCamera() {
        val script = CameraTrackScript(
            durationMs = 100L,
            tracks = listOf(
                CameraChannelTrack(CameraChannel.X, emptyList()),
                CameraChannelTrack(CameraChannel.ZOOM, listOf(ChannelKeyframe(0L, 2f)))
            ),
            defaultCamera = CameraState(centerX = 50f, zoom = 1f)
        )
        val c = script.sample(0L)
        assertEquals(50f, c.centerX, 0.01f)
        assertEquals(2f, c.zoom, 0.01f)
    }

    @Test
    fun unknownFutureFormatIsRejectedNotHalfDecoded() {
        assertNull(ArticleCodec.decode("{\"formatVersion\":3}"))
    }
}
