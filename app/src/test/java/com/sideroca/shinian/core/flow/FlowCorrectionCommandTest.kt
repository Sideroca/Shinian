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
class FlowCorrectionCommandTest {
    private val meas = object : TextMeasurer {
        override fun base(fontSizePx: Float) = TextMetrics(0f, -10f, 3f)
        override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) = TextMetrics(10f, -10f, 3f)
    }
    private val cfg = StreamLayoutConfig(80f, 10f, 1f, 0f, simpleFlow = true)

    @Test fun createWithCorrectionModeAndSwitchModesViaCommands() {
        val s = EditorSession(Article("a", blocks = emptyMap(), logicalOrder = emptyList(),
            streams = emptyList(), mediaPlacements = emptyMap()))
        s.layout(cfg, meas)
        val pts = JSONArray()
            .put(JSONObject().put("x", 2).put("y", 3))
            .put(JSONObject().put("x", 28).put("y", 1))
            .put(JSONObject().put("x", 29).put("y", 28))
            .put(JSONObject().put("x", 1).put("y", 29))
        val created = FlowCommandHandler.execute(s, "flow.create_region",
            JSONObject().put("id", "r1").put("points", pts).put("correctionMode", "RAW"))
        assertTrue(created.toString(), created.optBoolean("ok"))
        val rawMode = created.getJSONObject("region").getString("correctionMode")
        assertEquals("RAW", rawMode)
        val fill = FlowCommandHandler.execute(s, "flow.set_correction",
            JSONObject().put("regionId", "r1").put("correctionMode", "FILL")
                .put("correctionOptions", JSONObject().put("cellSize", 10)))
        assertTrue(fill.toString(), fill.optBoolean("ok"))
        assertEquals("FILL", fill.getString("correctionMode"))
        val region = s.article.flowRegions.single()
        assertEquals(4, region.sourceStroke!!.size)
        assertEquals(fill.getDouble("area"), FlowRegionCorrection.area(region).toDouble(), 0.01)
        assertTrue(FlowCommandHandler.execute(s, "flow.set_correction",
            JSONObject().put("regionId", "r1").put("correctionMode", "POLYGONIZE")).optBoolean("ok"))
        assertTrue(s.undo())
        assertEquals(SketchCorrectionMode.FILL, s.article.flowRegions.single().correctionMode)
    }

    @Test fun setMarkersAndHiddenVerticesCommands() {
        val s = EditorSession(Article("a", blocks = emptyMap(), logicalOrder = emptyList(),
            streams = emptyList(), mediaPlacements = emptyMap()))
        s.layout(cfg, meas)
        val pts = JSONArray()
            .put(JSONObject().put("x", 0).put("y", 0))
            .put(JSONObject().put("x", 40).put("y", 0))
            .put(JSONObject().put("x", 40).put("y", 40))
            .put(JSONObject().put("x", 0).put("y", 40))
        assertTrue(FlowCommandHandler.execute(s, "flow.create_region",
            JSONObject().put("id", "r1").put("points", pts)).optBoolean("ok"))
        val markers = JSONArray()
            .put(JSONObject().put("id", "m1").put("x", 5).put("y", 5).put("number", 1))
            .put(JSONObject().put("id", "m2").put("x", 10).put("y", 10).put("number", 2).put("vertexIndex", 2))
        val mk = FlowCommandHandler.execute(s, "flow.set_markers",
            JSONObject().put("regionId", "r1").put("markers", markers))
        assertTrue(mk.toString(), mk.optBoolean("ok"))
        assertEquals(2, s.article.flowRegions.single().markers.size)
        val hv = FlowCommandHandler.execute(s, "flow.hidden_vertices",
            JSONObject().put("regionId", "r1").put("hidden", true))
        assertTrue(hv.toString(), hv.optBoolean("ok"))
        assertTrue(s.article.flowRegions.single().hiddenVertices)
    }
}
