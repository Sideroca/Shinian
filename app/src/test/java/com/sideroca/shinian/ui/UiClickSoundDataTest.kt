package com.sideroca.shinian.ui

import android.content.Context
import android.net.Uri
import com.sideroca.shinian.Settings
import com.sideroca.shinian.core.ui.UiControlOverride
import com.sideroca.shinian.core.ui.UiPack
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
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** 点击音效的数据链路：ThemeAudio.apply / UiPackZip 导出导入 / ThemePackBridge 当前音效导出。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UiClickSoundDataTest {

    private lateinit var app: Context
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        app = RuntimeEnvironment.getApplication()
        resetSettings(app)
        tempDir = File(app.filesDir, "click_data_test_tmp").apply {
            deleteRecursively(); mkdirs()
        }
        File(app.filesDir, "clicks").deleteRecursively()
        File(app.filesDir, "ui_assets").deleteRecursively()
        File(app.filesDir, "ui_packs").deleteRecursively()
        UiClickSound.reset()
        UiControlRuntime.savePack(app, UiPack())
        ClickSoundRuntime.resetForTest()
    }

    @After
    fun tearDown() {
        UiClickSound.reset()
        ClickSoundRuntime.resetForTest()
        UiControlRuntime.savePack(app, UiPack())
        tempDir.deleteRecursively()
        File(app.filesDir, "clicks").deleteRecursively()
        File(app.filesDir, "ui_assets").deleteRecursively()
        File(app.filesDir, "ui_packs").deleteRecursively()
        resetSettings(app)
    }

    private fun resetSettings(context: Context) {
        try {
            val f = Settings::class.java.getDeclaredField("sp")
            f.isAccessible = true
            f.set(Settings, null)
        } catch (_: Throwable) {
        }
        try {
            context.getSharedPreferences("shinian", Context.MODE_PRIVATE).edit().clear().commit()
        } catch (_: Throwable) {
        }
        Settings.init(context as android.app.Application)
    }

    private fun sound(name: String, content: String = "sound-$name"): File =
        File(tempDir, name).apply { writeText(content) }

    private fun readZip(file: File): Map<String, ByteArray> {
        val out = LinkedHashMap<String, ByteArray>()
        ZipInputStream(file.inputStream()).use { zis ->
            var e: ZipEntry? = zis.nextEntry
            while (e != null) {
                if (!e.isDirectory) out[e.name] = zis.readBytes()
                zis.closeEntry()
                e = zis.nextEntry
            }
        }
        return out
    }

    private fun zipOf(entries: Map<String, ByteArray>): ByteArray {
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { zos ->
            for ((name, bytes) in entries) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(bytes)
                zos.closeEntry()
            }
        }
        return bos.toByteArray()
    }

    @Test
    fun themeAudioApplyCopiesClickSlotsUpdatesSettingsAndCleansOldSlotFiles() {
        val click = sound("theme_click.ogg", "click-audio")
        val tap = sound("theme_tap.wav", "tap-audio")
        val cursor = sound("theme_cursor.mp3", "cursor-audio")
        val old = File(app.filesDir, "clicks/global.old.ogg").apply {
            parentFile?.mkdirs(); writeText("old")
        }
        val applied = UiThemeAudio.apply(
            app,
            UiPack(
                audio = linkedMapOf(
                    "click" to click.absolutePath,
                    "click.tap" to tap.absolutePath,
                    "click.cursor" to cursor.absolutePath,
                    "click.unknown" to click.absolutePath,
                    "click.page.home" to File(tempDir, "missing.ogg").absolutePath,
                    "delete" to ""
                )
            )
        )
        assertEquals(listOf("click", "tap", "cursor"), applied)
        val g = File(app.filesDir, "clicks/global.ogg")
        val t = File(app.filesDir, "clicks/tap.wav")
        val c = File(app.filesDir, "clicks/cursor.mp3")
        assertTrue(g.exists()); assertEquals("click-audio", g.readText())
        assertTrue(t.exists()); assertEquals("tap-audio", t.readText())
        assertTrue(c.exists()); assertEquals("cursor-audio", c.readText())
        assertFalse("旧扩展名同槽文件应清理", old.exists())
        assertEquals(g.absolutePath, Settings.clickSoundPath())
        assertEquals(t.absolutePath, Settings.blankClickSoundPath())
        assertEquals(c.absolutePath, Settings.cursorClickSoundPath())

        // 旧 key click_sound 也兼容
        val legacy = sound("legacy.mp3", "legacy-click")
        val applied2 = UiThemeAudio.apply(app, UiPack(audio = mapOf("click_sound" to legacy.absolutePath)))
        assertEquals(listOf("click"), applied2)
        val g2 = File(app.filesDir, "clicks/global.mp3")
        assertTrue(g2.exists())
        assertEquals("legacy-click", g2.readText())
        assertEquals(g2.absolutePath, Settings.clickSoundPath())
    }

    @Test
    fun zipExportPutsClickAudioAndControlSoundUnderAudioClicksAndImportResolvesThem() {
        val click = sound("click_src.ogg", "click-bytes")
        val tap = sound("tap_src.ogg", "tap-bytes")
        val cursor = sound("cursor_src.ogg", "cursor-bytes")
        val page = sound("page_src.ogg", "page-bytes")
        val control = sound("control_src.ogg", "control-bytes")
        val delete = sound("delete_src.mp3", "delete-bytes")
        UiControlRuntime.savePack(
            app,
            UiPack(
                name = "click-pack",
                overrides = mapOf(
                    "home.search" to UiControlOverride("home.search", clickSound = control.absolutePath)
                ),
                audio = linkedMapOf(
                    "click" to click.absolutePath,
                    "click.tap" to tap.absolutePath,
                    "click.cursor" to cursor.absolutePath,
                    "click.page.home" to page.absolutePath,
                    "delete" to delete.absolutePath
                )
            )
        )
        val zip = UiPackZip.export(app, "click_roundtrip.zip")
        assertNotNull("导出 ZIP 应成功", zip)
        val entries = readZip(zip!!)
        val manifest = JSONObject(String(entries["manifest.json"] ?: error("missing manifest"), Charsets.UTF_8))
        val audio = manifest.getJSONObject("audio")
        assertEquals("audio/clicks/click.ogg", audio.getString("click"))
        assertEquals("audio/clicks/click.tap.ogg", audio.getString("click.tap"))
        assertEquals("audio/clicks/click.cursor.ogg", audio.getString("click.cursor"))
        assertEquals("audio/clicks/click.page.home.ogg", audio.getString("click.page.home"))
        assertEquals("audio/delete.mp3", audio.getString("delete"))
        val ov = manifest.getJSONObject("overrides").getJSONObject("home.search")
        val clickSoundEntry = ov.getString("clickSound")
        assertTrue("单控件 clickSound 应放入 audio/clicks/：$clickSoundEntry", clickSoundEntry.startsWith("audio/clicks/"))
        assertTrue(clickSoundEntry.contains("home.search"))
        for (name in listOf(
            "audio/clicks/click.ogg", "audio/clicks/click.tap.ogg", "audio/clicks/click.cursor.ogg",
            "audio/clicks/click.page.home.ogg", "audio/delete.mp3", clickSoundEntry
        )) {
            assertTrue("ZIP 缺少条目 $name", entries.containsKey(name))
        }
        assertEquals("click-bytes", String(entries["audio/clicks/click.ogg"]!!, Charsets.UTF_8))
        assertEquals("control-bytes", String(entries[clickSoundEntry]!!, Charsets.UTF_8))

        // 导入：用 Robolectric 注入 ZIP 输入流
        val uri = Uri.parse("content://clicktest/click_roundtrip.zip")
        Shadows.shadowOf(app.contentResolver).registerInputStream(uri, ByteArrayInputStream(entries.toZipBytes()))
        assertTrue("ZIP 导入应成功", UiPackZip.importUri(app, uri))
        val imported = UiControlRuntime.loadPack(app)
        val importedControl = imported.overrides["home.search"]?.clickSound.orEmpty()
        assertTrue("导入后 clickSound 要解析成存在的本地文件", importedControl.isNotBlank())
        assertEquals("control-bytes", File(importedControl).readText())
        assertTrue(File(importedControl).absolutePath.startsWith(File(app.filesDir, "ui_assets").absolutePath))
        assertEquals("click-bytes", File(imported.audio["click"].orEmpty()).readText())
        assertEquals("tap-bytes", File(imported.audio["click.tap"].orEmpty()).readText())
        assertEquals("cursor-bytes", File(imported.audio["click.cursor"].orEmpty()).readText())
        assertEquals("page-bytes", File(imported.audio["click.page.home"].orEmpty()).readText())
        assertEquals("delete-bytes", File(imported.audio["delete"].orEmpty()).readText())
    }

    @Test
    fun legacyZipWithoutClickDataStillImportsAndKeepsDefaults() {
        val manifest = """{"formatVersion":1,"name":"旧包","overrides":{"home.search":{"controlId":"home.search","removed":false,"hidden":false,"zIndex":0}}}"""
        val zipBytes = zipOf(mapOf("manifest.json" to manifest.toByteArray(Charsets.UTF_8)))
        val uri = Uri.parse("content://clicktest/legacy.zip")
        Shadows.shadowOf(app.contentResolver).registerInputStream(uri, ByteArrayInputStream(zipBytes))
        assertTrue(UiPackZip.importUri(app, uri))
        val loaded = UiControlRuntime.loadPack(app)
        assertEquals("", loaded.overrides["home.search"]?.clickSound)
        assertTrue(loaded.audio.isEmpty())
    }

    @Test
    fun themePackBridgeExportsCurrentSettingsSoundPathsWithoutOverwritingPackAudio() {
        val packClick = sound("pack_click.ogg", "pack")
        val settingsClick = sound("settings_click.ogg", "settings")
        val tap = sound("settings_tap.ogg", "tap")
        val cursor = sound("settings_cursor.ogg", "cursor")
        Settings.setClickSoundPath(settingsClick.absolutePath)
        Settings.setBlankClickSoundPath(tap.absolutePath)
        Settings.setCursorClickSoundPath(cursor.absolutePath)

        val withPackClick = UiThemePackBridge.withCurrentTheme(
            app,
            UiPack(audio = mapOf("click" to packClick.absolutePath))
        )
        assertEquals("包内已有 audio.click 不应被设置覆盖", packClick.absolutePath, withPackClick.audio["click"])
        assertEquals(tap.absolutePath, withPackClick.audio["click.tap"])
        assertEquals(cursor.absolutePath, withPackClick.audio["click.cursor"])

        val empty = UiThemePackBridge.withCurrentTheme(app, UiPack())
        assertEquals(settingsClick.absolutePath, empty.audio["click"])
        assertEquals(tap.absolutePath, empty.audio["click.tap"])
        assertEquals(cursor.absolutePath, empty.audio["click.cursor"])
    }

    private fun Map<String, ByteArray>.toZipBytes(): ByteArray = zipOf(this)
}
