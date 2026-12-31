package com.sideroca.shinian.ui

import com.sideroca.shinian.core.ui.UiControlOverride
import com.sideroca.shinian.core.ui.UiHitKind
import com.sideroca.shinian.core.ui.UiHitRegion
import com.sideroca.shinian.core.ui.UiVisualSpec
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UiHitOverlayRuleTest {
    @Test
    fun visualOnlyOverrideDoesNotInterceptTouches() {
        val ov = UiControlOverride(
            controlId = "look.settings_bg.title",
            visual = UiVisualSpec(alpha = 0.9f, fillColor = 0xFFFAF8F1.toInt())
        )
        assertFalse("纯视觉覆盖必须把触摸留给原 View，否则页面无法滚动", UiHitOverlay.interceptsTouch(ov))
    }

    @Test
    fun actionOrHitOverrideStillIntercepts() {
        val base = UiControlOverride(controlId = "look.wall_pan")
        assertTrue(UiHitOverlay.interceptsTouch(base.copy(actionId = "look.theme")))
        assertTrue(UiHitOverlay.interceptsTouch(base.copy(hit = UiHitRegion(kind = UiHitKind.OVAL, x = 0f, y = 0f, width = 80f, height = 80f))))
    }
}
