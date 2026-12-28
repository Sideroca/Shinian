package com.sideroca.shinian.core.edit

import com.sideroca.shinian.core.layout.CaretAffinity
import com.sideroca.shinian.core.layout.CaretPosition
import com.sideroca.shinian.core.layout.PageHit
import com.sideroca.shinian.core.layout.StreamLayoutConfig
import com.sideroca.shinian.core.layout.TextMeasurer
import com.sideroca.shinian.core.layout.TextMetrics
import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.MediaBlock
import com.sideroca.shinian.core.model.MediaKind
import com.sideroca.shinian.core.model.MediaPlacement
import com.sideroca.shinian.core.model.StreamAnchor
import com.sideroca.shinian.core.model.StreamId
import com.sideroca.shinian.core.model.TextBlock
import com.sideroca.shinian.core.model.TextSpan
import com.sideroca.shinian.core.model.TextStream
import com.sideroca.shinian.core.model.TextStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MigrationGapsTest {
    private class M : TextMeasurer {
        override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
        override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) = TextMetrics(10f, -10f, 3f)
    }

    @Test
    fun foldAndExpandRestoresRichSpans() {
        val t = BlockId("t")
        val main = StreamId("main")
        val article = Article(
            id = "a",
            blocks = mapOf(t to TextBlock(t, "abcdef", spans = listOf(
                TextSpan(1, 4, TextStyle(bold = 0.67f, color = 0xFFAA0000.toInt()))
            ))),
            logicalOrder = listOf(t),
            streams = listOf(TextStream(main, 0, StreamAnchor(1f, 1f), listOf(t))),
            mediaPlacements = emptyMap()
        )
        val s = EditorSession(article)
        s.setSelection(
            CaretPosition(0, main, t, 1, CaretAffinity.UPSTREAM),
            CaretPosition(0, main, t, 4, CaretAffinity.DOWNSTREAM)
        )
        assertTrue(s.foldSelection("fold", 80f, -16f, 5f))
        val block1 = s.article.blocks[t] as TextBlock
        val fold = block1.objects.single { it.kind == "fold" }
        assertFalse(fold.payload["hiddenArticle"].isNullOrBlank())
        assertTrue(s.expandFold(t, fold.id))
        val block2 = s.article.blocks[t] as TextBlock
        assertEquals("abcdef", block2.text)
        assertTrue(block2.objects.isEmpty())
        val sp = block2.spans.firstOrNull { it.start == 1 && it.end == 4 }
        assertTrue(sp != null && sp.style.bold == 0.67f && sp.style.color == 0xFFAA0000.toInt())
    }

    @Test
    fun backspaceInBlankRightRegionDeletesAdjacentMedia() {
        val t = BlockId("t")
        val m = BlockId("m")
        val main = StreamId("main")
        val article = Article(
            id = "a",
            blocks = mapOf(
                t to TextBlock(t, "hi"),
                m to MediaBlock(m, MediaKind.IMAGE, "/tmp/x.png")
            ),
            logicalOrder = listOf(t, m),
            streams = listOf(TextStream(main, 0, StreamAnchor(1f, 1f), listOf(t))),
            mediaPlacements = mapOf(m to MediaPlacement(0, 100f, 0f, 100f, 80f))
        )
        val s = EditorSession(article)
        val cfg = StreamLayoutConfig(300f, 10f, textMediaGapPx = 5f, minTextWidth = 7f, mediaVerticalPad = 0f)
        val page = s.layout(cfg, M())
        val rightEmpty = page.streams.firstOrNull { it.region.x0 >= 200f } ?: error("no right synthetic stream")
        val caret = rightEmpty.region
        val hit = s.placeCaretAt(page, caret.x0 + 20f, caret.y0 + 30f)
        assertTrue(hit is PageHit.Caret && hit.position.blockId == null)
        assertTrue(s.deleteBackward())
        assertFalse(s.article.mediaPlacements.containsKey(m))
        assertFalse(s.article.blocks.containsKey(m))
    }
}
