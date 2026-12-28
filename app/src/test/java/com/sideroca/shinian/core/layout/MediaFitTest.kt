package com.sideroca.shinian.core.layout

import com.sideroca.shinian.core.model.MediaPlacement
import org.junit.Assert.assertEquals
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
}
