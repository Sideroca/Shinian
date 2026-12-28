package com.sideroca.shinian.core.data

import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.InlineObject
import com.sideroca.shinian.core.model.MediaBlock
import com.sideroca.shinian.core.model.MediaKind
import com.sideroca.shinian.core.model.MediaPlacement
import com.sideroca.shinian.core.model.MediaShape
import com.sideroca.shinian.core.model.StreamAnchor
import com.sideroca.shinian.core.model.StreamId
import com.sideroca.shinian.core.model.TextBlock
import com.sideroca.shinian.core.model.TextSpan
import com.sideroca.shinian.core.model.TextStream
import com.sideroca.shinian.core.model.TextStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ArticleCodecTest {
    @Test
    fun roundTripPreservesTextStylesObjectsStreamsAndMediaSpace() {
        val t1 = BlockId("t1"); val m1 = BlockId("m1"); val fold = BlockId("fold1")
        val article = Article(
            id = "note-1",
            title = "标题",
            blocks = mapOf(
                t1 to TextBlock(
                    id = t1,
                    text = "你好\uFFFC世界",
                    spans = listOf(TextSpan(0, 2, TextStyle(fontScale = 1.5f, bold = 1f, color = 0xFF112233.toInt()))),
                    objects = listOf(InlineObject(fold, 2, 3, 80f, -20f, 4f, "fold", mapOf("title" to "隐藏", "hidden" to "{}")))
                ),
                m1 to MediaBlock(m1, MediaKind.VIDEO, "/tmp/a.mp4", rotationOffsetDeg = 90)
            ),
            logicalOrder = listOf(t1, m1),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(12f, 3f), listOf(t1))),
            mediaPlacements = mapOf(m1 to MediaPlacement(0, 10f, 20f, 100f, 80f, MediaShape.ROUND, 12f, 5f))
        )
        val json = ArticleCodec.encode(article)
        val back = ArticleCodec.decode(json)
        assertNotNull(back)
        assertEquals(article, back)
        assertEquals(2, org.json.JSONObject(json).getInt("formatVersion"))
    }

    @Test
    fun malformedOrOldFormatReturnsNullInsteadOfCrashing() {
        assertNull(ArticleCodec.decode("not json"))
        assertNull(ArticleCodec.decode("{\"formatVersion\":1}"))
        assertNull(ArticleCodec.decode(""))
    }
}
