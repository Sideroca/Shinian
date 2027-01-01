package com.sideroca.shinian.core.edit

import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.StreamAnchor
import com.sideroca.shinian.core.model.StreamId
import com.sideroca.shinian.core.model.TextBlock
import com.sideroca.shinian.core.model.TextSpan
import com.sideroca.shinian.core.model.TextStream
import com.sideroca.shinian.core.model.TextStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 折叠交互核心：展开预览不删折叠、显式删除还原内容且一次 undo、返回不改变文档由 UI 层保证。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FoldInteractionTest {
    private val red = 0xFFFF0000.toInt()

    private fun sessionWithText(): EditorSession {
        val b = BlockId("b")
        val block = TextBlock(
            b, "hello world",
            spans = listOf(TextSpan(6, 11, TextStyle(color = red, bold = 1f)))
        )
        val article = Article(
            id = "a",
            blocks = mapOf(b to block),
            logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(0f, 0f), listOf(b))),
            mediaPlacements = emptyMap()
        )
        val s = EditorSession(article)
        s.selectTextRange(b, 6, 11)
        assertTrue(s.foldSelection("目录项", 80f, -12f, 4f))
        return s
    }

    @Test
    fun foldSelectionStoresHiddenContentAndPreviewDoesNotMutate() {
        val s = sessionWithText()
        val b = BlockId("b")
        val block = s.article.blocks[b] as TextBlock
        assertEquals("hello \uE000", block.text)
        val fold = block.objects.single()
        assertEquals("fold", fold.kind)
        assertEquals("目录项", fold.payload["title"])
        val undoBefore = s.undoDepth
        val articleBefore = s.article

        // 展开内容 = 只读预览：返回隐藏文字，但 Article / 撤销栈完全不变，折叠对象仍在。
        val preview = s.foldPreviewText(b, fold.id)
        assertEquals("world", preview)
        assertSame(articleBefore, s.article)
        assertEquals(undoBefore, s.undoDepth)
        assertTrue((s.article.blocks[b] as TextBlock).objects.any { it.id == fold.id })
        assertNull(s.foldPreviewText(b, BlockId("no_such_object")))
        assertNull(s.foldPreviewText(BlockId("no_such_block"), fold.id))
    }

    @Test
    fun explicitDeleteRestoresContentInOneUndoAndPreviewStillAvailable() {
        val s = sessionWithText()
        val b = BlockId("b")
        val fold = (s.article.blocks[b] as TextBlock).objects.single()
        val undoBefore = s.undoDepth

        assertTrue(s.removeFoldRestoringContent(b, fold.id))
        val restored = s.article.blocks[b] as TextBlock
        assertEquals("hello world", restored.text)
        assertTrue(restored.objects.isEmpty())
        // 样式随隐藏内容还原
        assertEquals(red, TextStyleOps.styleAt(restored, 6).color)
        assertEquals(1f, TextStyleOps.styleAt(restored, 6).bold, 0.001f)
        // 一次删除只进一格撤销
        assertEquals(undoBefore + 1, s.undoDepth)

        // 撤销一次 → 折叠完整回来（折叠对象/隐藏内容都在），再前进 → 又还原
        assertTrue(s.undo())
        val foldedAgain = s.article.blocks[b] as TextBlock
        assertEquals("hello \uE000", foldedAgain.text)
        val obj = foldedAgain.objects.single()
        assertEquals("fold", obj.kind)
        assertEquals("world", s.foldPreviewText(b, obj.id))
        assertTrue(s.redo())
        assertEquals("hello world", (s.article.blocks[b] as TextBlock).text)
        assertFalse((s.article.blocks[b] as TextBlock).objects.any { it.kind == "fold" })
    }

    @Test
    fun backspaceForwardAndSelectionDeleteOnFoldPlaceholderRestoreContent() {
        // 退格删占位符：还原隐藏内容，不丢字
        val s1 = sessionWithText()
        val b = BlockId("b")
        // foldSelection 后光标在占位符右侧（offset=7）
        assertTrue(s1.deleteBackward())
        val restored = s1.article.blocks[b] as TextBlock
        assertEquals("hello world", restored.text)
        assertTrue(restored.objects.isEmpty())
        // 一次撤销回到折叠
        assertTrue(s1.undo())
        val folded = s1.article.blocks[b] as TextBlock
        assertEquals("hello \uE000", folded.text)
        val foldObj = folded.objects.single()
        assertEquals("world", s1.foldPreviewText(b, foldObj.id))

        // Delete 键在占位符左侧：同样还原
        val s2 = sessionWithText()
        s2.setCaretPosition(com.sideroca.shinian.core.layout.CaretPosition(
            0, StreamId("main"), b, 6, com.sideroca.shinian.core.layout.CaretAffinity.UPSTREAM
        ))
        assertTrue(s2.deleteForward())
        assertEquals("hello world", (s2.article.blocks[b] as TextBlock).text)
        assertTrue((s2.article.blocks[b] as TextBlock).objects.isEmpty())
        assertTrue(s2.undo())
        assertEquals("hello \uE000", (s2.article.blocks[b] as TextBlock).text)

        // 选区恰好只选中折叠占位符按删除：同样还原隐藏内容而不是删丢
        val s3 = sessionWithText()
        assertTrue(s3.selectTextRange(b, 6, 7))
        assertTrue(s3.deleteSelection())
        assertEquals("hello world", (s3.article.blocks[b] as TextBlock).text)
        assertTrue((s3.article.blocks[b] as TextBlock).objects.isEmpty())
        assertTrue(s3.undo())
        assertEquals("hello \uE000", (s3.article.blocks[b] as TextBlock).text)
        assertTrue((s3.article.blocks[b] as TextBlock).objects.any { it.kind == "fold" })
    }

    @Test
    fun previewOfLegacyHiddenPayloadFallback() {
        val b = BlockId("b")
        val foldId = BlockId("f")
        val obj = com.sideroca.shinian.core.model.InlineObject(
            foldId, 1, 2, 60f, -12f, 3f, "fold",
            mapOf("title" to "T", "hidden" to "legacy content")
        )
        val block = TextBlock(b, "a\uE000c", objects = listOf(obj))
        val article = Article(
            id = "a",
            blocks = mapOf(b to block),
            logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(0f, 0f), listOf(b))),
            mediaPlacements = emptyMap()
        )
        val s = EditorSession(article)
        assertEquals("legacy content", s.foldPreviewText(b, foldId))
        // 展开预览同样不改文档
        assertEquals(0, s.undoDepth)
        assertNotNull(s.article.blocks[b])
    }
}
