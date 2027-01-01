package com.sideroca.shinian.core.flow

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FlowRegionCorrectionCodecTest {
    @Test fun sourceStrokeAndCorrectionModeRoundTripAndOldJsonDefaultsNull() {
        val raw = listOf(FlowPoint(0f,0f), FlowPoint(20f,0f), FlowPoint(20f,20f), FlowPoint(0f,20f))
        val region = FlowRegionCorrection.createFromStroke("r", 0, 1, raw, SketchCorrectionMode.FILL,
            SketchCorrectionOptions(cellSize = 10f))!!.region
        val json = FlowRegionCodec.encode(listOf(region))
        val back = FlowRegionCodec.decode(json).single()
        assertEquals(region.sourceStroke, back.sourceStroke)
        assertEquals(SketchCorrectionMode.FILL, back.correctionMode)
        assertEquals(region.rings, back.rings)
        assertEquals(region.rings.first().points, back.rings.first().points)

        val old = """[{"id":"old","page":0,"order":0,"mode":"INDEPENDENT","referenceWidth":300.0,"rings":[[{"x":0,"y":0},{"x":10,"y":0},{"x":10,"y":10},{"x":0,"y":10}]]}]"""
        val oldDecoded = FlowRegionCodec.decode(old).single()
        assertNull(oldDecoded.sourceStroke)
        assertNull(oldDecoded.correctionMode)
        assertEquals(1, oldDecoded.rings.size)
    }
}
