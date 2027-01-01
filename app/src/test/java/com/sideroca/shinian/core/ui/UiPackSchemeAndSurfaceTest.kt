package com.sideroca.shinian.core.ui

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UiPackSchemeAndSurfaceTest {
    private class MemStorage : UiPackStorage {
        val files = LinkedHashMap<String, String>()
        override fun readText(name: String): String? = files[name]?.takeIf { it.isNotEmpty() }
        override fun writeText(name: String, text: String) { files[name] = text }
        override fun length(name: String): Long = files[name]?.toByteArray(Charsets.UTF_8)?.size?.toLong() ?: 0L
        override fun copy(fromName: String, toName: String): Boolean {
            val t = files[fromName] ?: return false
            files[toName] = t
            return true
        }
    }

    @Test
    fun schemeStoreSaveListRenameDeleteAndRoundTrip() {
        val store = MemStorage()
        assertTrue(UiPackSchemeStore.list(store).isEmpty())
        val p1 = UiPack(name = "p1", overrides = mapOf("home.search" to UiControlOverride("home.search", hidden = true)))
        val p2 = UiPack(name = "p2", pages = mapOf("look" to UiPageSpec("look", title = "L")))
        val s1 = UiPackSchemeStore.save(store, "竹青极简", p1, nowMs = 1000L)!!
        assertEquals("竹青极简", s1.name)
        assertTrue(s1.id.startsWith("s_1000_"))
        val s2 = UiPackSchemeStore.save(store, "深色大字", p2, nowMs = 2000L)!!
        assertEquals(2, UiPackSchemeStore.list(store).size)
        assertEquals("深色大字", UiPackSchemeStore.list(store).first().name) // 新方案排最前

        // 同名覆盖保留原 id
        val s1b = UiPackSchemeStore.save(store, "竹青极简", p1.copy(name = "改过"), nowMs = 3000L)!!
        assertEquals(s1.id, s1b.id)
        assertEquals(2, UiPackSchemeStore.list(store).size)
        assertEquals("改过", UiPackSchemeStore.find(store, s1.id)!!.pack.name)

        // 重命名：空名/重名拒绝；正常改
        assertFalse(UiPackSchemeStore.rename(store, s1.id, "  "))
        assertFalse(UiPackSchemeStore.rename(store, s1.id, "深色大字"))
        assertTrue(UiPackSchemeStore.rename(store, s1.id, "竹青 2"))
        assertEquals("竹青 2", UiPackSchemeStore.find(store, s1.id)!!.name)

        // 序列化往返
        val json = store.files[UiPackSchemeStore.FILE]!!
        val reparsed = JSONArray(json)
        assertTrue(reparsed.length() == 2)
        val direct = UiPackScheme.fromJson(reparsed.optJSONObject(0))!!
        assertEquals("深色大字", direct.name)
        assertTrue(direct.pack.pages.containsKey("look"))

        assertTrue(UiPackSchemeStore.delete(store, s2.id))
        assertNull(UiPackSchemeStore.find(store, s2.id))
        assertFalse(UiPackSchemeStore.delete(store, s2.id))
        assertTrue(UiPackSchemeStore.summaryLine(s1b).contains("控件"))
        UiPackSchemeStore.clear(store)
        assertTrue(UiPackSchemeStore.list(store).isEmpty())
    }

    @Test
    fun surfaceResolverPriorityAndWallpaperRealtime() {
        val desc = UiControlDescriptor(
            controlId = "note.surface.paper",
            kind = UiControlKind.SURFACE,
            defaultHit = UiHitRegion(UiHitKind.NONE),
            defaultVisual = UiVisualSpec(fillColor = 0xFFEEEEEE.toInt())
        )
        val pack = UiPack(
            overrides = mapOf(
                "note.surface.paper" to UiControlOverride(
                    "note.surface.paper",
                    visual = UiVisualSpec(normalImage = "paper_override.png", fit = UiImageFit.STRETCH)
                )
            ),
            wallpapers = mapOf("note" to UiWallpaperSpec("wall.png", fit = "COVER", focalX = 0.2f))
        )
        // 1) 显式 override 优先
        val a = UiSurfaceResolver.resolve(pack, "note.surface.paper", desc, wallpaperKey = "note", themeFill = 0xFF000000.toInt())
        assertEquals("override", a.source)
        assertEquals("paper_override.png", a.imagePath)
        assertEquals(UiImageFit.STRETCH, a.fit)

        // 2) 无 override → 默认基线
        val b = UiSurfaceResolver.resolve(pack.copy(overrides = emptyMap()), "note.surface.paper", desc, wallpaperKey = "note")
        assertEquals("descriptor", b.source)
        assertEquals(0xFFEEEEEE.toInt(), b.fillColor)

        // 3) 无默认 → 实时读 pack.wallpapers
        val descEmpty = desc.copy(defaultVisual = UiVisualSpec())
        val c = UiSurfaceResolver.resolve(pack.copy(overrides = emptyMap()), "note.surface.paper", descEmpty, wallpaperKey = "note", settingsWall = UiWallpaperSpec("setting.png"), themeFill = 0xFF123456.toInt())
        assertEquals("wallpaper", c.source)
        assertEquals("wall.png", c.imagePath)
        assertEquals(0.2f, c.focalX, 0.0001f)
        assertTrue(c.cover)

        // 4) 无 pack 壁纸 → settingsWall
        val d = UiSurfaceResolver.resolve(pack.copy(overrides = emptyMap(), wallpapers = emptyMap()), "note.surface.paper", descEmpty, wallpaperKey = "note", settingsWall = UiWallpaperSpec("setting.png"), themeFill = 0xFF123456.toInt())
        assertEquals("settings", d.source)
        assertEquals("setting.png", d.imagePath)

        // 5) 无壁纸 → themeFill；removed/hidden → 不可见
        val e = UiSurfaceResolver.resolve(UiPack(), "note.surface.paper", descEmpty, themeFill = 0xFF123456.toInt())
        assertEquals("theme", e.source)
        assertEquals(0xFF123456.toInt(), e.fillColor)
        val hidden = UiSurfaceResolver.resolve(
            UiPack(overrides = mapOf("note.surface.paper" to UiControlOverride("note.surface.paper", hidden = true))),
            "note.surface.paper", desc
        )
        assertEquals("override", hidden.source)
        assertFalse(hidden.visible)
        assertFalse(hidden.hasContent)
    }
}
