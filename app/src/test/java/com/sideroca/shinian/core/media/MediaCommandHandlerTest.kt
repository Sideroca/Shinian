package com.sideroca.shinian.core.media

import com.sideroca.shinian.core.edit.EditorSession
import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.MediaBlock
import com.sideroca.shinian.core.model.MediaKind
import com.sideroca.shinian.core.model.MediaPlacement
import com.sideroca.shinian.core.model.StreamAnchor
import com.sideroca.shinian.core.model.StreamId
import com.sideroca.shinian.core.model.TextBlock
import com.sideroca.shinian.core.model.TextStream
import org.json.JSONArray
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

/** P2 media.set_clip_shape / media.draw_clip_shape / media.get_clip_shape 纯 core 语义层。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MediaCommandHandlerTest {
    private val mediaId = BlockId("m1")
    private val mediaPlacement = MediaPlacement(
        pageIndex = 0, x = 10f, y = 20f, width = 200f, height = 100f
    )

    private fun session(): EditorSession {
        val block = TextBlock(BlockId("t"), "hello")
        val article = Article(
            id = "a",
            blocks = mapOf(
                BlockId("t") to block,
                mediaId to MediaBlock(mediaId, MediaKind.IMAGE, "/tmp/x.png")
            ),
            logicalOrder = listOf(BlockId("t"), mediaId),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(0f, 0f), listOf(BlockId("t")))),
            mediaPlacements = mapOf(mediaId to mediaPlacement)
        )
        return EditorSession(article)
    }

    @Test
    fun setClipShapePresetUpdatesFootprintOnlyAndUndoRestores() {
        val s = session()
        val res = MediaCommandHandler.execute(
            s, "media.set_clip_shape",
            JSONObject().put("mediaId", mediaId.value).put("preset", "TRIANGLE")
        )
        assertTrue(res.optBoolean("ok"))
        assertTrue(res.optBoolean("changed"))
        val pl = s.article.mediaPlacements[mediaId]!!
        assertNotNull(pl.footprint)
        // 只改表现形状，不改位置/面积/旋转
        assertEquals(mediaPlacement.x, pl.x, 0.001f)
        assertEquals(mediaPlacement.y, pl.y, 0.001f)
        assertEquals(mediaPlacement.width, pl.width, 0.001f)
        assertEquals(mediaPlacement.height, pl.height, 0.001f)
        assertEquals(1, s.undoDepth)
        assertTrue(s.undo())
        assertNull(s.article.mediaPlacements[mediaId]!!.footprint)
    }

    @Test
    fun drawClipShapePageStrokeIsClippedAndNormalized() {
        val s = session()
        val outer = JSONArray()
            .put(JSONArray().put(0.0).put(0.0))
            .put(JSONArray().put(250.0).put(0.0))
            .put(JSONArray().put(110.0).put(200.0))
        val res = MediaCommandHandler.execute(
            s, "media.draw_clip_shape",
            JSONObject().put("mediaId", mediaId.value).put("outer", outer)
        )
        assertTrue(res.optBoolean("ok"))
        val pl = s.article.mediaPlacements[mediaId]!!
        val fp = pl.footprint
        assertNotNull(fp)
        val ring = fp!!.rings.first().points
        assertTrue("画到占位框外应被裁回", ring.all { it.x in 0f..1f && it.y in 0f..1f })
        assertTrue(ring.size >= 3)
    }

    @Test
    fun normalizedShapeWithHoleAndClearAndReadOnlyQuery() {
        val s = session()
        val outer = JSONArray()
            .put(JSONArray().put(0.0).put(0.0))
            .put(JSONArray().put(1.0).put(0.0))
            .put(JSONArray().put(1.0).put(1.0))
            .put(JSONArray().put(0.0).put(1.0))
        val hole = JSONArray()
            .put(JSONArray().put(0.3).put(0.3))
            .put(JSONArray().put(0.7).put(0.3))
            .put(JSONArray().put(0.7).put(0.7))
            .put(JSONArray().put(0.3).put(0.7))
        val res = MediaCommandHandler.execute(
            s, "media.set_clip_shape",
            JSONObject().put("mediaId", mediaId.value)
                .put("space", "normalized")
                .put("outer", outer)
                .put("holes", JSONArray().put(hole))
        )
        assertTrue(res.optBoolean("ok"))
        val pl = s.article.mediaPlacements[mediaId]!!
        assertEquals(2, pl.footprint!!.rings.size)

        val info = MediaCommandHandler.execute(
            s, "media.get_clip_shape", JSONObject().put("id", mediaId.value)
        )
        assertTrue(info.optBoolean("ok"))
        assertTrue(info.optBoolean("hasExplicitFootprint"))
        assertEquals(2, info.optInt("ringCount"))

        val cleared = MediaCommandHandler.execute(
            s, "media.set_clip_shape",
            JSONObject().put("mediaId", mediaId.value).put("clear", true)
        )
        assertTrue(cleared.optBoolean("ok"))
        assertTrue(cleared.optBoolean("changed"))
        assertNull(s.article.mediaPlacements[mediaId]!!.footprint)
    }

    @Test
    fun invalidInputsAndStaleRevisionAreRejected() {
        val s = session()
        val missing = MediaCommandHandler.execute(
            s, "media.set_clip_shape", JSONObject().put("mediaId", "nope").put("preset", "CIRCLE")
        )
        assertFalse(missing.optBoolean("ok"))
        assertEquals("media_not_found", missing.optString("error"))

        val badPoints = MediaCommandHandler.execute(
            s, "media.draw_clip_shape",
            JSONObject().put("mediaId", mediaId.value)
                .put("outer", JSONArray().put(JSONArray().put(0.0).put(0.0)).put(JSONArray().put(1.0).put(1.0)))
        )
        assertFalse(badPoints.optBoolean("ok"))
        assertEquals("invalid_points", badPoints.optString("error"))

        val rev = s.revision()
        val stale = MediaCommandHandler.execute(
            s, "media.set_clip_shape",
            JSONObject().put("mediaId", mediaId.value).put("preset", "CIRCLE").put("expectedRevision", rev - 1)
        )
        assertFalse(stale.optBoolean("ok"))
        assertEquals("stale_revision", stale.optString("error"))
        assertEquals(0, s.undoDepth)

        val ok = MediaCommandHandler.execute(
            s, "media.set_clip_shape",
            JSONObject().put("mediaId", mediaId.value).put("preset", "CIRCLE").put("expectedRevision", rev)
        )
        assertTrue(ok.optBoolean("ok"))
        assertEquals(1, s.undoDepth)
    }
}
