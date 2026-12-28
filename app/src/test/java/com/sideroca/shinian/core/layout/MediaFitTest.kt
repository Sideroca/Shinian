package com.sideroca.shinian.core.layout

import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.MediaPlacement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaFitTest {
    @Test
    fun shrinksMediaToFitNarrowGapBesideExistingMedia() {
        val existing = listOf(
            MediaPlacement(0, 0f, 0f, 100f, 100f),
            MediaPlacement(0, 160f, 0f, 140f, 100f)
        )
        val want = MediaPlacement(0, 80f, 10f, 120f, 60f)
        val fitted = MediaFit.fit(want, existing, 300f, gap = 0f, minWidth = 10f)
        assertEquals(60f, fitted.width, 0.01f)
        assertEquals(30f, fitted.height, 0.01f)
        assert(fitted.x >= 100f && fitted.x + fitted.width <= 160.01f)
    }

    @Test
    fun movesBelowWhenNoHorizontalGapAvailable() {
        val existing = listOf(MediaPlacement(0, 0f, 0f, 300f, 100f))
        val want = MediaPlacement(0, 20f, 10f, 100f, 50f)
        val fitted = MediaFit.fit(want, existing, 300f, gap = 5f)
        assertEquals(105f, fitted.y, 0.01f)
    }

    @Test
    fun growingLeftMediaPushesRightMediaRightWhenRoomExists() {
        val left = BlockId("l"); val right = BlockId("r")
        val placements = mapOf(
            left to MediaPlacement(0, 0f, 0f, 150f, 100f),
            right to MediaPlacement(0, 110f, 0f, 100f, 80f)
        )
        val out = MediaFit.squeezeRightNeighbors(left, placements, contentWidth = 500f, gap = 5f, minWidth = 10f)
        assertEquals(155f, out[right]!!.x, 0.01f)
        assertEquals(100f, out[right]!!.width, 0.01f)
        assertEquals(80f, out[right]!!.height, 0.01f)
    }

    @Test
    fun growingLeftMediaShrinksRightMediaAtRightEdgePreservingRatio() {
        val left = BlockId("l"); val right = BlockId("r")
        val placements = mapOf(
            left to MediaPlacement(0, 0f, 0f, 240f, 120f),
            right to MediaPlacement(0, 180f, 0f, 110f, 80f)
        )
        val out = MediaFit.squeezeRightNeighbors(left, placements, contentWidth = 300f, gap = 5f, minWidth = 10f)
        val r = out[right]!!
        assertEquals(245f, r.x, 0.01f)
        assertEquals(55f, r.width, 0.01f)
        assertEquals(40f, r.height, 0.01f)
    }

    @Test
    fun squeezeStopsAtMinWidthAndAllowsOverlapInsteadOfLeavingScreen() {
        val left = BlockId("l"); val right = BlockId("r")
        val placements = mapOf(
            left to MediaPlacement(0, 0f, 0f, 295f, 120f),
            right to MediaPlacement(0, 200f, 0f, 110f, 80f)
        )
        val out = MediaFit.squeezeRightNeighbors(left, placements, contentWidth = 300f, gap = 5f, minWidth = 10f)
        val r = out[right]!!
        assertEquals(10f, r.width, 0.01f)
        assertEquals(290f, r.x, 0.01f)
        assertTrue(r.height < 80f)
    }
}
