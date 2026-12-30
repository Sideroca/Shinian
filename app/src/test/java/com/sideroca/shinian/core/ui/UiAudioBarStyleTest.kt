package com.sideroca.shinian.core.ui

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 音频条配色纯 JVM 规则：默认视觉零变化、来源解析、显式颜色、JSON 往返兼容。 */
class UiAudioBarStyleTest {
    private val accent = 0xFF9C7A54.toInt()
    private val paper = 0xFFFBF8F0.toInt()
    private val text = 0xFF26231F.toInt()

    private fun intWithAlpha(argb: Int, alpha: Int): Int =
        (argb and 0x00FFFFFF) or ((alpha and 0xFF) shl 24)

    @Test
    fun defaultSpecResolvesExactlyToOldAudioBarVisual() {
        val c = AudioBarColorResolver.resolve(UiAudioBarSpec.DEFAULT, accent, paper, text)
        // 旧实现：底色 20/34、边框 75/150、播放钮 220、文字=theme.textColor、时间 150、进度 45/210
        assertEquals(intWithAlpha(accent, 20), c.bgIdle)
        assertEquals(intWithAlpha(accent, 34), c.bgPlaying)
        assertEquals(intWithAlpha(accent, 75), c.borderIdle)
        assertEquals(intWithAlpha(accent, 150), c.borderPlaying)
        assertEquals(intWithAlpha(accent, 220), c.playButton)
        assertEquals(0xFFFFFFFF.toInt(), c.playIcon)
        assertEquals(text, c.title)
        assertEquals(intWithAlpha(text, 150), c.time)
        assertEquals(intWithAlpha(accent, 45), c.progressTrack)
        assertEquals(intWithAlpha(accent, 210), c.progressFill)
    }

    @Test
    fun slotsCanFollowAccentPaperOrText() {
        val spec = UiAudioBarSpec(
            bg = "paper",
            border = "text",
            play = "paper",
            text = "text",
            progress = "accent"
        )
        val c = AudioBarColorResolver.resolve(spec, accent, paper, text)
        assertEquals(intWithAlpha(paper, 34), c.bgPlaying)
        assertEquals(intWithAlpha(text, 150), c.borderPlaying)
        assertEquals(intWithAlpha(paper, 220), c.playButton)
        assertEquals(text, c.title)
        assertEquals(intWithAlpha(accent, 210), c.progressFill)
    }

    @Test
    fun explicitColorsResolveAndExplicitAlphaScalesWithBarLevel() {
        val spec = UiAudioBarSpec(
            bg = "#112233",
            border = "#AABBCC",
            play = "#FFFFFF",
            text = "#80445566",
            progress = "#123456"
        )
        val c = AudioBarColorResolver.resolve(spec, accent, paper, text)
        assertEquals(intWithAlpha(0xFF112233.toInt(), 34), c.bgPlaying)
        assertEquals(intWithAlpha(0xFFAABBCC.toInt(), 150), c.borderPlaying)
        assertEquals(intWithAlpha(0xFFFFFFFF.toInt(), 220), c.playButton)
        // 白底播放钮改用深色图标
        assertEquals(0xFF111111.toInt(), c.playIcon)
        // 文字显式带 alpha 时 title 保留自身 alpha，time 按 150/255 缩放
        assertEquals(0x80445566.toInt(), c.title)
        assertEquals(
            (0x80445566.toInt() and 0x00FFFFFF) or (((0x80 * 150) / 255) shl 24),
            c.time
        )
        assertEquals(intWithAlpha(0xFF123456.toInt(), 210), c.progressFill)
    }

    @Test
    fun normalizeAliasesAndInvalidSourceFallsBackToSlotDefault() {
        assertEquals("accent", AudioBarColorResolver.normalizeSource("ACCENT", "accent"))
        assertEquals("paper", AudioBarColorResolver.normalizeSource("page", "accent"))
        assertEquals("text", AudioBarColorResolver.normalizeSource("ink", "accent"))
        assertEquals("#FF112233", AudioBarColorResolver.normalizeSource("#112233", "accent"))
        assertEquals("paper", AudioBarColorResolver.normalizeSource("not-a-color", "paper"))
        assertTrue(AudioBarColorResolver.isValidSource("accent"))
        assertTrue(AudioBarColorResolver.isValidSource("#AABBCC"))
        assertFalse(AudioBarColorResolver.isValidSource("not-a-color"))

        val spec = UiAudioBarSpec(bg = "ACCENT", border = "page", progress = "#adbeef")
        val n = spec.normalized()
        assertEquals("accent", n.bg)
        assertEquals("paper", n.border)
        assertEquals("#FFADBEEF", n.progress)
        assertFalse(spec.isDefault)
        assertTrue(UiAudioBarSpec.DEFAULT.isDefault)
    }

    @Test
    fun themeJsonOmitsDefaultAndRoundTripsCustomAudioBarWithoutBreakingOldData() {
        val old = UiThemeSpec.fromJson(JSONObject("{\"paletteId\":\"song\"}"))!!
        assertTrue(old.audioBar.isDefault)
        assertFalse(old.toJson().has("audioBar"))

        val custom = UiThemeSpec(
            paletteId = "song",
            audioBar = UiAudioBarSpec(bg = "paper", border = "#112233", play = "accent", text = "text", progress = "accent")
        )
        val json = custom.toJson()
        assertTrue(json.has("audioBar"))
        val back = UiThemeSpec.fromJson(JSONObject(json.toString()))!!
        assertEquals("paper", back.audioBar.bg)
        assertEquals("#FF112233", back.audioBar.border)
        assertEquals("accent", back.audioBar.play)
        assertEquals("text", back.audioBar.text)

        val pack = UiPack(
            name = "audio",
            theme = custom
        )
        val packBack = UiPack.fromJson(JSONObject(pack.toJson().toString()))
        assertEquals("paper", packBack.theme?.audioBar?.bg)
        assertEquals("#FF112233", packBack.theme?.audioBar?.border)

        // 旧 theme 对象里没有 audioBar：解码保持默认，不改变旧行为
        assertNull(UiAudioBarSpec.fromJson(null))
    }
}
