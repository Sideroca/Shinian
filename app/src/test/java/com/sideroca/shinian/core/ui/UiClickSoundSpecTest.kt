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

    @Test
    fun clickGestureBoundariesAndInvalidNumbers() {
        // 300ms 整仍算点击；301ms 不算。
        assertTrue(ClickGestureRules.isClick(10f, 10f, 10f, 10f, 300L, 8f, 1))
        assertFalse(ClickGestureRules.isClick(10f, 10f, 10f, 10f, 301L, 8f, 1))
        // 位移正好等于 slop 算点击，略超不算。
        assertTrue(ClickGestureRules.isClick(0f, 0f, 8f, 0f, 50L, 8f, 1))
        assertFalse(ClickGestureRules.isClick(0f, 0f, 8.01f, 0f, 50L, 8f, 1))
        // 负数/NaN/Inf 不崩且不误判为点击（NaN 比较为 false）。
        assertFalse(ClickGestureRules.isClick(0f, 0f, 0f, 0f, -1L, 8f, 1))
        assertFalse(ClickGestureRules.isClick(Float.NaN, 0f, 0f, 0f, 50L, 8f, 1))
        assertFalse(ClickGestureRules.isClick(0f, 0f, Float.POSITIVE_INFINITY, 0f, 50L, 8f, 1))
        // 负 slop 按 0 处理：同点仍可点，偏移一点不算。
        assertTrue(ClickGestureRules.isClick(0f, 0f, 0f, 0f, 50L, -5f, 1))
        assertFalse(ClickGestureRules.isClick(0f, 0f, 0.5f, 0f, 50L, -5f, 1))
    }

    @Test
    fun resolveTrimsWhitespaceSkipsBlankCandidatesAndSupportsLegacyAliases() {
        val req = UiClickSoundRequest(
            page = "home",
            controlId = "home.search",
            actionId = "home.search",
            role = UiClickSoundRole.CONTROL,
            overrideClickSound = "   ",
            audio = mapOf(
                "click.control.home.search" to "   ",
                "click.action.home.search" to "  /a/action_theme.ogg  ",
                "click_sound" to "/a/legacy_global.ogg"
            )
        )
        val res = UiClickSoundSpec.resolve(req)
        assertEquals("/a/action_theme.ogg", res.path)
        assertEquals("audio.click.action.home.search", res.source)

        // 旧 key click_sound 也作为全局默认兜底
        val legacy = UiClickSoundRequest(
            page = "home",
            role = UiClickSoundRole.CONTROL,
            audio = mapOf("click_sound" to "/a/legacy_global.ogg")
        )
        val r2 = UiClickSoundSpec.resolve(legacy)
        assertEquals("/a/legacy_global.ogg", r2.path)
        assertEquals("audio.click", r2.source)
    }

    @Test
    fun resolveLongUnicodePathsAndPageExactBeatsPrefix() {
        val longPath = "/storage/emulated/0/笔记/音效/" + "很长的中文文件名".repeat(20) + ".ogg"
        val req = UiClickSoundRequest(
            page = "dialog.look.home_ambient",
            role = UiClickSoundRole.BLANK,
            audio = mapOf(
                "click.page.dialog.look.home_ambient" to longPath,
                "click.page.dialog" to "/a/short.ogg"
            )
        )
        val res = UiClickSoundSpec.resolve(req)
        assertEquals(longPath, res.path)
        assertEquals("audio.click.page.dialog.look.home_ambient", res.source)
        assertEquals("/a/short.ogg", UiClickSoundSpec.resolve(req.copy(audio = mapOf("click.page.dialog" to "/a/short.ogg"))).path)
    }

    @Test
    fun deterministicRandomGestureFuzzMatchesReferenceRule() {
        val seed = 20261231L
        val rnd = java.util.Random(seed)
        repeat(500) { step ->
            val sx = rnd.nextFloat() * 200f - 100f
            val sy = rnd.nextFloat() * 200f - 100f
            val dx = rnd.nextFloat() * 40f - 20f
            val dy = rnd.nextFloat() * 40f - 20f
            val dur = if (rnd.nextInt(20) == 0) -rnd.nextInt(10).toLong() else rnd.nextInt(500).toLong()
            val slop = if (rnd.nextInt(30) == 0) -rnd.nextFloat() * 5f else rnd.nextFloat() * 20f
            val pointers = if (rnd.nextInt(15) == 0) 2 + rnd.nextInt(3) else 1
            val actual = ClickGestureRules.isClick(sx, sy, sx + dx, sy + dy, dur, slop, pointers)
            val s = slop.coerceAtLeast(0f)
            val expected = pointers <= 1 && dur in 0..ClickGestureRules.MAX_CLICK_DURATION_MS &&
                (dx * dx + dy * dy) <= s * s
            if (actual != expected) {
                throw AssertionError(
                    "seed=$seed step=$step mismatch: sx=$sx sy=$sy dx=$dx dy=$dy dur=$dur slop=$slop pointers=$pointers actual=$actual expected=$expected"
                )
            }
        }
    }
}
