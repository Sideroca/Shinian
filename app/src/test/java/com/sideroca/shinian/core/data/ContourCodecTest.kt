package com.sideroca.shinian.core.data

import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.LayoutContourMode
import com.sideroca.shinian.core.model.MediaBlock
import com.sideroca.shinian.core.model.MediaKind
import com.sideroca.shinian.core.model.MediaPlacement
import com.sideroca.shinian.core.model.MediaShape
import com.sideroca.shinian.core.model.StreamAnchor
import com.sideroca.shinian.core.model.StreamId
import com.sideroca.shinian.core.model.TextBlock
import com.sideroca.shinian.core.model.TextStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ContourCodecTest {
    @Test
    fun layoutContourFieldRoundTripsAndOldJsonDefaultsToRect() {
        val b = BlockId("b"); val mb = BlockId("m")
        val article = Article(
            id = "a",
            blocks = mapOf(b to TextBlock(b, "hi"), mb to MediaBlock(mb, MediaKind.IMAGE)),
            logicalOrder = listOf(b, mb),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(0f, 0f), listOf(b))),
            mediaPlacements = mapOf(
                mb to MediaPlacement(
                    0, 20f, 20f, 60f, 40f,
                    shape = MediaShape.CUSTOM, customPolygonPoints = "0,0;1,0;0.5,1",
                    layoutContour = LayoutContourMode.OCCUPANCY_SHAPE
                )
            )
        )
        val json = ArticleCodec.encode(article)
        assertTrue(json.contains("layoutContour"))
        val decoded = ArticleCodec.decode(json)!!
        assertEquals(LayoutContourMode.OCCUPANCY_SHAPE, decoded.mediaPlacements[mb]!!.layoutContour)
        assertEquals("0,0;1,0;0.5,1", decoded.mediaPlacements[mb]!!.customPolygonPoints)

        val oldPlacement = article.mediaPlacements[mb]!!.copy(layoutContour = LayoutContourMode.OCCUPANCY_RECT)
        val oldArticle = article.copy(mediaPlacements = mapOf(mb to oldPlacement))
        val oldJson = ArticleCodec.encode(oldArticle)
        assertFalse(oldJson.contains("layoutContour"))
        val oldDecoded = ArticleCodec.decode(oldJson)!!
        assertEquals(LayoutContourMode.OCCUPANCY_RECT, oldDecoded.mediaPlacements[mb]!!.layoutContour)
    }
}
