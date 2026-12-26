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
    fun noteDefaultIsConfirmedCoolWhitePageStaysWarmPaper() {
        assertEquals(0xFFF4F6F9.toInt(), Settings.paperColor("note"))
        assertEquals(0xFFF6F2E8.toInt(), Settings.paperColor("page"))
    }

    @Test
    fun coolWhitePresetIsSelectableAndWarmWhiteKept() {
        val idx = Settings.presetNames.indexOf("冷白")
        assertTrue("预设里应有「冷白」", idx >= 0)
        val cool = Settings.presetDrawable(idx, "note") as GradientDrawable
        assertEquals(0xFFF4F6F9.toInt(), cool.color?.defaultColor)
        assertEquals("米白", Settings.presetNames[1])
        val white = Settings.presetDrawable(1, "note") as GradientDrawable
        assertEquals(0xFFFBF8F0.toInt(), white.color?.defaultColor)
    }

    @Test
    fun boxDrawableFollowsTarget() {
        val noteBox = Settings.boxDrawable(0, false, 3f, "note") as GradientDrawable
        assertEquals(0xFFF4F6F9.toInt(), noteBox.color?.defaultColor)
        val pageBox = Settings.boxDrawable(0, false, 3f, "page") as GradientDrawable
        assertEquals(0xFFF6F2E8.toInt(), pageBox.color?.defaultColor)
    }

    @Test
    fun editorDefaultsToZhihuLikeSans() {
        assertEquals("sans", Settings.editorFont())
    }

    @Test
    fun noteFontSizeDefaultsAndClamps() {
        Settings.setNoteFontSize(15f)
        assertEquals(15f, Settings.noteFontSize(), 0.001f)
        Settings.setNoteFontSize(20f)
        assertEquals(20f, Settings.noteFontSize(), 0.001f)
        Settings.setNoteFontSize(99f)
        assertEquals(24f, Settings.noteFontSize(), 0.001f)
        Settings.setNoteFontSize(1f)
        assertEquals(12f, Settings.noteFontSize(), 0.001f)
        Settings.setNoteFontSize(15f)
    }

    @Test
    fun perNoteFontBaseIsSeparateFromGlobalDefault() {
        Settings.setNoteFontBase(501L, 18f)
        Settings.setNoteFontSize(22f)
        assertEquals(18f, Settings.noteFontBase(501L), 0.001f)
        assertEquals(0f, Settings.noteFontBase(503L), 0.001f)
        assertEquals(22f, Settings.noteFontSize(), 0.001f)
        Settings.setNoteFontSize(15f)
    }

    @Test
    fun noteScrimIsPerNote() {
        Settings.setScrim("note", 0)
        Settings.setNoteScrim(101L, 40)
        Settings.setNoteScrim(102L, 15)
        assertEquals(40, Settings.noteScrim(101L))
        assertEquals(15, Settings.noteScrim(102L))
        assertEquals("改一篇笔记的遮罩不能动到全局默认/其它笔记", 0, Settings.scrim("note"))
        assertEquals(0, Settings.noteScrim(103L))
    }

    @Test
    fun noteTextAlphaDefaultsTo100ClampsAndIsPerNote() {
        assertEquals(100, Settings.noteTextAlpha(201L))
        Settings.setNoteTextAlpha(201L, 35)
        Settings.setNoteTextAlpha(202L, 999)
        assertEquals(35, Settings.noteTextAlpha(201L))
        assertEquals(100, Settings.noteTextAlpha(202L))
        assertEquals(100, Settings.noteTextAlpha(203L))
        Settings.setNoteTextAlpha(201L, -10)
        assertEquals(0, Settings.noteTextAlpha(201L))
    }

    @Test
    fun noteCardCropDefaultsCenterClampsAndIsPerNote() {
        assertEquals(50, Settings.noteCardCropX(301L))
        assertEquals(50, Settings.noteCardCropY(301L))
        Settings.setNoteCardCropX(301L, 80)
        Settings.setNoteCardCropY(301L, 20)
        assertEquals(80, Settings.noteCardCropX(301L))
        assertEquals(20, Settings.noteCardCropY(301L))
        assertEquals(50, Settings.noteCardCropX(302L))
        Settings.setNoteCardCropX(301L, 999)
        Settings.setNoteCardCropY(301L, -5)
        assertEquals(100, Settings.noteCardCropX(301L))
        assertEquals(0, Settings.noteCardCropY(301L))
    }
}
