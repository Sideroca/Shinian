package com.sideroca.shinian

import android.graphics.drawable.GradientDrawable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NoteColorTest {

    @Before
    fun setUp() {
        Settings.init(RuntimeEnvironment.getApplication())
    }

    @Test
    fun noteDefaultIsCoolWhitePageStaysWarmPaper() {
        assertEquals(0xFFF6F8FB.toInt(), Settings.paperColor("note"))
        assertEquals(0xFFF6F2E8.toInt(), Settings.paperColor("page"))
    }

    @Test
    fun coolWhitePresetIsSelectableAndWarmWhiteKept() {
        val idx = Settings.presetNames.indexOf("冷白")
        assertTrue("预设里应有「冷白」", idx >= 0)
        val cool = Settings.presetDrawable(idx, "note") as GradientDrawable
        assertEquals(0xFFF6F8FB.toInt(), cool.color?.defaultColor)
        assertEquals("米白", Settings.presetNames[1])
        val white = Settings.presetDrawable(1, "note") as GradientDrawable
        assertEquals(0xFFFBF8F0.toInt(), white.color?.defaultColor)
    }

    @Test
    fun boxDrawableFollowsTarget() {
        val noteBox = Settings.boxDrawable(0, false, 3f, "note") as GradientDrawable
        assertEquals(0xFFF6F8FB.toInt(), noteBox.color?.defaultColor)
        val pageBox = Settings.boxDrawable(0, false, 3f, "page") as GradientDrawable
        assertEquals(0xFFF6F2E8.toInt(), pageBox.color?.defaultColor)
    }
}
