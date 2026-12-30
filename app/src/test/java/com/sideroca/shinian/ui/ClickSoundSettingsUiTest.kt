package com.sideroca.shinian.ui

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.Switch
import android.widget.TextView
import com.sideroca.shinian.CustomStyleActivity
import com.sideroca.shinian.Settings
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** 设置页「点击音效」区块真实可用：总开关、当前状态、三档入口、音量标签。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ClickSoundSettingsUiTest {

    private lateinit var app: Context

    @Before
    fun setUp() {
        app = RuntimeEnvironment.getApplication()
        resetSettings(app)
        Settings.init(app as android.app.Application)
    }

    @After
    fun tearDown() {
        resetSettings(app)
    }

    private fun resetSettings(context: Context) {
        try {
            val f = Settings::class.java.getDeclaredField("sp")
            f.isAccessible = true
            f.set(Settings, null)
        } catch (_: Throwable) {
        }
        try {
            context.getSharedPreferences("shinian", Context.MODE_PRIVATE).edit().clear().commit()
        } catch (_: Throwable) {
        }
        Settings.init(context as android.app.Application)
    }

    private fun findText(root: View, text: String): TextView? {
        if (root is TextView && root.text?.toString() == text) return root
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) findText(root.getChildAt(i), text)?.let { return it }
        }
        return null
    }

    private fun findTextContains(root: View, part: String): TextView? {
        if (root is TextView && root.text?.toString()?.contains(part) == true) return root
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) findTextContains(root.getChildAt(i), part)?.let { return it }
        }
        return null
    }

    private fun findSwitch(root: View, part: String): Switch? {
        if (root is Switch && root.text?.toString()?.contains(part) == true) return root
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) findSwitch(root.getChildAt(i), part)?.let { return it }
        }
        return null
    }

    @Test
    fun clickSoundSectionExistsAndMasterSwitchTogglesSettings() {
        val activity = Robolectric.buildActivity(CustomStyleActivity::class.java).setup().get()
        val decor = activity.window.decorView
        assertNotNull(findText(decor, "点击音效"))
        assertNotNull(findText(decor, "选择全局点击音…"))
        assertNotNull(findText(decor, "选择空白点击音…"))
        assertNotNull(findText(decor, "选择光标点击音…"))
        assertNotNull(findTextContains(decor, "当前：点击音已关闭"))
        assertNotNull(findTextContains(decor, "点击音音量 · 70%"))

        val sw = findSwitch(decor, "点击屏幕/按钮时播放音效")
        assertNotNull("应有点击音总开关", sw)
        assertFalse("默认总开关应关闭", sw!!.isChecked)
        assertFalse(Settings.clickSoundEnabled())
        sw.performClick()
        assertTrue("点开启后应真实写入设置", Settings.clickSoundEnabled())
        assertTrue(sw.isChecked)
        assertNotNull(findTextContains(decor, "全局：默认短音"))
        sw.performClick()
        assertFalse(Settings.clickSoundEnabled())
        assertFalse(sw.isChecked)
    }

    @Test
    fun settingsDefaultsAreBackwardCompatible() {
        assertFalse(Settings.clickSoundEnabled())
        assertEquals("", Settings.clickSoundPath())
        assertEquals("", Settings.blankClickSoundPath())
        assertEquals("", Settings.cursorClickSoundPath())
        assertEquals(70, Settings.clickSoundVolumePct())
        Settings.setClickSoundVolumePct(250)
        assertEquals(100, Settings.clickSoundVolumePct())
        Settings.setClickSoundVolumePct(-1)
        assertEquals(0, Settings.clickSoundVolumePct())
        Settings.setClickSoundVolumePct(70)
    }
}
