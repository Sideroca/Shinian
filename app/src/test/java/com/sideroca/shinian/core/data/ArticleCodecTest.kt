package com.sideroca.shinian.core.data

import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.InlineObject
import com.sideroca.shinian.core.model.MediaBlock
import com.sideroca.shinian.core.model.MediaCropRect
import com.sideroca.shinian.core.model.MediaFootprint
import com.sideroca.shinian.core.model.MediaPoint
import com.sideroca.shinian.core.model.MediaRing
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
import org.junit.Assert.assertTrue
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

    @Test
    fun oldV2JsonWithoutNewFieldsDecodesWithDefaultsAndEncodesOldKeys() {
        val json = """{"formatVersion":2,"id":"n","title":"","order":["m1"],"blocks":[{"id":"m1","type":"media","kind":"IMAGE","source":"/a.png","rotationOffsetDeg":0,"baseRotationDeg":-1,"legacyMode":"","legacyLines":0.0}],"streams":[],"media":[{"id":"m1","page":0,"x":10.0,"y":20.0,"width":100.0,"height":80.0,"shape":"ROUND","cornerRadius":12.0,"rotationDeg":5.0}]}"""
        val article = ArticleCodec.decode(json)
        assertNotNull(article)
        val pl = article!!.mediaPlacements[BlockId("m1")]!!
        assertEquals(100f, pl.width, 0f)
        assertEquals(80f, pl.height, 0f)
        assertEquals(MediaShape.ROUND, pl.shape)
        assertEquals(12f, pl.cornerRadius, 0f)
        assertEquals(5f, pl.rotationDeg, 0f)
        assertNull(pl.placeholderWidth)
        assertNull(pl.placeholderHeight)
        assertEquals(1f, pl.placeholderScale, 0f)
        assertEquals(false, pl.placeholderFixed)
        assertEquals(100f, pl.occupancyWidth, 0f)
        assertEquals(80f, pl.occupancyHeight, 0f)
        assertEquals(0f, pl.shapeAspectRatio, 0f)
        assertEquals("", pl.customShapePath)
        assertEquals("", pl.customPolygonPoints)

        // 旧数据没写新字段：encoding 不新增可选 key，保持旧格式兼容
        val mediaObj = org.json.JSONObject(ArticleCodec.encode(article)).getJSONArray("media").getJSONObject(0)
        assertEquals(false, mediaObj.has("placeholderWidth"))
        assertEquals(false, mediaObj.has("placeholderHeight"))
        assertEquals(false, mediaObj.has("placeholderScale"))
        assertEquals(false, mediaObj.has("placeholderFixed"))
        assertEquals(false, mediaObj.has("shapeAspectRatio"))
        assertEquals(false, mediaObj.has("customShapePath"))
        assertEquals(false, mediaObj.has("customPolygonPoints"))
    }

    @Test
    fun explicitFootprintRoundTripsAndWinsOverLegacyShapeOnRead() {
        val m1 = BlockId("m1")
        val ring = MediaRing(listOf(
            MediaPoint(0f, 0f), MediaPoint(0.35f, 0f), MediaPoint(0.35f, 0.65f),
            MediaPoint(0.65f, 0.65f), MediaPoint(0.65f, 0f), MediaPoint(1f, 0f),
            MediaPoint(1f, 1f), MediaPoint(0f, 1f)
        ))
        val fp = MediaFootprint(listOf(ring), MediaCropRect(0.1f, 0.2f, 0.9f, 0.8f))
        val article = Article(
            id = "fp", title = "",
            blocks = mapOf(m1 to MediaBlock(m1, MediaKind.IMAGE, "/tmp/a.png")),
            logicalOrder = listOf(m1), streams = emptyList(),
            mediaPlacements = mapOf(m1 to MediaPlacement(
                0, 10f, 20f, 100f, 100f,
                shape = MediaShape.RECT,
                customPolygonPoints = "0,0;1,0;1,1;0,1",
                footprint = fp
            ))
        )
        val back = ArticleCodec.decode(ArticleCodec.encode(article))
        assertNotNull(back)
        val pl = back!!.mediaPlacements[m1]!!
        assertNotNull(pl.footprint)
        assertEquals(0.1f, pl.footprint!!.crop.left, 0.001f)
        assertEquals(8, pl.footprint!!.rings[0].points.size)
        assertEquals("旧字段保留作降级", MediaShape.RECT, pl.shape)
        // 读时 footprint 优先：U 凹口中心不是媒体
        assertTrue(!com.sideroca.shinian.core.model.MediaGeometry.footprintContains(pl, 60f, 50f))
    }

    @Test
    fun newPlaceholderAndShapeFieldsRoundTrip() {
        val m1 = BlockId("m1")
        val pl = MediaPlacement(
            pageIndex = 0,
            x = 5f, y = 6f,
            width = 120f, height = 80f,
            shape = MediaShape.CAPSULE,
            cornerRadius = 9f,
            rotationDeg = 30f,
            placeholderWidth = 140f,
            placeholderHeight = 90f,
            placeholderScale = 1.25f,
            placeholderFixed = true,
            shapeAspectRatio = 1.5f,
            customShapePath = "M0,0 L10,0 L10,10 Z",
            customPolygonPoints = "0,0;1,0;1,1",
            anchorBlockId = BlockId("t1"),
            anchorOffset = 4
        )
        val article = Article(
            id = "note-new",
            title = "",
            blocks = mapOf(m1 to MediaBlock(m1, MediaKind.IMAGE, "/tmp/x.png")),
            logicalOrder = listOf(m1),
            streams = emptyList(),
            mediaPlacements = mapOf(m1 to pl)
        )
        val back = ArticleCodec.decode(ArticleCodec.encode(article))
        assertNotNull(back)
        assertEquals(article, back)
        val decoded = back!!.mediaPlacements[m1]!!
        assertEquals(MediaShape.CAPSULE, decoded.shape)
        assertEquals(140f, decoded.occupancyWidth, 0f)
        assertEquals(90f, decoded.occupancyHeight, 0f)
        assertEquals(true, decoded.placeholderFixed)
        assertEquals(1.5f, decoded.shapeAspectRatio, 0f)
        assertEquals("M0,0 L10,0 L10,10 Z", decoded.customShapePath)
        assertEquals("0,0;1,0;1,1", decoded.customPolygonPoints)
        assertEquals(BlockId("t1"), decoded.anchorBlockId)
        assertEquals(4, decoded.anchorOffset)
    }
}
