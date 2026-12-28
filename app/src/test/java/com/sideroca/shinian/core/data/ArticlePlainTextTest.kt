package com.sideroca.shinian.core.data

import com.sideroca.shinian.RichText
import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.InlineObject
import com.sideroca.shinian.core.model.MediaBlock
import com.sideroca.shinian.core.model.MediaKind
import com.sideroca.shinian.core.model.StreamAnchor
import com.sideroca.shinian.core.model.StreamId
import com.sideroca.shinian.core.model.TextBlock
import com.sideroca.shinian.core.model.TextStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ArticlePlainTextTest {
    @Test
    fun v2ArticleSummarizesWithFoldFormulaAndMediaAndRichTextPlainUnderstandsIt() {
        val t = BlockId("t"); val m = BlockId("m")
        val article = Article(
            id = "a",
            blocks = mapOf(
                t to TextBlock(
                    t, "前文\uE000\uE001",
                    objects = listOf(
                        InlineObject(BlockId("o1"), 2, 3, 50f, -12f, 3f, "fold", mapOf("hidden" to "{\"t\":\"隐藏内容\",\"s\":[]}")),
                        InlineObject(BlockId("o2"), 3, 4, 30f, -12f, 3f, "math", mapOf("latex" to "x^2", "display" to "0"))
                    )
                ),
                m to MediaBlock(m, MediaKind.VIDEO)
            ),
            logicalOrder = listOf(t, m),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(0f, 0f), listOf(t))),
            mediaPlacements = emptyMap()
        )
        val plain = ArticlePlainText.plain(article)
        assertEquals("前文隐藏内容 x^2 ［视频］", plain)
        val json = ArticleCodec.encode(article)
        assertTrue(RichText.plain(json).contains("隐藏内容"))
        assertTrue(RichText.plain(json).contains("［视频］"))
        assertEquals(plain, RichText.rawText(json))
    }
}
