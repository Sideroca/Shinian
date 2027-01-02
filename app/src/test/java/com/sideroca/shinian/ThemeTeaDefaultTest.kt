package com.sideroca.shinian

import android.view.ContextThemeWrapper
import com.sideroca.shinian.ui.shinianUiThemeTokens
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** 默认主题 = 茶文化·竹青；11 语义槽全部可从主题属性/Token 读到；笔记纸底/正文保持旧默认。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ThemeTeaDefaultTest {

    private lateinit var app: android.app.Application

    @Before
    fun setUp() {
        app = RuntimeEnvironment.getApplication()
        Settings.init(app)
        Settings.clearTheme()
    }

    @Test
    fun defaultThemeIsTeaWithAllElevenSlots() {
        val ctx = ContextThemeWrapper(app, R.style.Theme_Shinian)
        assertEquals(0xFFEFF3EA.toInt(), Themes.color(ctx, R.attr.cBg))
        assertEquals(0xFFF6F7F4.toInt(), Themes.color(ctx, R.attr.cCard))
        assertEquals(0xFF789262.toInt(), Themes.color(ctx, R.attr.cAccent))
        assertEquals(0xFF3B4634.toInt(), Themes.color(ctx, R.attr.cInk))
        assertEquals(0xFF9E8368.toInt(), Themes.color(ctx, R.attr.cSub))
        assertEquals(0xFFC5D1BC.toInt(), Themes.color(ctx, R.attr.cLine))
        assertEquals(0xFFF6F7F4.toInt(), Themes.color(ctx, R.attr.cPanel))
        assertEquals(0xFF3B4634.toInt(), Themes.color(ctx, R.attr.cPanelText))
        assertEquals(0xFF9E8368.toInt(), Themes.color(ctx, R.attr.cPanelSub))
        assertEquals(0xFFF0C239.toInt(), Themes.color(ctx, R.attr.cBarBg))
        assertEquals(0xFF3B4634.toInt(), Themes.color(ctx, R.attr.cBarText))
    }

    @Test
    fun resetUsesTeaDefaultWhileNotesStayOldDefaults() {
        Settings.setThemePalette("tea", 0xFF123456.toInt(), 0xFF123456.toInt(), 0xFF123456.toInt(), 0xFF123456.toInt(), 0xFF123456.toInt(), 0xFF123456.toInt(), 0xFF123456.toInt())
        assertEquals("tea", Settings.themeId())
        Themes.select(app, "")
        assertEquals("", Settings.themeId())
        assertEquals(0xFFEFF3EA.toInt(), Settings.paperColor("page"))
        // 任务约定：笔记纸张/正文不跟着默认 UI 主题改动
        assertEquals(0xFFF4F6F9.toInt(), Settings.paperColor("note"))
        val ctx = ContextThemeWrapper(app, R.style.Theme_Shinian)
        assertEquals(0xFF262626.toInt(), Themes.color(ctx, R.attr.cNoteInk))
    }

    @Test
    fun paletteTeaExposesUnusedSlotsToo() {
        val ctx = ContextThemeWrapper(app, R.style.Theme_Shinian_P_tea)
        assertEquals(0xFF3B4634.toInt(), Themes.color(ctx, R.attr.cPanelText))
        assertEquals(0xFF9E8368.toInt(), Themes.color(ctx, R.attr.cPanelSub))
        assertEquals(0xFFF0C239.toInt(), Themes.color(ctx, R.attr.cBarBg))
        assertEquals(0xFF3B4634.toInt(), Themes.color(ctx, R.attr.cBarText))
    }

    @Test
    fun uiThemeTokensCarryAllElevenSlots() {
        val ctx = ContextThemeWrapper(app, R.style.Theme_Shinian)
        val t = ctx.shinianUiThemeTokens()
        assertEquals(0xFFEFF3EA.toInt(), t.surface)
        assertEquals(0xFFF6F7F4.toInt(), t.card)
        assertEquals(0xFF789262.toInt(), t.accent)
        assertEquals(0xFF3B4634.toInt(), t.ink)
        assertEquals(0xFF9E8368.toInt(), t.sub)
        assertEquals(0xFFC5D1BC.toInt(), t.cardStroke)
        assertEquals(0xFFF6F7F4.toInt(), t.panelBg)
        assertEquals(0xFF3B4634.toInt(), t.panelText)
        assertEquals(0xFF9E8368.toInt(), t.panelSub)
        assertEquals(0xFFF0C239.toInt(), t.barBg)
        assertEquals(0xFF3B4634.toInt(), t.barText)
    }
}
