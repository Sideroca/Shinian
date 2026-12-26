package com.sideroca.shinian

import android.util.TypedValue
import android.view.ContextThemeWrapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * 回归规则：弹窗/浮层外围只轻压暗（0.15），不能用系统默认约 0.6，
 * 否则卡片外区域会明显黑一大块、和卡片反差过强。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DialogDimTest {

    private fun dialogDimFor(themeRes: Int): Float {
        val app = RuntimeEnvironment.getApplication()
        val host = ContextThemeWrapper(app, themeRes)
        val alertTheme = TypedValue()
        assertTrue(
            "主题应声明 alertDialogTheme",
            host.theme.resolveAttribute(androidx.appcompat.R.attr.alertDialogTheme, alertTheme, true)
        )
        val dialog = ContextThemeWrapper(host, alertTheme.resourceId)
        val dim = TypedValue()
        assertTrue(
            "弹窗主题应解析 backgroundDimAmount",
            dialog.theme.resolveAttribute(android.R.attr.backgroundDimAmount, dim, true)
        )
        return dim.float
    }

    @Test
    fun allAlertDialogsUseGentleDimInDefaultAndPaletteThemes() {
        assertEquals(0.15f, dialogDimFor(R.style.Theme_Shinian), 0.001f)
        assertEquals(0.15f, dialogDimFor(R.style.Theme_Shinian_P_deepseek), 0.001f)
        assertEquals(0.15f, dialogDimFor(R.style.Theme_Shinian_P_nord), 0.001f)
    }
}
