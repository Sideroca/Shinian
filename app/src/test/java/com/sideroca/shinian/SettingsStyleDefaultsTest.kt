package com.sideroca.shinian

import android.content.Context
import com.sideroca.shinian.core.model.TextDefaults
import com.sideroca.shinian.core.model.TextStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** #12 TextDefaults 持久化：Settings.defaultText* 存取、清除、null=不覆盖、旧死字段不干扰。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SettingsStyleDefaultsTest {

    private fun cleanPrefs() {
        val app = RuntimeEnvironment.getApplication()
        app.getSharedPreferences("shinian", Context.MODE_PRIVATE).edit().clear().commit()
        Settings.init(app)
    }

    @Before
    fun setUp() = cleanPrefs()

    @Test
    fun allTextDefaultsPersistAcrossSettingsInitAndRemoveOnNull() {
        val app = RuntimeEnvironment.getApplication()
        Settings.setDefaultTextFontScale(1.7f)
        Settings.setDefaultTextAlpha(188)
        Settings.setDefaultTextBold(1.0f)
        Settings.setDefaultTextItalic(0.33f)
        Settings.setDefaultTextUnderline(true)
        Settings.setDefaultTextUnderlineColor(0xFF123456.toInt())
        Settings.setDefaultTextUnderlineOffsetEm(0.22f)
        Settings.setDefaultTextUnderlineWidthEm(0.07f)
        Settings.setDefaultTextStrike(true)
        Settings.setDefaultTextShadow(true)
        Settings.setDefaultTextQuoteIndent(28f)
        Settings.setDefaultTextParaGapPx(-9f)
        Settings.setDefaultTextColor(0xFFABCDEF.toInt())

        // 模拟重启/重新 init
        Settings.init(app)
        val d = Settings.textDefaults()
        assertTrue(d.isActive)
        assertEquals(1.7f, d.fontScale!!, 0.001f)
        assertEquals(188, d.alpha)
        assertEquals(1.0f, d.bold!!, 0.001f)
        assertEquals(0.33f, d.italicSkew!!, 0.001f)
        assertEquals(true, d.underline)
        assertEquals(0xFF123456.toInt(), d.underlineColor)
        assertEquals(0.22f, d.underlineOffsetEm!!, 0.001f)
        assertEquals(0.07f, d.underlineWidthEm!!, 0.001f)
        assertEquals(true, d.strike)
        assertEquals(true, d.shadow)
        assertEquals(28f, d.quoteIndent!!, 0.001f)
        assertEquals(-9f, d.paragraphGapPx!!, 0.001f)
        assertEquals(0xFFABCDEF.toInt(), d.color)

        // 应用到一个新样式
        val st = d.applyTo(TextStyle())
        assertEquals(1.7f, st.fontScale, 0.001f)
        assertEquals(true, st.underline)
        assertEquals(true, st.strike)
        assertEquals(true, st.shadow)
        assertEquals(0xFF123456.toInt(), st.underlineColor)

        // 设为 null = 取消默认（回到不覆盖）
        Settings.setDefaultTextFontScale(null)
        Settings.setDefaultTextAlpha(null)
        Settings.setDefaultTextBold(null)
        Settings.setDefaultTextItalic(null)
        Settings.setDefaultTextUnderline(null)
        Settings.setDefaultTextUnderlineColor(null)
        Settings.setDefaultTextUnderlineOffsetEm(null)
        Settings.setDefaultTextUnderlineWidthEm(null)
        Settings.setDefaultTextStrike(null)
        Settings.setDefaultTextShadow(null)
        Settings.setDefaultTextQuoteIndent(null)
        Settings.setDefaultTextParaGapPx(null)
        Settings.setDefaultTextColor(null)
        val cleared = Settings.textDefaults()
        assertFalse(cleared.isActive)
        assertEquals(TextDefaults(), cleared)
    }

    @Test
    fun underlineColorZeroMeansFollowTextAndNullMeansInherit() {
        Settings.setDefaultTextUnderline(true)
        Settings.setDefaultTextUnderlineColor(0)
        assertEquals(-1, Settings.textDefaults().underlineColor)
        val cleared = Settings.textDefaults().applyTo(TextStyle(underlineColor = 0xFF00FF00.toInt()))
        assertNull(cleared.underlineColor)

        Settings.setDefaultTextUnderlineColor(null)
        assertNull(Settings.textDefaults().underlineColor)
        val inherited = Settings.textDefaults().applyTo(TextStyle(underlineColor = 0xFF00FF00.toInt()))
        assertEquals(0xFF00FF00.toInt(), inherited.underlineColor)
    }

    @Test
    fun removedLegacyStyleKeysDoNotAffectNewDefaults() {
        val app = RuntimeEnvironment.getApplication()
        // 模拟旧版本遗留：这些字段已被确认废弃清理，不应再影响任何默认行为
        app.getSharedPreferences("shinian", Context.MODE_PRIVATE).edit()
            .putFloat("ul_width_dp", 3f)
            .putInt("ul_style", 1)
            .putBoolean("cleanup_confirm", false)
            .putInt("fold_label_style", 2)
            .putBoolean("fold_ask_title", true)
            .putInt("quote_bar_width_dp", 3)
            .putInt("quote_gap_dp", 8)
            .putInt("divider_step_pct", 78)
            .commit()
        Settings.init(app)
        val d = Settings.textDefaults()
        assertFalse(d.isActive)
        // 仍在使用的新字段不受影响且可按正常默认值读取
        assertEquals(3f, Settings.quoteBarWidthDp(), 0.001f)
        assertEquals(8f, Settings.quoteGapDp(), 0.001f)
        assertEquals(78, Settings.dividerStepPct())
        assertEquals(100, Settings.foldChipAlphaPct())
    }

    @Test
    fun nonFiniteStoredDefaultsAreIgnoredByApply() {
        val app = RuntimeEnvironment.getApplication()
        app.getSharedPreferences("shinian", Context.MODE_PRIVATE).edit()
            .putFloat("default_text_bold", Float.NaN)
            .putFloat("default_text_italic", Float.POSITIVE_INFINITY)
            .commit()
        Settings.init(app)
        val st = Settings.textDefaults().applyTo(TextStyle(bold = 0.3f, italicSkew = 0.1f))
        assertEquals(0.3f, st.bold, 0.001f)
        assertEquals(0.1f, st.italicSkew, 0.001f)
    }
}
