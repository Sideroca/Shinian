package com.sideroca.shinian.ui

import android.content.Context
import android.net.Uri
import com.sideroca.shinian.Settings
import com.sideroca.shinian.core.ui.UiControlOverride
import com.sideroca.shinian.core.ui.UiNode
import com.sideroca.shinian.core.ui.UiPack
import com.sideroca.shinian.core.ui.UiPageSpec
import com.sideroca.shinian.core.ui.UiThemeSpec
import com.sideroca.shinian.core.ui.UiVisualSpec
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileInputStream
import java.util.zip.ZipInputStream

/** 路线 C 全页面 AI 数据包：一次导出所有页面目录/说明/配色/当前整套包+素材，并能按整包导回。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UiAllPagesPackTest {
    private lateinit var app: Context
    private val tempFiles = ArrayList<File>()

    @Before
    fun setUp() {
        app = RuntimeEnvironment.getApplication()
        app.getSharedPreferences("shinian", Context.MODE_PRIVATE).edit().clear().commit()
        Settings.init(app as android.app.Application)
        UiControlRuntime.savePack(app, UiPack())
        tempFiles.clear()
    }

    @After
    fun tearDown() {
        try { UiControlRuntime.savePack(app, UiPack()) } catch (_: Throwable) {}
        for (f in tempFiles) try { f.delete() } catch (_: Throwable) {}
        tempFiles.clear()
    }

    private fun writeFile(rel: String, bytes: ByteArray): File {
        val f = File(app.filesDir, rel)
        f.parentFile?.mkdirs()
        f.writeBytes(bytes)
        tempFiles.add(f)
        return f
    }

    private fun zipEntries(f: File): Map<String, ByteArray> {
        val out = LinkedHashMap<String, ByteArray>()
        ZipInputStream(FileInputStream(f)).use { zis ->
            var e = zis.nextEntry
            while (e != null) {
                if (!e.isDirectory) out[e.name] = zis.readBytes()
                zis.closeEntry()
                e = zis.nextEntry
            }
        }
        return out
    }

    @Test
    fun exportAllPagesZipContainsAllPageDataAndRoundTripsAsFullPack() {
        val homeImg = writeFile("ui_src/home.png", byteArrayOf(1, 2, 3, 4))
        val lookImg = writeFile("ui_src/look.png", byteArrayOf(5, 6, 7, 8))
        val pack = UiPack(
            name = "all-pages-test",
            theme = UiThemeSpec(paletteId = "song"),
            overrides = mapOf(
                "home.search" to UiControlOverride(
                    controlId = "home.search",
                    visual = UiVisualSpec(normalImage = homeImg.absolutePath)
                ),
                "look.settings_bg.choose" to UiControlOverride(
                    controlId = "look.settings_bg.choose",
                    visual = UiVisualSpec(normalImage = lookImg.absolutePath)
                )
            ),
            pages = mapOf(
                "look" to UiPageSpec(pageId = "look", title = "外观", root = UiNode.Column(id = "look.root"))
            )
        )
        UiControlRuntime.savePack(app, pack)
        assertTrue(UiThemePackBridge.applyTheme(app, pack.theme))

        val zip = UiAllPagesPack.export(app)
        assertNotNull("全页面包导出失败", zip)
        tempFiles.add(zip!!)
        val entries = zipEntries(zip)
        assertTrue(entries.containsKey("manifest.json"))
        assertTrue(entries.containsKey("catalog_all.json"))
        assertTrue(entries.containsKey("guide.md"))
        assertTrue(entries.containsKey("palettes.json"))
        assertTrue("应打包引用图片", entries.keys.any { it.startsWith("images/") })

        val catalogAll = JSONObject(String(entries["catalog_all.json"]!!, Charsets.UTF_8))
        assertEquals("all-pages", catalogAll.optString("scope"))
        assertTrue(catalogAll.has("packSchema"))
        val pages = catalogAll.getJSONObject("pages")
        assertTrue("目录应包含首页", pages.has("home"))
        assertTrue("目录应包含笔记", pages.has("note"))
        assertTrue("目录应包含外观页", pages.has("look"))
        val lookCatalog = pages.getJSONObject("look")
        assertTrue("look 目录应有控件", lookCatalog.getJSONArray("controls").length() > 0)
        assertTrue(lookCatalog.has("defaultPageSpec"))
        assertTrue(lookCatalog.has("currentPageSpec"))
        assertFalse("页面内不重复放 packSchema", lookCatalog.has("packSchema"))

        val palettes = JSONObject(String(entries["palettes.json"]!!, Charsets.UTF_8))
        assertEquals(64, palettes.optJSONArray("palettes")?.length() ?: -1)
        val guide = String(entries["guide.md"]!!, Charsets.UTF_8)
        assertTrue(guide.contains("页面：look"))
        assertTrue(guide.contains("页面：home"))

        val manifestObj = JSONObject(String(entries["manifest.json"]!!, Charsets.UTF_8))
        assertEquals("all-pages", manifestObj.optString("scope"))
        val manifest = UiPackZip.readManifest(app, Uri.fromFile(zip))!!
        assertTrue(manifest.overrides.containsKey("home.search"))
        assertTrue(manifest.overrides.containsKey("look.settings_bg.choose"))
        assertTrue(manifest.pages.containsKey("look"))
        assertEquals("song", manifest.theme?.paletteId)

        val imported = UiPackZip.importUriToPack(app, Uri.fromFile(zip))
        assertNotNull(imported)
        assertTrue(File(imported!!.overrides["home.search"]!!.visual.normalImage).exists())
        assertTrue(File(imported.overrides["look.settings_bg.choose"]!!.visual.normalImage).exists())
    }
}
