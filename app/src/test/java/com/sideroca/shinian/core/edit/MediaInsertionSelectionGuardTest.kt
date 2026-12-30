package com.sideroca.shinian.core.edit

import com.sideroca.shinian.core.layout.CaretPosition
import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.MediaBlock
import com.sideroca.shinian.core.model.MediaKind
import com.sideroca.shinian.core.model.MediaPlacement
import com.sideroca.shinian.core.model.StreamAnchor
import com.sideroca.shinian.core.model.StreamId
import com.sideroca.shinian.core.model.TextBlock
import com.sideroca.shinian.core.model.TextStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 有选区时禁止插入媒体（图片/视频/音频），选区保留；折叠不是媒体可插入。 */
class MediaInsertionSelectionGuardTest {
    private fun selectedSession(): EditorSession {
        val b = BlockId("b0")
        val main = StreamId("main")
        val article = Article(
            id = "a",
            blocks = mapOf(b to TextBlock(b, "abcdef")),
            logicalOrder = listOf(b),
            streams = listOf(TextStream(main, 0, StreamAnchor(1f, 1f), listOf(b))),
            mediaPlacements = emptyMap()
        )
        val s = EditorSession(article, CaretPosition(0, main, b, 4))
        s.setSelection(
            CaretPosition(0, main, b, 1),
            CaretPosition(0, main, b, 4)
        )
        assertTrue(s.hasSelection())
        return s
    }

    @Test
    fun selectedTextBlocksMediaInsertAndKeepsSelection() {
        val s = selectedSession()
        val beforeArticle = s.article
        val beforeCaret = s.caret
        val beforeAnchor = s.selectionAnchor
        val m = BlockId("m")
        val ok = s.insertMedia(
            MediaBlock(m, MediaKind.IMAGE, "/tmp/a.png"),
            MediaPlacement(0, 100f, 0f, 80f, 60f),
            300f, 7f, 5f
        )
        assertFalse(ok)
        assertTrue(s.article === beforeArticle)
        assertFalse(s.article.blocks.containsKey(m))
        assertTrue(s.hasSelection())
        assertEquals(beforeCaret, s.caret)
        assertEquals(beforeAnchor, s.selectionAnchor)
        assertEquals(0, s.undoDepth)
    }

    @Test
    fun selectedTextBlocksAudioInlineInsertAndKeepsSelection() {
        val s = selectedSession()
        val beforeArticle = s.article
        val beforeCaret = s.caret
        val beforeAnchor = s.selectionAnchor
        val ok = s.insertInlineObject(
            kind = "audio",
            payload = mapOf("path" to "/tmp/a.audio", "title" to "语音"),
            width = 170f, ascent = -14f, descent = 4f, placeholder = '\uE004'
        )
        assertFalse(ok)
        assertTrue(s.article === beforeArticle)
        assertTrue(s.hasSelection())
        assertEquals(beforeCaret, s.caret)
        assertEquals(beforeAnchor, s.selectionAnchor)
        assertEquals(0, s.undoDepth)
    }

    @Test
    fun selectedTextStillAllowsFoldInsert() {
        val s = selectedSession()
        val ok = s.insertInlineObject(
            kind = "fold",
            payload = mapOf("title" to "标题", "hidden" to "bcd"),
            width = 80f, ascent = -12f, descent = 4f, placeholder = '\uE000'
        )
        assertTrue(ok)
        val b = BlockId("b0")
        val block = s.article.blocks[b] as TextBlock
        assertEquals("a\uE000ef", block.text)
        assertTrue(block.objects.any { it.kind == "fold" })
        assertTrue(s.article.validate().toString(), s.article.validate().isEmpty())
    }

    @Test
    fun foldSelectionWithTextSelectionStillWorks() {
        val s = selectedSession()
        val ok = s.foldSelection("标题", 80f, -12f, 4f)
        assertTrue(ok)
        assertTrue(s.article.blocks.values.filterIsInstance<TextBlock>().any { tb ->
            tb.objects.any { it.kind == "fold" }
        })
    }
}
