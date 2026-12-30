package com.sideroca.shinian.ui

import android.content.Context
import android.net.Uri
import com.sideroca.shinian.Settings
import com.sideroca.shinian.core.ui.UiControlOverride
import com.sideroca.shinian.core.ui.UiPack
import com.sideroca.shinian.core.ui.UiPageSpec
import com.sideroca.shinian.core.ui.UiNode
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

/** 路线 C 单页面 AI 包：只含当前页数据+素材，导入只更新当前页。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UiPagePackTest {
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
    fun exportIsSinglePageAndImportMergesOnlyThatPage() {
        val lookImg = writeFile("ui_src/look_btn.png", byteArrayOf(1, 2, 3, 4))
        val homeImg = writeFile("ui_src/home_btn.png", byteArrayOf(5, 6, 7, 8))
        val lookClick = writeFile("audio_src/look_click.ogg", byteArrayOf(9, 10, 11))
        val old = UiPack(
            name = "full",
            theme = UiThemeSpec(paletteId = "song"),
            overrides = mapOf(
                "home.search" to UiControlOverride(
                    controlId = "home.search",
                    visual = UiVisualSpec(normalImage = homeImg.absolutePath)
                ),
                "look.settings_bg.choose" to UiControlOverride(
                    controlId = "look.settings_bg.choose",
                    visual = UiVisualSpec(normalImage = lookImg.absolutePath),
                    clickSound = lookClick.absolutePath
                )
            ),
            pages = mapOf(
                "look" to UiPageSpec(pageId = "look", title = "外观", root = UiNode.Column(id = "look.root")),
                "card.bold" to UiPageSpec(pageId = "card.bold", title = "粗体", root = UiNode.Column(id = "bold.root"))
            )
        )
        UiControlRuntime.savePack(app, old)

        val zip = UiPagePack.export(app, "look")
        assertNotNull("单页包导出失败", zip)
        tempFiles.add(zip!!)
        val entries = zipEntries(zip)
        assertTrue("应含 catalog.json", entries.containsKey("catalog.json"))
        assertTrue("应含 guide.md", entries.containsKey("guide.md"))
        assertTrue("应含 manifest.json", entries.containsKey("manifest.json"))
        assertTrue("应含本页图片素材", entries.keys.any { it.startsWith("images/") })
        assertTrue("应含本页点击音素材", entries.keys.any { it.startsWith("audio/") })

        val manifestObj = JSONObject(String(entries["manifest.json"]!!, Charsets.UTF_8))
        assertEquals("look", manifestObj.optString("page"))
        assertEquals("single-page", manifestObj.optString("scope"))
        val manifest = UiPackZip.readManifest(app, Uri.fromFile(zip))!!
        assertEquals(setOf("look.settings_bg.choose"), manifest.overrides.keys)
        assertEquals(setOf("look"), manifest.pages.keys)
        assertTrue("单页包不应带其它页面", !manifest.overrides.containsKey("home.search"))
        assertFalse("单页包不应带其它页面结构", manifest.pages.containsKey("card.bold"))
        assertTrue("单页包不应带全局主题", manifest.theme == null)
        val catalog = JSONObject(String(entries["catalog.json"]!!, Charsets.UTF_8))
        assertEquals("look", catalog.optString("page"))
        assertTrue(catalog.has("controls"))

        val incoming = UiPackZip.importUriToPack(app, Uri.fromFile(zip))
        assertNotNull(incoming)
        val importedLook = incoming!!.overrides["look.settings_bg.choose"]!!
        assertTrue("导入后本页图片应指向存在的 ui_assets 文件", File(importedLook.visual.normalImage).exists())
        assertTrue("导入后本页点击音应指向存在的 ui_assets 文件", File(importedLook.clickSound).exists())

        val merged = UiPagePack.merge(app, old, incoming, "look", replacePage = false)
        assertTrue("其它页面旧覆盖不能被动", merged.pack.overrides.containsKey("home.search"))
        assertEquals(homeImg.absolutePath, merged.pack.overrides["home.search"]!!.visual.normalImage)
        assertTrue(merged.pack.overrides.containsKey("look.settings_bg.choose"))
        assertEquals("song", merged.pack.theme?.paletteId)
    }
}
