package com.sideroca.shinian.ui

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.sideroca.shinian.Settings
import com.sideroca.shinian.core.ui.UiAudioBarSpec
import com.sideroca.shinian.core.ui.UiCardSpecs
import com.sideroca.shinian.core.ui.UiControlOverride
import com.sideroca.shinian.core.ui.UiNode
import com.sideroca.shinian.core.ui.UiPack
import com.sideroca.shinian.core.ui.UiPackStorage
import com.sideroca.shinian.core.ui.UiPackStore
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
import java.io.FileOutputStream

/** UiPack ZIP / JSON 往返：控件图、点击音、audioBar、cards/pages 资产路径解析；旧包缺省字段不增写。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UiPackZipRoundTripTest {

    private lateinit var app: Context
    private val tempFiles = ArrayList<File>()

    @Before
    fun setUp() {
        app = RuntimeEnvironment.getApplication()
        app.getSharedPreferences("shinian", Context.MODE_PRIVATE).edit().clear().commit()
        Settings.init(app as android.app.Application)
        UiControlRuntime.resetToDefault(app)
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

    private fun findSliderValue(n: UiNode, controlId: String): Int? = when (n) {
        is UiNode.Slider -> if (n.controlId == controlId) n.value else null
        is UiNode.Column -> n.children.firstNotNullOfOrNull { findSliderValue(it, controlId) }
        is UiNode.Row -> n.children.firstNotNullOfOrNull { findSliderValue(it, controlId) }
        is UiNode.Grid -> n.children.firstNotNullOfOrNull { findSliderValue(it, controlId) }
        is UiNode.Styled -> n.children.firstNotNullOfOrNull { findSliderValue(it, controlId) }
        is UiNode.Section -> n.children.firstNotNullOfOrNull { findSliderValue(it, controlId) }
        else -> null
    }

    @Test
    fun zipExportImportKeepsClickSoundImagesThemeAudioBarAndCards() {
        val img = File(app.cacheDir, "roundtrip_img.png")
        val bmp = Bitmap.createBitmap(12, 8, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF336699.toInt()) }
        FileOutputStream(img).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
        tempFiles.add(img)
        val click = writeFile("audio_src/click_custom.ogg", byteArrayOf(1, 2, 3, 4))
        val toggle = writeFile("audio_src/toggle.mp3", byteArrayOf(5, 6, 7))
        val audioBar = UiAudioBarSpec(bg = "paper", border = "paper", play = "accent", text = "text", progress = "#112233")
        val pack = UiPack(
            name = "zip-roundtrip",
            overrides = mapOf(
                "look.settings_bg.choose" to UiControlOverride(
                    controlId = "look.settings_bg.choose",
                    visual = UiVisualSpec(normalImage = img.absolutePath, backgroundOnly = true),
                    clickSound = click.absolutePath
                )
            ),
            pages = mapOf(UiCardSpecs.STRIKE to UiCardSpecs.strike(22, 5, 0xFFAA1122.toInt(), true)),
            theme = UiThemeSpec(audioBar = audioBar),
            audio = mapOf(
                "click.control.look.settings_bg.choose" to toggle.absolutePath,
                "click.tap" to click.absolutePath
            )
        )
        UiControlRuntime.savePack(app, pack)
        assertTrue("applyTheme 应应用 audioBar 到 Settings", UiThemePackBridge.applyTheme(app, pack.theme))
        val zip = UiPackZip.export(app, "roundtrip_test.zip")
        assertNotNull("zip 导出失败", zip)
        tempFiles.add(zip!!)
        assertTrue(zip.length() > 0)

        val uri = Uri.fromFile(zip)
        val manifest = UiPackZip.readManifest(app, uri)
        assertNotNull("zip manifest 读取失败", manifest)
        assertTrue(manifest!!.overrides.containsKey("look.settings_bg.choose"))
        assertEquals("audio/clicks/look.settings_bg.choose_click.ogg", manifest.overrides["look.settings_bg.choose"]?.clickSound)
        assertTrue(manifest.pages.containsKey(UiCardSpecs.STRIKE))
        assertEquals(audioBar.normalized(), manifest.theme?.audioBar)

        assertTrue(UiPackZip.importUri(app, uri))
        val imported = UiControlRuntime.loadPack(app)
        val ov = imported.overrides["look.settings_bg.choose"]!!
        assertTrue("图片应复制到 ui_assets 且文件存在", File(ov.visual.normalImage).exists())
        assertTrue("点击音应复制到 ui_assets 且文件存在", File(ov.clickSound).exists())
        assertEquals(byteArrayOf(1, 2, 3, 4).toList(), File(ov.clickSound).readBytes().toList())
        assertEquals(byteArrayOf(5, 6, 7).toList(), File(imported.audio["click.control.look.settings_bg.choose"]!!).readBytes().toList())
        assertEquals(byteArrayOf(1, 2, 3, 4).toList(), File(imported.audio["click.tap"]!!).readBytes().toList())
        assertEquals(audioBar.normalized(), imported.theme?.audioBar)
        val strike = imported.pages[UiCardSpecs.STRIKE]!!
        assertEquals(22, findSliderValue(strike.root, "card.strike.width"))
        assertEquals(5, findSliderValue(strike.root, "card.strike.pos"))
    }

    @Test
    fun oldPackWithoutNewFieldsRoundTripsWithoutAddingKeys() {
        val old = """
            {"formatVersion":1,"name":"old","baseThemeId":"",
             "overrides":{"home.search":{"controlId":"home.search","visual":{"normalImage":"","pressedImage":"","selectedImage":"","disabledImage":"","fit":"FIT_CENTER","alpha":1,"scaleX":1,"scaleY":1,"rotationDeg":0,"offsetX":0,"offsetY":0,"visible":true,"effectJson":""},"hit":{"kind":"RECT","x":0,"y":0,"width":0,"height":0,"rotationDeg":0,"enabled":true,"points":[]}}}}
        """.trimIndent()
        val store = object : UiPackStorage {
            var text: String? = null
            override fun readText(name: String): String? = text?.takeIf { it.isNotEmpty() }
            override fun writeText(name: String, text: String) { this.text = text }
            override fun length(name: String): Long = text?.length?.toLong() ?: 0L
            override fun copy(fromName: String, toName: String): Boolean = false
        }
        assertTrue(UiPackStore.importPackJson(store, old))
        val exported = UiPackStore.exportPackJson(store)
        val json = JSONObject(exported)
        assertFalse("旧包导出不应出现 clickSound", json.getJSONObject("overrides").getJSONObject("home.search").has("clickSound"))
        assertFalse("旧包导出不应出现 pages", json.has("pages"))
        assertFalse("旧包导出不应出现 audio", json.has("audio"))
        assertFalse("旧包导出不应出现 theme", json.has("theme"))
        assertEquals("old", json.getString("name"))
        // 新语义：旧包默认 visual/hit 不再写死，导出只保留增量补丁（空覆盖只剩 controlId）
        val ovJson = json.getJSONObject("overrides").getJSONObject("home.search")
        assertFalse("旧包默认 visual 快照不应再写死", ovJson.has("visual"))
        assertFalse("旧包默认 hit 快照不应再写死", ovJson.has("hit"))
    }
}
