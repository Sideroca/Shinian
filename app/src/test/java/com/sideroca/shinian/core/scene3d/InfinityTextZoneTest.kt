package com.sideroca.shinian.core.scene3d

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class InfinityTextZoneTest {
    @Test
    fun parseAndMainZone() {
        val json = """{"zones":[
            {"id":"front_main","rect":[-2.0,0.72,2.0,2.72]},
            {"id":"front_label","rect":[-1.86,2.84,-0.87,3.24]}
        ]}"""
        val zones = InfinityTextZones.parse(json)
        assertEquals(2, zones.size)
        val m = InfinityTextZones.mainZone(zones)
        assertNotNull(m)
        assertEquals("front_main", m!!.id)
        assertEquals(4.0f, m.width, 1e-4f)
        assertEquals(2.0f, m.height, 1e-4f)
        // 居中换算：y 0.72..2.72 -> -1.13..0.87
        assertEquals(-1.13f, m.y0 - InfinityTextZones.CENTER_Y, 1e-4f)
        assertEquals(0.87f, m.y1 - InfinityTextZones.CENTER_Y, 1e-4f)
    }
}
