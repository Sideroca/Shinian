package com.sideroca.shinian.editor

import android.content.Context
import com.sideroca.shinian.Settings
import com.sideroca.shinian.core.ui.UiCardSpecs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 前端打磨批次：设置项范围/保留字色开关、卡片新字段与文案（Robolectric 读取 Settings）。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FrontendPolishUiTest {
    private fun context(): Context = org.robolectric.RuntimeEnvironment.getApplication()

    @Test
    fun keepTextColorOnReopenOptionAndHoleDurationRange() {
        val app = context() as android.app.Application
        Settings.init(app)
        val oldKeep = Settings.keepTextColorOnReopen()
        val oldColor = Settings.defaultTextColor()
        val oldEat = Settings.bhEatDuration()
        try {
            Settings.setKeepTextColorOnReopen(true)
            Settings.setDefaultTextColor(0xFFCC0000.toInt())
            assertEquals(0xFFCC0000.toInt(), Settings.defaultTextColor())
            Settings.setKeepTextColorOnReopen(false)
            assertNull("关闭保留字色后 defaultTextColor 应为空", Settings.defaultTextColor())
            Settings.setKeepTextColorOnReopen(true)
            assertEquals(0xFFCC0000.toInt(), Settings.defaultTextColor())

            Settings.setBhEatDuration(0.2f)
            assertEquals(1f, Settings.bhEatDuration(), 0.001f)
            Settings.setBhEatDuration(99f)
            assertEquals(15f, Settings.bhEatDuration(), 0.001f)
        } finally {
            Settings.setKeepTextColorOnReopen(oldKeep)
            Settings.setDefaultTextColor(oldColor)
            Settings.setBhEatDuration(oldEat)
        }
    }

    @Test
    fun cardsExposeAutoPaperStrengthAndZhongHuaXianCopy() {
        val paperStr = UiCardSpecs.paper(35, 35, 80).toString()
        assertTrue("纸底卡片应含自动纸底强度滑条", paperStr.contains("card.paper.auto_strength"))
        val strike = UiCardSpecs.strike()
        assertTrue(strike.title.contains("中划线"))
        val strikeStr = strike.toString()
        assertTrue("卡片文案应含中划线", strikeStr.contains("中划线"))
        assertTrue("删除线文案应已改中划线", !strikeStr.contains("删除线"))
    }
}
