package com.sideroca.shinian.core.edit

import com.sideroca.shinian.core.layout.CaretPosition
import com.sideroca.shinian.core.layout.PageHit
import com.sideroca.shinian.core.layout.StreamLayoutConfig
import com.sideroca.shinian.core.layout.TextMeasurer
import com.sideroca.shinian.core.layout.TextMetrics
import com.sideroca.shinian.core.media.MediaCaretDeletionRule
import com.sideroca.shinian.core.media.MediaDeleteDirection
import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.MediaBlock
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

/** 媒体插入/删除/光标贴边删除/删后位置复原/无 stale page 双删（纯 JVM）。 */
class MediaDeleteFlowTest {
    private class M : TextMeasurer {
        override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
        override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) =
            TextMetrics(10f, -10f, 3f)
    }

    private val cfg = StreamLayoutConfig(
        contentWidth = 300f, baseFontPx = 10f, lineSpacingMultiplier = 1f, lineSpacingExtra = 0f,
        textMediaGapPx = 5f, minTextWidth = 7f, mediaVerticalPad = 0f
    )

    private fun rightOfMediaArticle(mediaHeight: Float = 180f): Article {
        val m = BlockId("m"); val b = BlockId("b")
        val right = StreamId("right")
        return Article(
            id = "a",
            blocks = mapOf(
                m to MediaBlock(m, MediaKind.VIDEO),
                b to TextBlock(b, "abc")
            ),
            logicalOrder = listOf(m, b),
            streams = listOf(TextStream(right, 0, StreamAnchor(299f, 1f), listOf(b))),
            mediaPlacements = mapOf(m to MediaPlacement(0, 100f, 0f, 100f, mediaHeight))
        )
    }

    @Test
    fun backspaceDeletesAdjacentMediaEvenWhenMoreTextIsToTheRight() {
        val article = rightOfMediaArticle(mediaHeight = 180f)
        val right = StreamId("right")
        val s = EditorSession(article, CaretPosition(0, right, BlockId("b"), 0))
        val page = s.layout(cfg, M())
        assertEquals(BlockId("m"), MediaCaretDeletionRule.adjacentMedia(
            page, s.caret, MediaDeleteDirection.BACKWARD
        ))
        assertTrue(s.deleteBackward())
        assertFalse(s.article.blocks.containsKey(BlockId("m")))
        assertFalse(s.article.mediaPlacements.containsKey(BlockId("m")))
        assertEquals("abc", (s.article.blocks[BlockId("b")] as TextBlock).text)
        assertTrue(s.article.validate().toString(), s.article.validate().isEmpty())
        // 文本仍在，删除媒体后回到整行
        val after = s.layout(cfg, M())
        val line = after.streams.first { it.lines.any { l -> l.blockId == BlockId("b") } }.lines.first()
        assertEquals(0f, line.x0, 0.01f)
    }

    @Test
    fun backspaceDeletesAdjacentMediaByGeometryRegardlessOfLogicalOrder() {
        val m = BlockId("m"); val b = BlockId("b")
        val right = StreamId("right")
        // 逻辑顺序反而是文字在前、媒体在后，但排版上文字紧贴媒体右侧：仍按几何规则删媒体
        val article = Article(
            id = "a",
            blocks = mapOf(
                b to TextBlock(b, "abc"),
                m to MediaBlock(m, MediaKind.VIDEO)
            ),
            logicalOrder = listOf(b, m),
            streams = listOf(TextStream(right, 0, StreamAnchor(299f, 1f), listOf(b))),
            mediaPlacements = mapOf(m to MediaPlacement(0, 100f, 0f, 100f, 120f))
        )
        val s = EditorSession(article, CaretPosition(0, right, b, 0))
        s.layout(cfg, M())
        assertTrue(s.deleteBackward())
        assertFalse(s.article.blocks.containsKey(m))
        assertEquals("abc", (s.article.blocks[b] as TextBlock).text)
    }

    @Test
    fun backspaceDeletesMediaFromBlankRightRegionVirtualCaret() {
        val t = BlockId("t"); val m = BlockId("m"); val main = StreamId("main")
        val article = Article(
            id = "a",
            blocks = mapOf(
                t to TextBlock(t, "hi"),
                m to MediaBlock(m, MediaKind.IMAGE)
            ),
            logicalOrder = listOf(t, m),
            streams = listOf(TextStream(main, 0, StreamAnchor(1f, 1f), listOf(t))),
            mediaPlacements = mapOf(m to MediaPlacement(0, 100f, 0f, 100f, 80f))
        )
        val s = EditorSession(article)
        val page = s.layout(cfg, M())
        val rightEmpty = page.streams.firstOrNull { it.region.x0 >= 200f } ?: error("no right region")
        val hit = s.placeCaretAt(page, rightEmpty.region.x0 + 20f, rightEmpty.region.y0 + 30f)
        assertTrue(hit is PageHit.Caret && hit.position.blockId == null)
        assertTrue(s.deleteBackward())
        assertFalse(s.article.mediaPlacements.containsKey(m))
        assertFalse(s.article.blocks.containsKey(m))
        // 删后光标回到原文字末尾插入点，而不是留在回收流上变“行最左”虚拟光标；
        // 再退格最多删一个字，不会因为 stale page 乱跳/多删。
        assertEquals(t, s.caret!!.blockId)
        assertEquals(2, s.caret!!.offsetInBlock)
        assertTrue(s.deleteBackward())
        assertEquals("h", (s.article.blocks[t] as TextBlock).text)
        assertTrue(s.article.validate().toString(), s.article.validate().isEmpty())
    }

    @Test
    fun backspaceWithTextBetweenMediaAndCaretDeletesTextNotMedia() {
        val article = rightOfMediaArticle()
        val right = StreamId("right")
        val b = BlockId("b")
        val s = EditorSession(article, CaretPosition(0, right, b, 3))
        val page = s.layout(cfg, M())
        // 光标 x=235，媒体右缘 200，中间有 "abc" 字形 → 规则不判媒体
        assertNull(MediaCaretDeletionRule.adjacentMedia(page, s.caret, MediaDeleteDirection.BACKWARD))
        assertTrue(s.deleteBackward())
        assertEquals("ab", (s.article.blocks[b] as TextBlock).text)
        assertTrue(s.article.mediaPlacements.containsKey(BlockId("m")))
    }

    @Test
    fun deleteForwardUsesSameAdjacencyRuleForMediaOnRight() {
        val t = BlockId("t"); val m = BlockId("m"); val main = StreamId("main")
        val article = Article(
            id = "a",
            blocks = mapOf(
                t to TextBlock(t, "abc"),
                m to MediaBlock(m, MediaKind.VIDEO)
            ),
            logicalOrder = listOf(t, m),
            streams = listOf(TextStream(main, 0, StreamAnchor(1f, 1f), listOf(t))),
            mediaPlacements = mapOf(m to MediaPlacement(0, 100f, 0f, 100f, 80f))
        )
        val s = EditorSession(article, CaretPosition(0, main, t, 3))
        val page = s.layout(cfg, M())
        assertEquals(m, MediaCaretDeletionRule.adjacentMedia(page, s.caret, MediaDeleteDirection.FORWARD))
        assertTrue(s.deleteForward())
        assertFalse(s.article.mediaPlacements.containsKey(m))
        assertEquals("abc", (s.article.blocks[t] as TextBlock).text)
    }

    @Test
    fun insertThenDeleteMediaRestoresParagraphPositionsAndCaret() {
        val b0 = BlockId("b0")
        val main = StreamId("main")
        val article = Article(
            id = "a",
            blocks = mapOf(b0 to TextBlock(b0, "hello world")),
            logicalOrder = listOf(b0),
            streams = listOf(TextStream(main, 0, StreamAnchor(1f, 1f), listOf(b0))),
            mediaPlacements = emptyMap()
        )
        val s = EditorSession(article, CaretPosition(0, main, b0, 5))
        val original = s.layout(cfg, M())
        val originalLine = original.stream(main)!!.lines.single()
        val originalGlyphs = originalLine.glyphs.map { Triple(it.from, it.to, it.x) }

        val m = BlockId("m")
        val media = MediaBlock(m, MediaKind.VIDEO, "/tmp/a.mp4")
        assertTrue(s.insertMedia(media, MediaPlacement(0, 60f, 0f, 80f, 20f), 300f, 7f, 5f))
        val afterInsert = s.layout(cfg, M())
        val suffixId = s.caret!!.blockId!!
        assertTrue(afterInsert.streams.any { suffixId in it.lines.map { l -> l.blockId } })
        assertEquals(2, s.article.streams.size)

        // 光标在媒体右侧紧邻的 suffix 块开头：退格删媒体，并拼回原段落
        assertTrue(s.deleteBackward())
        assertFalse(s.article.blocks.containsKey(m))
        assertEquals(1, s.article.blocks.size)
        val restoredBlock = s.article.blocks[b0] as TextBlock
        assertEquals("hello world", restoredBlock.text)
        assertEquals(1, s.article.streams.size)
        assertEquals(main, s.article.streams.single().id)
        assertEquals(listOf(b0), s.article.streams.single().blockIds)
        assertEquals(b0, s.caret!!.blockId)
        assertEquals(5, s.caret!!.offsetInBlock)
        assertEquals(StreamId("main"), s.caret!!.streamId)
        assertEquals(-1, s.caret!!.rowHint)
        assertNull(s.caret!!.virtualY)
        assertTrue(s.article.validate().toString(), s.article.validate().isEmpty())

        // 位置复原：与插入前逐字形一致
        val restored = s.layout(cfg, M())
        val restoredLines = restored.stream(main)!!.lines
        assertEquals(1, restoredLines.size)
        val restoredLine = restoredLines.single()
        assertEquals(originalLine.y, restoredLine.y, 0.01f)
        assertEquals(originalLine.x0, restoredLine.x0, 0.01f)
        assertEquals(originalGlyphs, restoredLine.glyphs.map { Triple(it.from, it.to, it.x) })

        // 下一次退格最多删一个字，不会“一次删两行”
        assertTrue(s.deleteBackward())
        assertEquals("hell world", (s.article.blocks[b0] as TextBlock).text)
    }

    @Test
    fun nestedMediaSplitsMergeBackWithCaretOffsetMapping() {
        val b0 = BlockId("b0")
        val main = StreamId("main")
        val article = Article(
            id = "a",
            blocks = mapOf(b0 to TextBlock(b0, "abcdef")),
            logicalOrder = listOf(b0),
            streams = listOf(TextStream(main, 0, StreamAnchor(1f, 1f), listOf(b0))),
            mediaPlacements = emptyMap()
        )
        val s = EditorSession(article, CaretPosition(0, main, b0, 3))
        s.layout(cfg, M())
        val m1 = BlockId("m1"); val m2 = BlockId("m2")
        assertTrue(s.insertMedia(MediaBlock(m1, MediaKind.IMAGE), MediaPlacement(0, 50f, 0f, 40f, 20f), 300f, 7f, 5f))
        s.layout(cfg, M())
        val suffix1 = s.caret!!.blockId!!
        assertTrue(s.insertMedia(MediaBlock(m2, MediaKind.VIDEO), MediaPlacement(0, 100f, 0f, 40f, 20f), 300f, 7f, 5f))
        s.layout(cfg, M())
        val suffix2 = s.caret!!.blockId!!
        assertEquals(3, s.article.blocks.count { it.value is TextBlock })
        // 把光标放到第二段 suffix2 offset=2
        val pos = CaretPosition(0, s.caret!!.streamId, suffix2, 2)
        s.setSelection(pos, pos)
        assertFalse(s.hasSelection())

        assertTrue(s.deleteMediaBlock(m1))
        assertFalse(s.article.blocks.containsKey(m1))
        assertFalse(s.article.blocks.containsKey(suffix1))
        assertEquals("abc", (s.article.blocks[b0] as TextBlock).text)
        assertTrue(s.article.blocks.containsKey(suffix2))

        assertTrue(s.deleteMediaBlock(m2))
        assertFalse(s.article.blocks.containsKey(m2))
        assertFalse(s.article.blocks.containsKey(suffix2))
        assertEquals("abcdef", (s.article.blocks[b0] as TextBlock).text)
        assertEquals(1, s.article.blocks.size)
        assertEquals(1, s.article.streams.size)
        assertEquals(b0, s.caret!!.blockId)
        assertEquals(5, s.caret!!.offsetInBlock) // 3 + 2
        assertTrue(s.article.validate().toString(), s.article.validate().isEmpty())
        assertEquals(1, s.layout(cfg, M()).stream(main)!!.lines.size)
    }

    @Test
    fun deleteMediaThenBackspaceWithoutRelayoutDeletesAtMostOneChar() {
        val b0 = BlockId("b0"); val m = BlockId("m"); val main = StreamId("main")
        val article = Article(
            id = "a",
            blocks = mapOf(
                b0 to TextBlock(b0, "ab"),
                m to MediaBlock(m, MediaKind.VIDEO)
            ),
            logicalOrder = listOf(b0, m),
            streams = listOf(TextStream(main, 0, StreamAnchor(1f, 1f), listOf(b0))),
            mediaPlacements = mapOf(m to MediaPlacement(0, 100f, 0f, 100f, 80f))
        )
        val s = EditorSession(article, CaretPosition(0, main, b0, 2))
        s.layout(cfg, M()) // 记录旧布局（含媒体）
        assertTrue(s.deleteMediaBlock(m))
        // 不主动重新 layout：session 内部不能拿旧 layout 决定删除
        assertEquals(2, s.caret!!.offsetInBlock)
        assertTrue(s.deleteBackward())
        assertEquals("a", (s.article.blocks[b0] as TextBlock).text)
        assertTrue(s.article.validate().toString(), s.article.validate().isEmpty())
    }

    @Test
    fun backspaceAtStartBelowRightMediaMovesToMediaRightSlotThenDeletes() {
        val l = BlockId("l"); val m = BlockId("m"); val r = BlockId("r")
        val left = StreamId("left"); val below = StreamId("below")
        val article = Article(
            id = "a",
            blocks = mapOf(
                l to TextBlock(l, "abc"),
                m to MediaBlock(m, MediaKind.IMAGE),
                r to TextBlock(r, "next")
            ),
            logicalOrder = listOf(l, m, r),
            streams = listOf(
                TextStream(left, 0, StreamAnchor(1f, 1f), listOf(l)),
                TextStream(below, 0, StreamAnchor(1f, 85f), listOf(r))
            ),
            // 媒体靠右且右侧只剩几像素窄缝 → 下方文字流在媒体下面；右侧仍有 caretOnly 光标槽。
            mediaPlacements = mapOf(m to MediaPlacement(0, 100f, 0f, 190f, 80f))
        )
        val s = EditorSession(article, CaretPosition(0, below, r, 0))
        val page = s.layout(cfg, M())
        assertNull(MediaCaretDeletionRule.adjacentMedia(page, s.caret, MediaDeleteDirection.BACKWARD))
        // 下一行最左按退格：只移动光标到上一行右侧媒体槽，不删媒体。
        assertTrue(s.deleteBackward())
        assertTrue("第一次退格不应直接删媒体", s.article.blocks.containsKey(m))
        val afterMove = s.layout(cfg, M())
        val geo = afterMove.resolveCaret(s.caret!!)
        assertNotNull("光标应落到媒体右侧窄缝槽并可解析", geo)
        assertTrue("光标应在媒体右侧（x >= 290）", geo!!.x >= 290f)
        assertNull(s.caret!!.blockId)
        // 再按一次退格才删媒体，并回到被删媒体原本的文字插入点。
        assertTrue(s.deleteBackward())
        assertFalse(s.article.blocks.containsKey(m))
        assertFalse(s.article.mediaPlacements.containsKey(m))
        assertEquals(l, s.caret!!.blockId)
        assertEquals(3, s.caret!!.offsetInBlock)
        assertEquals("abcnext", (s.article.blocks[l] as TextBlock).text)
        assertTrue(s.article.validate().toString(), s.article.validate().isEmpty())
    }

    @Test
    fun deletingMediaFromVirtualRightSlotKeepsCaretAtInsertionPoint() {
        val l = BlockId("l"); val m = BlockId("m"); val left = StreamId("left")
        val article = Article(
            id = "a",
            blocks = mapOf(l to TextBlock(l, "abc"), m to MediaBlock(m, MediaKind.IMAGE)),
            logicalOrder = listOf(l, m),
            streams = listOf(TextStream(left, 0, StreamAnchor(1f, 1f), listOf(l))),
            mediaPlacements = mapOf(m to MediaPlacement(0, 100f, 0f, 190f, 80f))
        )
        val s = EditorSession(article)
        val page = s.layout(cfg, M())
        val rightSlot = page.regions.firstOrNull { it.x0 >= 289f && it.y0 < 10f }
            ?: error("need right caret slot")
        val hit = s.placeCaretAt(page, rightSlot.x0 + 0.5f, 1f)
        assertTrue(hit is PageHit.Caret)
        assertNull(s.caret!!.blockId)
        assertTrue(s.deleteBackward())
        assertFalse(s.article.blocks.containsKey(m))
        // 删媒体后不能变成“模型行最左”的虚拟光标：应回到前缀文字末尾插入点。
        assertEquals(l, s.caret!!.blockId)
        assertEquals(3, s.caret!!.offsetInBlock)
        assertNotNull(s.layout(cfg, M()).resolveCaret(s.caret!!))
        assertTrue(s.article.validate().toString(), s.article.validate().isEmpty())
    }

    @Test
    fun imeUtf16BackspaceAtBlockStartStillDeletesAdjacentMedia() {
        val article = rightOfMediaArticle()
        val s = EditorSession(article, CaretPosition(0, StreamId("right"), BlockId("b"), 0))
        s.layout(cfg, M())
        assertTrue(s.deleteBackwardUtf16(1))
        assertFalse(s.article.mediaPlacements.containsKey(BlockId("m")))
        assertEquals("abc", (s.article.blocks[BlockId("b")] as TextBlock).text)
    }
}
