package com.sideroca.shinian.core.data

import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.LayoutContourMode
import com.sideroca.shinian.core.model.MediaPlacement
import com.sideroca.shinian.core.model.MediaShape
import com.sideroca.shinian.core.model.StreamHome
import com.sideroca.shinian.core.model.StreamId
import com.sideroca.shinian.core.model.TextBlock
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 旧 v2 文章（无任何排版内核新字段）golden 兼容：
 * 文本/样式/对象/流/home/分页/媒体旧字段完整往返；
 * encode 不新增可选 key；新字段缺省为默认。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LegacyV2JsonBackCompatTest {
    private val oldJson = """{
      "formatVersion": 2,
      "id": "legacy-note",
      "title": "旧笔记",
      "order": ["t1", "m1", "t2", "pb1"],
      "blocks": [
        {"id":"t1","type":"text","text":"你好\uFFFC世界","spans":[
          {"start":0,"end":2,"style":{"fontScale":1.5,"bold":1.0,"color":-16744192}},
          {"start":3,"end":5,"style":{"italicSkew":0.28,"paragraphGapPx":6.0}}
        ],"objects":[
          {"id":"fold1","start":2,"end":3,"width":80.0,"ascent":-20.0,"descent":4.0,"kind":"fold","payload":{"title":"隐藏","hidden":"{}"}}
        ]},
        {"id":"m1","type":"media","kind":"VIDEO","source":"/tmp/old.mp4","rotationOffsetDeg":90,"baseRotationDeg":-1,"legacyMode":"","legacyLines":0.0},
        {"id":"t2","type":"text","text":"第二段\n带换行","spans":[],"objects":[]},
        {"id":"pb1","type":"pageBreak"}
      ],
      "streams": [
        {"id":"main","page":0,"anchorX":1.0,"anchorY":2.0,"homeX0":0.0,"homeX1":300.0,"homeY0":0.0,"homeY1":900.0,"blocks":["t1","t2"]},
        {"id":"page2","page":1,"anchorX":1.0,"anchorY":1.0,"blocks":[]}
      ],
      "media": [
        {"id":"m1","page":0,"x":10.0,"y":20.0,"width":100.0,"height":80.0,"shape":"ROUND","cornerRadius":12.0,"rotationDeg":5.0}
      ]
    }""".trimIndent()

    @Test
    fun oldV2JsonDecodesAllFieldsWithDefaultLayoutContour() {
        val article = ArticleCodec.decode(oldJson)
        assertNotNull(article)
        assertEquals("legacy-note", article!!.id)
        assertEquals("旧笔记", article.title)
        assertEquals(listOf("t1", "m1", "t2", "pb1"), article.logicalOrder.map { it.value })
        val t1 = article.blocks[BlockId("t1")] as TextBlock
        assertEquals("你好\uFFFC世界", t1.text)
        assertEquals(2, t1.spans.size)
        assertEquals(1.5f, t1.spans[0].style.fontScale, 0f)
        assertEquals(1f, t1.spans[0].style.bold, 0f)
        assertEquals(1, t1.objects.size)
        assertEquals("{}", t1.objects[0].payload["hidden"])
        assertEquals(2, article.streams.size)
        assertEquals(StreamId("main"), article.streams[0].id)
        assertEquals(StreamId("page2"), article.streams[1].id)
        assertEquals(StreamHome(0f, 300f, 0f, 900f), article.streams[0].home)
        assertNull(article.streams[1].home)
        val pl = article.mediaPlacements[BlockId("m1")]!!
        assertEquals(MediaShape.ROUND, pl.shape)
        assertEquals(12f, pl.cornerRadius, 0f)
        assertEquals(5f, pl.rotationDeg, 0f)
        assertEquals(LayoutContourMode.OCCUPANCY_RECT, pl.layoutContour)
        assertNull(pl.placeholderWidth)
        assertNull(pl.placeholderHeight)
        assertEquals(1f, pl.placeholderScale, 0f)
        assertFalse(pl.placeholderFixed)
        assertEquals("", pl.customShapePath)
        assertEquals("", pl.customPolygonPoints)
    }

    @Test
    fun oldV2JsonEncodeDoesNotAddNewOptionalKeysAndRoundTrips() {
        val article = ArticleCodec.decode(oldJson)!!
        val encoded = ArticleCodec.encode(article)
        val root = JSONObject(encoded)
        val media = root.getJSONArray("media").getJSONObject(0)
        for (key in listOf(
            "layoutContour", "placeholderWidth", "placeholderHeight", "placeholderScale",
            "placeholderFixed", "shapeAspectRatio", "customShapePath", "customPolygonPoints"
        )) {
            assertFalse("旧格式 encode 不应新增 $key", media.has(key))
        }
        // 重新解码与外层语义完全一致（包括文本/样式/对象/流/home/媒体）
        val again = ArticleCodec.decode(encoded)
        assertNotNull(again)
        assertEquals(article, again)
        // 文本/样式逐项保持
        val t1 = again!!.blocks[BlockId("t1")] as TextBlock
        assertEquals("你好\uFFFC世界", t1.text)
        assertEquals(1, t1.objects.size)
        assertEquals("隐藏", t1.objects[0].payload["title"])
        assertEquals(article.logicalOrder, again.logicalOrder)
        assertEquals(article.streams, again.streams)
    }
}
