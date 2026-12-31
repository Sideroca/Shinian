package com.sideroca.shinian.ui

import android.content.Context
import android.graphics.Color
import com.sideroca.shinian.Settings
import com.sideroca.shinian.Themes
import com.sideroca.shinian.core.ui.UiAudioBarSpec
import com.sideroca.shinian.core.ui.UiControlOverride
import com.sideroca.shinian.core.ui.UiPack
import com.sideroca.shinian.core.ui.UiPageSpec
import com.sideroca.shinian.core.ui.UiNode
import com.sideroca.shinian.editor.ui.SkinStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UiFullResetTest {
    @Test
    fun resetAllClearsUiPackThemeSkinWallpapersFontsAndLayoutProfiles() {
        val app = RuntimeEnvironment.getApplication() as Context
        app.getSharedPreferences("shinian", Context.MODE_PRIVATE).edit().clear().commit()
        app.getSharedPreferences("shinian_skin_overrides", Context.MODE_PRIVATE).edit().clear().commit()
        Settings.init(app)

        // 模拟 AI 导入包 + 主题层 + 字体/字号/音频条 + 壁纸 + 旧布局
        UiControlRuntime.savePack(app, UiPack(
            name = "ai",
            overrides = mapOf("look.settings_bg.title" to UiControlOverride("look.settings_bg.title")),
            pages = mapOf("look" to UiPageSpec("look", root = UiNode.Column()))
        ))
        SkinStore.save(app, SkinStore.Overrides(colors = mapOf("accent" to Color.RED), shapes = mapOf("btnRadius" to 30f)))
        Themes.select(app, "song")
        Settings.setEditorFont("wenkai")
        Settings.setNoteFontSize(21f)
        Settings.setBodyStroke(4)
        Settings.setAudioBarSpec(UiAudioBarSpec(bg = "#112233"))
        Settings.setBurnSound("custom")
        Settings.setClickSoundPath("/tmp/click.ogg")
        Settings.setWall("page", "custom")
        File(app.filesDir, "wall_page.jpg").writeBytes(byteArrayOf(1, 2, 3))
        Settings.setSettingsWallMode("custom")
        Settings.settingsWallFile(app).writeBytes(byteArrayOf(1))
        Settings.panelWallpaperFile(app).writeBytes(byteArrayOf(1))
        Settings.addUiLayoutProfile("方案A")
        Settings.setUiLayoutProfile("方案A")

        UiFullReset.resetAll(app)

        assertTrue(UiControlRuntime.loadPack(app).overrides.isEmpty())
        assertTrue(UiControlRuntime.loadPack(app).pages.isEmpty())
        assertTrue(SkinStore.load(app).colors.isEmpty())
        assertTrue(SkinStore.load(app).shapes.isEmpty())
        assertEquals("", Settings.themeId())
        assertEquals("sans", Settings.editorFont())
        assertEquals(15f, Settings.noteFontSize(), 0.01f)
        assertEquals(0, Settings.bodyStroke())
        assertEquals(UiAudioBarSpec.DEFAULT, Settings.audioBarSpec())
        assertEquals("default", Settings.burnSound())
        assertEquals("", Settings.clickSoundPath())
        assertEquals("none", Settings.wall("page"))
        assertEquals("theme", Settings.settingsWallMode())
        assertFalse(Settings.settingsWallFile(app).exists())
        assertFalse(Settings.panelWallpaperFile(app).exists())
        assertEquals(listOf("默认"), Settings.uiLayoutProfiles())
        assertEquals("默认", Settings.uiLayoutProfile())
    }
}
