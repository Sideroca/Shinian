package com.sideroca.shinian.core.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UiTransitionPlannerTest {

    private val vp = UiTransitionRect.viewport(1000f, 1000f)

    @Test
    fun sharedElementPlanSamplesFramesAndClampsProgress() {
        val spec = UiTransitionSpec(
            type = "sharedElement", durationMs = 400, easing = "linear",
            sourceControlId = "home.search", targetControlId = "note.title"
        )
        val plan = UiTransitionPlanner.plan(
            spec,
            sourceRect = UiTransitionRect(10f, 20f, 100f, 50f),
            targetRect = UiTransitionRect(200f, 100f, 300f, 150f),
            viewport = vp
        )
        assertEquals(UiTransitionType.SHARED_ELEMENT, plan.type)
        assertEquals(400, plan.durationMs)
        assertEquals("linear", plan.easing)
        assertFalse(plan.fallbackApplied)
        assertEquals("home.search", plan.sourceControlId)
        assertEquals("note.title", plan.targetControlId)

        val start = plan.frameAt(0f)
        assertEquals(10f, start.rect.x, 1e-3f)
        assertEquals(20f, start.rect.y, 1e-3f)
        assertEquals(100f, start.rect.width, 1e-3f)
        assertEquals(1f, start.alpha, 1e-4f)

        val mid = plan.frameAt(0.5f)
        assertEquals(105f, mid.rect.x, 1e-3f)
        assertEquals(60f, mid.rect.y, 1e-3f)
        assertEquals(200f, mid.rect.width, 1e-3f)
        assertEquals(100f, mid.rect.height, 1e-3f)
        assertEquals(0.5f, mid.alpha, 1e-4f)

        val end = plan.frameAt(1f)
        assertEquals(200f, end.rect.x, 1e-3f)
        assertEquals(300f, end.rect.width, 1e-3f)
        assertEquals(0f, end.alpha, 1e-4f)

        // 越界 progress 夹紧；keyframes 固定 5 帧
        assertEquals(1f, plan.frameAt(9f).progress, 1e-4f)
        assertEquals(0f, plan.frameAt(-3f).progress, 1e-4f)
        assertEquals(5, plan.keyframes.size)
    }

    @Test
    fun clampsDurationEasingTypeAndFallsBackToFade() {
        val bad = UiTransitionSpec(
            type = "camera", durationMs = 99999, easing = "unknownEase"
        )
        val plan = UiTransitionPlanner.plan(bad, null, null, vp)
        assertTrue(plan.fallbackApplied)
        assertEquals(UiTransitionType.FADE, plan.type)
        assertEquals(UiTransitionPlanner.MAX_DURATION_MS, plan.durationMs)
        assertEquals(UiTransitionPlanner.FALLBACK_EASING, plan.easing)
        assertEquals(0f, plan.startRect.x, 1e-4f)
        assertEquals(1000f, plan.endRect.width, 1e-4f)

        val negative = UiTransitionPlanner.plan(
            UiTransitionSpec(type = "fade", durationMs = -50, easing = "linear"),
            null, null, vp
        )
        assertTrue(negative.fallbackApplied)
        assertEquals(0, negative.durationMs)

        val none = UiTransitionPlanner.plan(
            UiTransitionSpec(type = "none", durationMs = 200, easing = "linear"),
            null, null, vp
        )
        assertEquals(UiTransitionType.NONE, none.type)
        assertEquals(0f, none.frameAt(0.5f).alpha, 1e-4f)
    }

    @Test
    fun sharedElementMissingOrInvalidRectFallsBackToFadeAndZoomUsesFallbackRect() {
        val spec = UiTransitionSpec(type = "sharedElement", durationMs = 300, easing = "easeOutCubic")
        val source = UiTransitionRect(0f, 0f, 100f, 100f)
        // 缺目标矩形 → fade + fallback
        val fallback = UiTransitionPlanner.plan(spec, source, null, vp)
        assertTrue(fallback.fallbackApplied)
        assertEquals(UiTransitionType.FADE, fallback.type)
        assertEquals(source, fallback.startRect)
        assertEquals(source, fallback.endRect)

        // 非法源矩形（宽 0）→ 回退 + fallback 标记
        val invalid = UiTransitionPlanner.plan(
            spec, UiTransitionRect(0f, 0f, 0f, 100f), source, vp
        )
        assertTrue(invalid.fallbackApplied)
        assertEquals(UiTransitionType.FADE, invalid.type)
        assertEquals(source, invalid.startRect)

        // zoom 无矩形：目标视口，起点为 0.9 居中的视口
        val zoom = UiTransitionPlanner.plan(
            UiTransitionSpec(type = "zoom", durationMs = 300, easing = "linear"),
            null, null, vp
        )
        assertEquals(UiTransitionType.ZOOM, zoom.type)
        assertEquals(vp, zoom.endRect)
        assertEquals(900f, zoom.startRect.width, 1e-3f)
        assertEquals(50f, zoom.startRect.x, 1e-3f)

        // 非法视口回退 1×1，且不崩溃
        val tiny = UiTransitionPlanner.plan(
            UiTransitionSpec(type = "fade", durationMs = 100, easing = "linear"),
            null, null, UiTransitionRect(0f, 0f, 0f, 0f)
        )
        assertTrue(tiny.fallbackApplied)
        assertEquals(1f, tiny.startRect.width, 1e-4f)
    }
}
