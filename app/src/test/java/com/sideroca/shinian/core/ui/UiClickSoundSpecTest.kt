package com.sideroca.shinian.core.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 点击音效纯 JVM 映射/优先级/手势测试。 */
class UiClickSoundSpecTest {

    private val allAudio = mapOf(
        "click" to "/a/global.ogg",
        "click.tap" to "/a/tap.ogg",
        "click.cursor" to "/a/cursor.ogg",
        "click.page.home" to "/a/page_home.ogg",
        "click.action.look.theme" to "/a/action_theme.ogg",
        "click.control.home.search" to "/a/control_search.ogg"
    )

    @Test
    fun controlPriority_overrideThenControlThenActionThenPageThenGlobal() {
        val base = UiClickSoundRequest(
            page = "home",
            controlId = "home.search",
            actionId = "look.theme",
            role = UiClickSoundRole.CONTROL,
            audio = allAudio,
            settingsGlobal = "/a/settings_global.ogg"
        )
        assertEquals("/a/override.ogg", UiClickSoundSpec.resolve(base.copy(overrideClickSound = "/a/override.ogg")).path)
        assertEquals("/a/control_search.ogg", UiClickSoundSpec.resolve(base).path)
        assertEquals("audio.click.control.home.search", UiClickSoundSpec.resolve(base).source)

        val noControlAudio = base.copy(audio = allAudio - "click.control.home.search")
        assertEquals("/a/action_theme.ogg", UiClickSoundSpec.resolve(noControlAudio).path)
        assertEquals("audio.click.action.look.theme", UiClickSoundSpec.resolve(noControlAudio).source)

        val noAction = noControlAudio.copy(audio = noControlAudio.audio - "click.action.look.theme")
        assertEquals("/a/page_home.ogg", UiClickSoundSpec.resolve(noAction).path)

        val pageMissing = noAction.copy(page = "look", audio = mapOf("click" to "/a/global.ogg"))
        assertEquals("/a/settings_global.ogg", UiClickSoundSpec.resolve(pageMissing).path)
        assertEquals("settings.global", UiClickSoundSpec.resolve(pageMissing).source)

        val onlyAudioClick = pageMissing.copy(settingsGlobal = "")
        assertEquals("/a/global.ogg", UiClickSoundSpec.resolve(onlyAudioClick).path)
        assertEquals("audio.click", UiClickSoundSpec.resolve(onlyAudioClick).source)
    }

    @Test
    fun missingFilesFallThroughToNextCandidateAndDefault() {
        val req = UiClickSoundRequest(
            page = "home",
            controlId = "home.search",
            actionId = "look.theme",
            role = UiClickSoundRole.CONTROL,
            overrideClickSound = "/missing/override.ogg",
            audio = allAudio
        )
        val exists: (String) -> Boolean = { it != "/missing/override.ogg" && it != "/a/control_search.ogg" }
        val res = UiClickSoundSpec.resolve(req, exists)
        assertEquals("/a/action_theme.ogg", res.path)

        val noneExists: (String) -> Boolean = { false }
        val fallback = UiClickSoundSpec.resolve(req, noneExists)
        assertNull("所有自定义路径都缺失时应使用默认短音", fallback.path)
        assertEquals("default", fallback.source)
        assertTrue(fallback.enabled)
    }

    @Test
    fun blankTapUsesTapThenPageThenGlobalAndDefault() {
        val req = UiClickSoundRequest(
            page = "home",
            role = UiClickSoundRole.BLANK,
            audio = allAudio,
            settingsGlobal = "/a/settings_global.ogg",
            settingsBlank = "/a/settings_blank.ogg"
        )
        assertEquals("/a/settings_blank.ogg", UiClickSoundSpec.resolve(req).path)
        val noBlank = req.copy(settingsBlank = "")
        assertEquals("/a/tap.ogg", UiClickSoundSpec.resolve(noBlank).path)
        assertEquals("audio.click.tap", UiClickSoundSpec.resolve(noBlank).source)
        val aliasTap = noBlank.copy(audio = mapOf("tap" to "/a/legacy_tap.ogg"))
        assertEquals("/a/legacy_tap.ogg", UiClickSoundSpec.resolve(aliasTap).path)
        val onlyGlobal = noBlank.copy(audio = mapOf("click" to "/a/global.ogg"), settingsGlobal = "")
        assertEquals("/a/global.ogg", UiClickSoundSpec.resolve(onlyGlobal).path)
        val none = onlyGlobal.copy(audio = emptyMap())
        assertNull(UiClickSoundSpec.resolve(none).path)
        assertEquals("default", UiClickSoundSpec.resolve(none).source)
    }

    @Test
    fun cursorTapUsesCursorThenBlankThenGlobal() {
        val req = UiClickSoundRequest(
            page = "note",
            role = UiClickSoundRole.CURSOR,
            audio = mapOf("click" to "/a/global.ogg", "click.tap" to "/a/tap.ogg", "click.cursor" to "/a/cursor.ogg"),
            settingsCursor = "/a/settings_cursor.ogg",
            settingsBlank = "/a/settings_blank.ogg"
        )
        assertEquals("/a/settings_cursor.ogg", UiClickSoundSpec.resolve(req).path)
        assertEquals("/a/cursor.ogg", UiClickSoundSpec.resolve(req.copy(settingsCursor = "")).path)
        val aliasCursor = req.copy(settingsCursor = "", audio = mapOf("cursor" to "/a/legacy_cursor.ogg"))
        assertEquals("/a/legacy_cursor.ogg", UiClickSoundSpec.resolve(aliasCursor).path)
        val onlyBlank = req.copy(settingsCursor = "", settingsBlank = "", audio = mapOf("click" to "/a/global.ogg", "click.tap" to "/a/tap.ogg"))
        assertEquals("/a/tap.ogg", UiClickSoundSpec.resolve(onlyBlank).path)
        val onlyGlobal = onlyBlank.copy(audio = mapOf("click" to "/a/global.ogg"))
        assertEquals("/a/global.ogg", UiClickSoundSpec.resolve(onlyGlobal).path)
    }

    @Test
    fun pageKeyFallsBackToRootPageForDialogPages() {
        val req = UiClickSoundRequest(
            page = "dialog.look.home_ambient",
            role = UiClickSoundRole.BLANK,
            audio = mapOf("click.page.dialog" to "/a/dialog.ogg")
        )
        val res = UiClickSoundSpec.resolve(req)
        assertEquals("/a/dialog.ogg", res.path)
        assertEquals("audio.click.page.dialog", res.source)
    }

    @Test
    fun disabledMasterSwitchReturnsNoPlay() {
        val res = UiClickSoundSpec.resolve(
            UiClickSoundRequest(
                page = "home",
                controlId = "home.search",
                role = UiClickSoundRole.CONTROL,
                audio = allAudio,
                enabled = false
            )
        )
        assertFalse(res.enabled)
        assertNull(res.path)
        assertEquals("disabled", res.source)
    }

    @Test
    fun clickGestureRulesRejectDragLongPressAndMultiTouch() {
        assertTrue(ClickGestureRules.isClick(0f, 0f, 3f, 2f, 80L, 8f, 1))
        assertFalse("超过触摸 slop 的拖动不算点击", ClickGestureRules.isClick(0f, 0f, 12f, 0f, 80L, 8f, 1))
        assertFalse("长按不算点击", ClickGestureRules.isClick(0f, 0f, 0f, 0f, 400L, 8f, 1))
        assertFalse("双指不算点击", ClickGestureRules.isClick(0f, 0f, 0f, 0f, 80L, 8f, 2))
    }
}
