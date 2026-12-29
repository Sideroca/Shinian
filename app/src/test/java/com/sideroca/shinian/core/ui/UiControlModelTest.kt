package com.sideroca.shinian.core.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UiControlModelTest {
    @Test
    fun visualAndHitRegionAreIndependent() {
        val tinyVisualBigHit = UiControlOverride(
            controlId = "test.unequal",
            visual = UiVisualSpec(alpha = 1f),
            hit = UiHitRegion(UiHitKind.RECT, x = 10f, y = 10f, width = 100f, height = 100f)
        )
        assertTrue(tinyVisualBigHit.hit.contains(15f, 15f))
        assertTrue(tinyVisualBigHit.hit.contains(105f, 105f))
        assertFalse(tinyVisualBigHit.hit.contains(111f, 111f))
    }

    @Test
    fun rotatedHitRegionTransformsBack() {
        val r = UiHitRegion(UiHitKind.RECT, x = 0f, y = 0f, width = 20f, height = 4f, rotationDeg = 90f)
        // 围绕中心(10,2)旋转 90°，视觉上变成 4×20 竖条
        assertTrue(r.contains(10f, 0.5f))
        assertTrue(r.contains(10f, 10f))
        assertFalse(r.contains(0.5f, 2f))
    }

    @Test
    fun removedControlIsNotHit() {
        val ov = UiControlOverride(
            controlId = "a",
            removed = true,
            hit = UiHitRegion(UiHitKind.RECT, 0f, 0f, 100f, 100f)
        )
        assertNull(UiControlHitTest.pick(50f, 50f, listOf(ov)))
    }

    @Test
    fun highestZIndexWins() {
        val a = UiControlOverride("a", zIndex = 1, hit = UiHitRegion(UiHitKind.RECT, 0f, 0f, 100f, 100f))
        val b = UiControlOverride("b", zIndex = 5, hit = UiHitRegion(UiHitKind.OVAL, 0f, 0f, 100f, 100f))
        assertEquals("b", UiControlHitTest.pick(50f, 50f, listOf(a, b)))
    }

    @Test
    fun packJsonRoundTrip() {
        val pack = UiPack(
            name = "梵高主题",
            baseThemeId = "van-gogh",
            overrides = mapOf(
                "A01" to UiControlOverride(
                    controlId = "home.search",
                    visual = UiVisualSpec(normalImage = "images/search.png", fit = UiImageFit.FIT_CENTER, effectJson = "{\"glow\":2}"),
                    hit = UiHitRegion(UiHitKind.POLYGON, 10f, 10f, 80f, 80f, points = listOf(
                        UiPoint(0.5f, 0f), UiPoint(1f, 1f), UiPoint(0f, 1f)
                    ))
                )
            )
        )
        val copy = UiPack.fromJson(pack.toJson())
        assertEquals("梵高主题", copy.name)
        assertEquals("home.search", copy.overrides["A01"]?.controlId)
        assertEquals(UiImageFit.FIT_CENTER, copy.overrides["A01"]?.visual?.fit)
        assertTrue(copy.overrides["A01"]!!.hit.contains(50f, 50f))
    }
}
