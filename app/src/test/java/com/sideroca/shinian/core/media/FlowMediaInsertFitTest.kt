package com.sideroca.shinian.core.media

import com.sideroca.shinian.core.model.MediaBlock
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.MediaKind
import com.sideroca.shinian.core.model.MediaPlacement
import org.junit.Assert.*
import org.junit.Test

class FlowMediaInsertFitTest {
    @Test fun naturalSizeKeptEvenWhenFlowRegionNarrow() {
        // 整页内容宽 300；自然视频 240x135 完全放得下，不应因为小画区/小 span 被缩
        val r = FlowMediaInsertFit.fit(240f, 135f, contentWidth = 300f, gap = 6f,
            startX = 0f, startY = 100f, existing = emptyList())!!
        assertEquals(240f, r.width, 0.01f)
        assertEquals(135f, r.height, 0.01f)
        assertEquals(1f, r.scale, 0.01f)
        assertEquals(100f, r.y, 0.01f)
    }

    @Test fun onlyShrinksWhenNaturalExceedsFullContentWidth() {
        val r = FlowMediaInsertFit.fit(1920f, 1080f, contentWidth = 300f, gap = 10f)!!
        assertEquals(290f, r.width, 0.01f)
        assertEquals(290f * 1080f / 1920f, r.height, 0.05f)
        assertTrue(r.scale < 1f)
        assertTrue(r.x + r.width <= 300f + 0.01f)
    }

    @Test fun avoidsExistingMediaByMovingDownKeepingNaturalSize() {
        val m = BlockId("m")
        val existing = MediaPlacement(0, 0f, 20f, 100f, 80f)
        val r = FlowMediaInsertFit.fit(120f, 60f, contentWidth = 300f, gap = 5f,
            startX = 0f, startY = 30f, existing = listOf(existing))!!
        assertEquals(120f, r.width, 0.01f)
        assertEquals(60f, r.height, 0.01f)
        assertTrue("冲突后应下移到已有媒体底部+gap", r.y >= 20f + 80f + 5f - 0.01f)
    }

    @Test fun clampsXInsideContentWidth() {
        val r = FlowMediaInsertFit.fit(120f, 60f, contentWidth = 200f, gap = 4f,
            startX = 180f, startY = 0f)!!
        assertTrue(r.x + r.width <= 200f + 0.01f)
        assertEquals(80f, r.x, 0.01f)
    }
}
