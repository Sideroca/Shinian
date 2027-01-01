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
}
