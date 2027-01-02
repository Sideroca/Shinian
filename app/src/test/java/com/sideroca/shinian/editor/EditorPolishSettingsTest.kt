package com.sideroca.shinian.editor

import android.content.Context
import com.sideroca.shinian.Settings
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 编辑器打磨批次设置项：阴影新默认（不覆盖旧偏好）、选区常用三按钮持久化、搜索高亮色。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EditorPolishSettingsTest {
    private fun context(): Context = org.robolectric.RuntimeEnvironment.getApplication()

    @Before
    fun setUp() {
        Settings.init(context() as android.app.Application)
    }

    @After
    fun tearDown() {
        val sp = context().getSharedPreferences("shinian", Context.MODE_PRIVATE)
        sp.edit().remove("shadow_alpha").remove("shadow_radius_dp")
            .remove("tool_usage_counts").remove("selection_quick_tools").remove("search_highlight_color")
            .commit()
    }

    @Test
    fun shadowDefaultsAreSlightlyStrongerButKeepSavedPreference() {
        val sp = context().getSharedPreferences("shinian", Context.MODE_PRIVATE)
        sp.edit().remove("shadow_alpha").remove("shadow_radius_dp").commit()
        assertEquals("未保存偏好时应使用新默认 60（实际 ${Settings.shadowAlpha()}）", 60, Settings.shadowAlpha())
        assertEquals(5f, Settings.shadowRadiusDp(), 0.001f)

        // 用户显式保存过的偏好不被新默认覆盖
        Settings.setShadowAlpha(33)
        Settings.setShadowRadiusDp(2.5f)
        assertEquals(33, Settings.shadowAlpha())
        assertEquals(2.5f, Settings.shadowRadiusDp(), 0.001f)
    }

    @Test
    fun quickToolsUsageAndPreferencePersistAndReset() {
        Settings.resetSelectionQuickTools()
        assertTrue(Settings.selectionQuickToolsPreferred().isEmpty())
        assertTrue(Settings.toolUsageCounts().isEmpty())

        Settings.recordToolUsage("bold")
        Settings.recordToolUsage("bold")
        Settings.recordToolUsage("color")
        assertEquals(2, Settings.toolUsageCounts()["bold"])
        assertEquals(1, Settings.toolUsageCounts()["color"])

        Settings.setSelectionQuickToolsPreferred(listOf("quote", "italic", "quote"))
        assertEquals(listOf("quote", "italic"), Settings.selectionQuickToolsPreferred())

        Settings.resetSelectionQuickTools()
        assertTrue(Settings.selectionQuickToolsPreferred().isEmpty())
        assertTrue(Settings.toolUsageCounts().isEmpty())
    }

    @Test
    fun searchHighlightColorHasDefaultAndCustomValue() {
        val sp = context().getSharedPreferences("shinian", Context.MODE_PRIVATE)
        sp.edit().remove("search_highlight_color").commit()
        assertEquals(0x66FFD54F, Settings.searchHighlightColor())
        Settings.setSearchHighlightColor(0x5533CCFF)
        assertEquals(0x5533CCFF, Settings.searchHighlightColor())
    }

    @Test
    fun panelSecondPageKeepsFourRowsInsteadOfStretchingFirstPage() {
        val tools = com.sideroca.shinian.editor.panel.EditorPanelSpecs.defaultTools()
        val second = tools.size - 20
        val cols = com.sideroca.shinian.editor.panel.panelGridSecondColumns(second)
        assertTrue("第二页应存在", second > 0)
        assertTrue("第二页列数应在 1..5", cols in 1..5)
        assertTrue("第二页最多 4 行，不能长于第一页", (second + cols - 1) / cols <= 4)
        // 原 12 个工具保持 3 列；现在 14 个工具应为 4 列（4×4=16 容量）
        assertEquals(3, com.sideroca.shinian.editor.panel.panelGridSecondColumns(12))
        assertEquals(4, com.sideroca.shinian.editor.panel.panelGridSecondColumns(14))
        assertEquals(5, com.sideroca.shinian.editor.panel.panelGridSecondColumns(17))
        assertEquals(0, com.sideroca.shinian.editor.panel.panelGridSecondColumns(0))
    }

    @Test
    fun panelSpecAddsSearchEntryKeepingExistingTools() {
        val tools = com.sideroca.shinian.editor.panel.EditorPanelSpecs.defaultTools()
        val ids = tools.map { it.id }
        assertTrue("操作面板应有搜索入口", "search" in ids)
        assertTrue("字距/字体仍在操作面板", "char_spacing" in ids && "char_font" in ids)
        assertTrue("动态图仍在操作面板", "gif" in ids)
    }
}
