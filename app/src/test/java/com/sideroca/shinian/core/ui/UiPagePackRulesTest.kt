package com.sideroca.shinian.core.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 路线 C：单页面包的筛选与按页合并/整页替换规则（其它页面不能被动到）。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UiPagePackRulesTest {
    private fun ov(id: String, removed: Boolean = false) =
        UiControlOverride(controlId = id, removed = removed)

    private fun spec(id: String): UiPageSpec =
        UiPageSpec(pageId = id, title = id, root = UiNode.Column(id = "$id.root"))

    private fun fullPack(): UiPack = UiPack(
        name = "full",
        theme = UiThemeSpec(paletteId = "song"),
        overrides = mapOf(
            "home.search" to ov("home.search"),
            "look.settings_bg.choose" to ov("look.settings_bg.choose"),
            "look.settings_bg.clear" to ov("look.settings_bg.clear"),
            "dialog.ui_import_preview" to ov("dialog.ui_import_preview")
        ),
        pages = mapOf(
            "look" to spec("look"),
            "look.extra" to spec("look.extra"),
            "card.bold" to spec("card.bold"),
            "dialog.ui_import_preview" to spec("dialog.ui_import_preview")
        ),
        wallpapers = mapOf(
            "home" to UiWallpaperSpec("/tmp/home.png"),
            "settings" to UiWallpaperSpec("/tmp/settings.png"),
            "panel" to UiWallpaperSpec("/tmp/panel.png")
        ),
        batch = listOf(
            UiBatchRule(id = "look", targets = "look.*"),
            UiBatchRule(id = "home", targets = "home.*")
        ),
        audio = mapOf(
            "click.page.look" to "/tmp/look.ogg",
            "click.control.look.settings_bg.choose" to "/tmp/choose.ogg",
            "click.control.home.search" to "/tmp/home.ogg"
        )
    )

    @Test
    fun filterPackKeepsOnlyCurrentPageDataAndDropsGlobalTheme() {
        val look = UiPagePackRules.filterPack(
            fullPack(),
            page = "look",
            controlIds = listOf("look.settings_bg.choose"),
            actionIds = listOf("look.theme")
        )
        assertEquals(setOf("look.settings_bg.choose", "look.settings_bg.clear"), look.overrides.keys)
        assertEquals(setOf("look", "look.extra"), look.pages.keys)
        assertEquals(setOf("settings"), look.wallpapers.keys)
        assertEquals(listOf("look"), look.batch.map { it.id })
        assertEquals(setOf("click.page.look", "click.control.look.settings_bg.choose"), look.audio.keys)
        assertNull("单页包不能带全局主题", look.theme)
        assertFalse(look.overrides.containsKey("home.search"))
        assertFalse(look.pages.containsKey("card.bold"))
    }

    @Test
    fun mergePagePatchOnlyTouchesCurrentPageAndIgnoresOtherPageOverrides() {
        val old = fullPack()
        val incoming = UiPack(
            overrides = mapOf(
                "look.settings_bg.choose" to ov("look.settings_bg.choose", removed = true),
                "look.new_control" to ov("look.new_control"),
                "home.search" to ov("home.search", removed = true)
            ),
            pages = mapOf("look" to spec("look")),
            audio = mapOf(
                "click.page.look" to "/tmp/new_look.ogg",
                "click.page.home" to "/tmp/not_this_page.ogg"
            )
        )
        val res = UiPagePackRules.mergePage(
            old, incoming, page = "look",
            controlIds = listOf("look.settings_bg.choose"),
            actionIds = listOf("look.theme"),
            replacePage = false
        )
        val merged = res.pack
        assertEquals(1, res.stats.added)
        assertEquals(1, res.stats.changed)
        assertEquals(0, res.stats.removed)
        assertEquals(1, res.stats.skippedOutOfPage)
        // 本页补丁生效
        assertTrue(merged.overrides["look.settings_bg.choose"]!!.removed)
        assertTrue(merged.overrides.containsKey("look.new_control"))
        // 本页未在包内出现的旧覆盖保留
        assertTrue(merged.overrides.containsKey("look.settings_bg.clear"))
        // 其它页面绝不被改
        assertFalse("非本页覆盖必须被忽略", merged.overrides["home.search"]!!.removed)
        assertFalse(merged.audio.containsKey("click.page.home"))
        assertEquals("/tmp/new_look.ogg", merged.audio["click.page.look"])
        assertEquals("song", merged.theme?.paletteId)
    }

    @Test
    fun replacePageClearsOnlyCurrentPageAndKeepsOtherPages() {
        val old = fullPack()
        val incoming = UiPack(
            overrides = mapOf("look.new_control" to ov("look.new_control")),
            pages = emptyMap()
        )
        val res = UiPagePackRules.mergePage(
            old, incoming, page = "look",
            controlIds = listOf("look.settings_bg.choose"),
            actionIds = listOf("look.theme"),
            replacePage = true
        )
        val merged = res.pack
        assertEquals(1, res.stats.added)
        assertEquals(2, res.stats.removed)
        assertEquals(setOf("home.search", "dialog.ui_import_preview", "look.new_control"), merged.overrides.keys)
        assertFalse(merged.pages.containsKey("look"))
        assertFalse(merged.pages.containsKey("look.extra"))
        assertTrue(merged.pages.containsKey("card.bold"))
        assertTrue(merged.pages.containsKey("dialog.ui_import_preview"))
        assertTrue(merged.wallpapers.containsKey("home"))
        assertFalse(merged.wallpapers.containsKey("settings"))
        assertTrue(merged.audio.containsKey("click.control.home.search"))
        assertFalse(merged.audio.containsKey("click.page.look"))
    }
}
