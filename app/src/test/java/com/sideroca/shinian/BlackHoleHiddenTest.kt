package com.sideroca.shinian

import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BlackHoleHiddenTest {

    @Before
    fun setUp() {
        val app = RuntimeEnvironment.getApplication()
        Settings.init(app)
        Settings.setBhHidden(false)
    }

    @After
    fun tearDown() {
        Settings.setBhHidden(false)
    }

    @Test
    fun settingDefaultsToShownAndToggles() {
        assertFalse("默认应显示主页黑洞", Settings.bhHidden())
        Settings.setBhHidden(true)
        assertTrue(Settings.bhHidden())
        Settings.setBhHidden(false)
        assertFalse(Settings.bhHidden())
    }

    @Test
    fun customStyleScreenHasHideChip() {
        val activity = Robolectric.buildActivity(CustomStyleActivity::class.java).setup().get()
        val hide = findText(activity.window.decorView, "关闭 · 完全隐藏")
        val show = findText(activity.window.decorView, "显示（默认）")
        assertTrue("设置页缺少「关闭 · 完全隐藏」按钮", hide != null)
        assertTrue("设置页缺少「显示（默认）」按钮", show != null)

        hide!!.performClick()
        assertTrue("点「关闭 · 完全隐藏」后应写入隐藏设置", Settings.bhHidden())

        show!!.performClick()
        assertFalse("点「显示（默认）」后应恢复显示", Settings.bhHidden())
    }

    private fun findText(root: View, text: String): TextView? {
        if (root is TextView && root.text.toString() == text) return root
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                findText(root.getChildAt(i), text)?.let { return it }
            }
        }
        return null
    }
}
