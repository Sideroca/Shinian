package com.sideroca.shinian.core.flow

import com.sideroca.shinian.core.edit.EditorSession
import com.sideroca.shinian.core.layout.StreamLayoutConfig
import com.sideroca.shinian.core.layout.TextMeasurer
import com.sideroca.shinian.core.layout.TextMetrics
import com.sideroca.shinian.core.model.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FlowCommandHandlerTest {
    private val meas = object : TextMeasurer {
        override fun base(fontSizePx: Float) = TextMetrics(0f, -10f, 3f)
        override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) = TextMetrics(10f, -10f, 3f)
    }
    private val cfg = StreamLayoutConfig(80f, 10f, 1f, 0f, simpleFlow = true)

    @Test fun createRegionAnchorsAssignBlockSetCaretAndDeleteViaCommands() {
        val b = BlockId("b")
        val s = EditorSession(Article("a", blocks = mapOf(b to TextBlock(b, "abcdef")), logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("s"), 0, StreamAnchor(1f, 1f), listOf(b))),
            mediaPlacements = emptyMap()))
        s.layout(cfg, meas)
        val points = JSONArray()
            .put(JSONObject().put("x", 0).put("y", 0))
            .put(JSONObject().put("x", 80).put("y", 0))
            .put(JSONObject().put("x", 80).put("y", 40))
            .put(JSONObject().put("x", 0).put("y", 40))
        val created = FlowCommandHandler.execute(s, "flow.create_region",
            JSONObject().put("id", "r1").put("order", 1).put("points", points))
        assertTrue(created.toString(), created.optBoolean("ok"))
        val anchor = FlowCommandHandler.execute(s, "flow.create_anchor",
            JSONObject().put("regionId", "r1").put("rowIndex", 0).put("x", 0).put("order", 1))
        assertTrue(anchor.toString(), anchor.optBoolean("ok"))
        val assigned = FlowCommandHandler.execute(s, "flow.assign_block",
            JSONObject().put("blockId", "b").put("regionId", "r1"))
        assertTrue(assigned.toString(), assigned.optBoolean("ok"))
        s.layout(cfg, meas)
        val caret = FlowCommandHandler.execute(s, "flow.set_caret",
            JSONObject().put("blockId", "b").put("offset", 2))
        assertTrue(caret.toString(), caret.optBoolean("ok"))
        val state = FlowCommandHandler.execute(s, "flow.state", JSONObject())
        assertTrue(state.optBoolean("ok"))
        assertEquals(1, state.getJSONArray("regions").length())
        assertEquals("r1", state.getJSONArray("blockRegions").getJSONObject(0).getString("region"))
        val layout = FlowCommandHandler.execute(s, "flow.layout", JSONObject())
        assertTrue(layout.toString(), layout.optBoolean("ok"))
        assertTrue(layout.getJSONArray("lines").length() > 0)
        val deleted = FlowCommandHandler.execute(s, "flow.delete_region", JSONObject().put("id", "r1"))
        assertTrue(deleted.toString(), deleted.optBoolean("ok"))
        assertTrue(s.article.flowRegions.isEmpty())
        assertTrue(s.article.flowBlockRegions.isEmpty())
    }

    private fun rectPoints(l: Float, t: Float, r: Float, b: Float): JSONArray =
        JSONArray()
            .put(JSONObject().put("x", l).put("y", t))
            .put(JSONObject().put("x", r).put("y", t))
            .put(JSONObject().put("x", r).put("y", b))
            .put(JSONObject().put("x", l).put("y", b))

    @Test fun largeFontAnchorRowIndexUsesRegionGridNotBaseLineHeight() {
        val bigMeas = object : TextMeasurer {
            override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, 0f)
            override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) =
                TextMetrics(10f, -fontSizePx, 0f)
        }
        val b = BlockId("b")
        val block = TextBlock(b, "abcdef", spans = listOf(TextSpan(0, 6, TextStyle(fontScale = 3f))))
        val s = EditorSession(Article(
            "a", blocks = mapOf(b to block), logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("s"), 0, StreamAnchor(1f, 1f), listOf(b))),
            mediaPlacements = emptyMap()
        ))
        s.layout(cfg, bigMeas)
        val created = FlowCommandHandler.execute(s, "flow.create_region",
            JSONObject().put("id", "r1").put("order", 1).put("referenceWidth", 80)
                .put("points", rectPoints(0f, 0f, 80f, 90f)))
        assertTrue(created.toString(), created.optBoolean("ok"))
        // 新语义：画区不追溯吞并已有文字，需显式把块分配给区域后才进入 flow 网格
        val assigned = FlowCommandHandler.execute(s, "flow.assign_block",
            JSONObject().put("blockId", "b").put("regionId", "r1"))
        assertTrue(assigned.toString(), assigned.optBoolean("ok"))
        s.layout(cfg, bigMeas)
        assertEquals(10f, s.currentRenderedPage()!!.baseLineHeight, 0.1f)
        val anchor = FlowCommandHandler.execute(s, "flow.create_anchor",
            JSONObject().put("regionId", "r1").put("rowIndex", 1).put("x", 0).put("order", 1)
                .put("expectedRevision", s.revision()))
        assertTrue(anchor.toString(), anchor.optBoolean("ok"))
        assertEquals(30f, anchor.getJSONObject("anchor").getDouble("y").toFloat(), 0.1f)
        val state = FlowCommandHandler.execute(s, "flow.state", JSONObject())
        assertEquals(0, state.getJSONArray("anchorErrors").length())
    }

    @Test fun expectedRevisionRejectsStaleWriteWithoutMutation() {
        val b = BlockId("b")
        val s = EditorSession(Article(
            "a", blocks = mapOf(b to TextBlock(b, "abcdef")), logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("s"), 0, StreamAnchor(1f, 1f), listOf(b))),
            mediaPlacements = emptyMap()
        ))
        s.layout(cfg, meas)
        val created = FlowCommandHandler.execute(s, "flow.create_region",
            JSONObject().put("id", "r1").put("order", 1).put("referenceWidth", 80)
                .put("points", rectPoints(0f, 0f, 80f, 60f)))
        assertTrue(created.toString(), created.optBoolean("ok"))
        val rev = created.getLong("revision")
        assertTrue(rev > 0)
        val stale = FlowCommandHandler.execute(s, "flow.create_region",
            JSONObject().put("id", "r2").put("order", 2).put("points", rectPoints(0f, 0f, 80f, 60f))
                .put("expectedRevision", rev - 1))
        assertFalse(stale.optBoolean("ok"))
        assertEquals("stale_revision", stale.optString("error"))
        assertEquals(rev, stale.getLong("revision"))
        assertEquals(1, s.article.flowRegions.size)
        val staleAssign = FlowCommandHandler.execute(s, "flow.assign_block",
            JSONObject().put("blockId", "b").put("regionId", "r1").put("expectedRevision", 0))
        assertFalse(staleAssign.optBoolean("ok"))
        assertEquals("stale_revision", staleAssign.optString("error"))
        assertTrue(s.article.flowBlockRegions.isEmpty())
        val update = FlowCommandHandler.execute(s, "flow.update_region",
            JSONObject().put("id", "r1").put("order", 5).put("expectedRevision", rev))
        assertTrue(update.toString(), update.optBoolean("ok"))
        assertTrue(update.getLong("revision") > rev)
        s.layout(cfg, meas)
        val layout = FlowCommandHandler.execute(s, "flow.layout", JSONObject())
        assertTrue(layout.toString(), layout.optBoolean("ok"))
        assertEquals(update.getLong("revision"), layout.getLong("revision"))
    }

    @Test fun setOrderMultiRegionIsSingleUndoAndFailsAtomically() {
        val s = EditorSession(Article("a", blocks = emptyMap(), logicalOrder = emptyList(),
            streams = emptyList(), mediaPlacements = emptyMap()))
        for (id in listOf("r1", "r2", "r3")) {
            val created = FlowCommandHandler.execute(s, "flow.create_region",
                JSONObject().put("id", id).put("points", rectPoints(0f, 0f, 80f, 40f)))
            assertTrue(created.toString(), created.optBoolean("ok"))
        }
        val original = s.article.flowRegions.associate { it.id to it.order }
        val undoBefore = s.undoDepth
        val updates = JSONArray()
            .put(JSONObject().put("id", "r1").put("order", 8))
            .put(JSONObject().put("id", "r2").put("order", 7))
        val ok = FlowCommandHandler.execute(s, "flow.set_order", JSONObject().put("updates", updates))
        assertTrue(ok.toString(), ok.optBoolean("ok"))
        assertEquals(1, s.undoDepth - undoBefore)
        assertEquals(8, s.article.flowRegions.first { it.id == "r1" }.order)
        assertEquals(7, s.article.flowRegions.first { it.id == "r2" }.order)
        assertTrue(s.undo())
        assertEquals(original, s.article.flowRegions.associate { it.id to it.order })

        val snapshot = s.article
        val undoBeforeFail = s.undoDepth
        val fail = FlowCommandHandler.execute(s, "flow.set_order", JSONObject().put("updates",
            JSONArray()
                .put(JSONObject().put("id", "r1").put("order", 9))
                .put(JSONObject().put("id", "ghost").put("order", 1))
        ))
        assertFalse(fail.optBoolean("ok"))
        assertTrue(fail.optString("error").contains("region_not_found"))
        assertTrue(fail.has("errors"))
        assertEquals(snapshot, s.article)
        assertEquals(undoBeforeFail, s.undoDepth)
    }

    @Test fun createRegionWithInvalidLayoutAnchorRejected() {
        val s = EditorSession(Article("a", blocks = emptyMap(), logicalOrder = emptyList(),
            streams = emptyList(), mediaPlacements = emptyMap()))
        val anchors = JSONArray().put(JSONObject().put("id", "a").put("x", 0).put("y", 10).put("order", 1))
        val rejected = FlowCommandHandler.execute(s, "flow.create_region",
            JSONObject().put("id", "r1").put("order", 1).put("referenceWidth", 80)
                .put("points", rectPoints(0f, 0f, 80f, 60f)).put("anchors", anchors))
        assertFalse(rejected.optBoolean("ok"))
        assertEquals("invalid_anchor_layout", rejected.optString("error"))
        assertTrue(rejected.getJSONArray("errors").length() > 0)
        assertTrue(s.article.flowRegions.isEmpty())
        assertEquals(0, s.undoDepth)
        val validAnchors = JSONArray().put(JSONObject().put("id", "a").put("x", 0).put("y", 13).put("order", 1))
        val ok = FlowCommandHandler.execute(s, "flow.create_region",
            JSONObject().put("id", "r1").put("order", 1).put("referenceWidth", 80)
                .put("points", rectPoints(0f, 0f, 80f, 60f)).put("anchors", validAnchors))
        assertTrue(ok.toString(), ok.optBoolean("ok"))
        assertEquals(1, s.article.flowRegions.first().anchors.size)
    }

    @Test fun updateRegionShapeStrictRejectsThenDropPolicyClearsAnchors() {
        val b = BlockId("b")
        val s = EditorSession(Article(
            "a", blocks = mapOf(b to TextBlock(b, "abcdef")), logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("s"), 0, StreamAnchor(1f, 1f), listOf(b))),
            mediaPlacements = emptyMap()
        ))
        s.layout(cfg, meas)
        val created = FlowCommandHandler.execute(s, "flow.create_region",
            JSONObject().put("id", "r1").put("order", 1).put("referenceWidth", 80)
                .put("points", rectPoints(0f, 0f, 80f, 60f)))
        assertTrue(created.toString(), created.optBoolean("ok"))
        s.layout(cfg, meas)
        val anchor = FlowCommandHandler.execute(s, "flow.create_anchor",
            JSONObject().put("regionId", "r1").put("rowIndex", 1).put("x", 0).put("order", 1))
        assertTrue(anchor.toString(), anchor.optBoolean("ok"))

        val snapshot = s.article
        val undoBefore = s.undoDepth
        val revBefore = s.revision()
        val rejected = FlowCommandHandler.execute(s, "flow.update_region",
            JSONObject().put("id", "r1").put("points", rectPoints(0f, 0f, 80f, 20f)))
        assertFalse(rejected.optBoolean("ok"))
        assertEquals("anchors_invalid_after_shape_change", rejected.optString("error"))
        assertTrue(rejected.getJSONArray("errors").length() > 0)
        assertEquals(snapshot, s.article)
        assertEquals(undoBefore, s.undoDepth)
        assertEquals(revBefore, s.revision())

        val dropped = FlowCommandHandler.execute(s, "flow.update_region",
            JSONObject().put("id", "r1").put("points", rectPoints(0f, 0f, 80f, 20f))
                .put("dropInvalidAnchors", true))
        assertTrue(dropped.toString(), dropped.optBoolean("ok"))
        assertTrue(s.article.flowRegions.first().anchors.isEmpty())
        assertEquals(1, dropped.getJSONArray("droppedAnchors").length())
        assertEquals("a_r1_1", dropped.getJSONArray("droppedAnchors").getString(0))
        assertTrue(dropped.getLong("revision") > revBefore)

        // 显式传非法新锚点仍拒绝，不修改
        val beforeBad = s.article
        val bad = FlowCommandHandler.execute(s, "flow.update_region",
            JSONObject().put("id", "r1")
                .put("anchors", JSONArray().put(JSONObject().put("id", "a2").put("x", 0).put("y", 10).put("order", 1))))
        assertFalse(bad.optBoolean("ok"))
        assertEquals("invalid_anchor_layout", bad.optString("error"))
        assertEquals(beforeBad, s.article)

        // 显式合法新锚点替换成功
        val replaced = FlowCommandHandler.execute(s, "flow.update_region",
            JSONObject().put("id", "r1").put("points", rectPoints(0f, 0f, 80f, 40f))
                .put("anchors", JSONArray().put(JSONObject().put("id", "a3").put("x", 0).put("y", 13).put("order", 1))))
        assertTrue(replaced.toString(), replaced.optBoolean("ok"))
        assertEquals(listOf("a3"), s.article.flowRegions.first().anchors.map { it.id })
    }

    @Test fun createRegionWithVerticalFlowFrameAndRowAnchorUsesFrameGrid() {
        val s = EditorSession(Article("a", blocks = emptyMap(), logicalOrder = emptyList(),
            streams = emptyList(), mediaPlacements = emptyMap()))
        val cfg40 = StreamLayoutConfig(40f, 10f, 1f, 0f, simpleFlow = true)
        s.layout(cfg40, meas)
        val frame = JSONObject().put("preset", "VERTICAL_LTR")
        val created = FlowCommandHandler.execute(s, "flow.create_region",
            JSONObject().put("id", "r1").put("order", 1).put("referenceWidth", 40)
                .put("points", rectPoints(0f, 0f, 40f, 60f))
                .put("flowFrame", frame))
        assertTrue(created.toString(), created.optBoolean("ok"))
        assertEquals("VERTICAL_LTR",
            created.getJSONObject("region").getJSONObject("flowFrame").getString("preset"))
        s.layout(cfg40, meas)
        val anchor = FlowCommandHandler.execute(s, "flow.create_anchor",
            JSONObject().put("regionId", "r1").put("rowIndex", 1).put("order", 1))
        assertTrue(anchor.toString(), anchor.optBoolean("ok"))
        // 竖排左起：列 v=13 → 页面 x=13，主坐标 u=0 → 页面 y=0
        assertEquals(13f, anchor.getJSONObject("anchor").getDouble("x").toFloat(), 0.1f)
        assertEquals(0f, anchor.getJSONObject("anchor").getDouble("y").toFloat(), 0.1f)
        s.layout(cfg40, meas)
        val state = FlowCommandHandler.execute(s, "flow.state", JSONObject())
        assertEquals(0, state.getJSONArray("anchorErrors").length())
    }

    @Test fun updateRegionStartEndValidatedAndDropPolicyClearsExplicitly() {
        val s = EditorSession(Article("a", blocks = emptyMap(), logicalOrder = emptyList(),
            streams = emptyList(), mediaPlacements = emptyMap()))
        val created = FlowCommandHandler.execute(s, "flow.create_region",
            JSONObject().put("id", "r1").put("order", 1).put("referenceWidth", 80)
                .put("points", rectPoints(0f, 0f, 80f, 60f))
                .put("start", JSONObject().put("x", 10).put("y", 10))
                .put("end", JSONObject().put("x", 70).put("y", 50)))
        assertTrue(created.toString(), created.optBoolean("ok"))
        val snapshot = s.article
        val rejected = FlowCommandHandler.execute(s, "flow.update_region",
            JSONObject().put("id", "r1").put("points", rectPoints(60f, 0f, 80f, 40f)))
        assertFalse(rejected.optBoolean("ok"))
        assertEquals("start_end_invalid_after_shape_change", rejected.optString("error"))
        assertEquals(snapshot, s.article)

        val dropped = FlowCommandHandler.execute(s, "flow.update_region",
            JSONObject().put("id", "r1").put("points", rectPoints(60f, 0f, 80f, 40f))
                .put("dropInvalidAnchors", true))
        assertTrue(dropped.toString(), dropped.optBoolean("ok"))
        assertTrue(dropped.optBoolean("clearedStart"))
        assertTrue(dropped.optBoolean("clearedEnd"))
        val updated = s.article.flowRegions.first()
        assertNull(updated.start)
        assertNull(updated.end)
        assertEquals(60f, updated.bounds!!.left, 0.01f)
    }
}
