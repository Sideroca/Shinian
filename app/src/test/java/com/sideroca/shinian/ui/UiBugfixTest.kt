package com.sideroca.shinian.ui

import android.graphics.Bitmap
import android.graphics.Color
import com.sideroca.shinian.core.model.TextBlock
import com.sideroca.shinian.core.ui.UiControlOverride
import com.sideroca.shinian.core.ui.UiPack
import com.sideroca.shinian.core.ui.UiTemplateSheet
import com.sideroca.shinian.core.ui.UiTemplateSlot
import com.sideroca.shinian.core.ui.UiVisualSpec
import com.sideroca.shinian.core.data.ArticleRecovery
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UiBugfixTest {
    private fun temp(name: String, bytes: ByteArray): File {
        val app = RuntimeEnvironment.getApplication()
        val f = File(app.cacheDir, name)
        f.writeBytes(bytes)
        return f
    }

    @Test
    fun detectKindSniffsContentNotExtension() {
        val gif = temp("a.img", "GIF89a\u0001\u0000\u0001\u0000".toByteArray(Charsets.ISO_8859_1))
        assertEquals("gif", UiMediaSkin.detectKind(gif))
        assertTrue(UiMediaSkin.isAnimatedCandidate(gif))

        val webp = temp("b.bin", "RIFF\u0000\u0000\u0000\u0000WEBPVP8 ".toByteArray(Charsets.ISO_8859_1))
        assertEquals("webp", UiMediaSkin.detectKind(webp))

        val pngHead = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        val png = temp("c.bin", pngHead + "IHDR".toByteArray() + ByteArray(8) + "IDAT".toByteArray())
        assertEquals("png", UiMediaSkin.detectKind(png))
        assertFalse(UiMediaSkin.isAnimatedCandidate(png))

        val apng = temp("d.png", pngHead + "IHDR".toByteArray() + ByteArray(8) + "acTL".toByteArray() + ByteArray(8) + "IDAT".toByteArray())
        assertEquals("apng", UiMediaSkin.detectKind(apng))
        assertTrue(UiMediaSkin.isAnimatedCandidate(apng))

        val empty = temp("e.img", ByteArray(0))
        assertEquals(null, UiMediaSkin.detectKind(empty))
    }

    @Test
    fun resetPageClearsPageSpecEvenWhenNoOverrides() {
        val app = RuntimeEnvironment.getApplication()
        UiControlRuntime.savePack(app, UiPack(pages = mapOf("look" to SettingsPageSpec.default())))
        assertEquals(1, UiControlRuntime.loadPack(app).pages.size)
        UiControlRuntime.resetPage(app, UiControlRuntime.LOOK_PAGE)
        val after = UiControlRuntime.loadPack(app)
        assertTrue(after.pages.isEmpty())
        assertTrue(after.overrides.isEmpty())
    }

    @Test
    fun templateImportMergesIntoExistingPack() {
        val app = RuntimeEnvironment.getApplication()
        val base = UiPack(
            name = "base",
            overrides = mapOf(
                "home.tidy" to UiControlOverride(
                    controlId = "home.tidy",
                    visual = UiVisualSpec(fillColor = Color.BLUE)
                )
            ),
            pages = mapOf("look" to SettingsPageSpec.default())
        )
        UiControlRuntime.savePack(app, base)

        val bmp = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.RED)
        val sheet = UiTemplateSheet(
            templateId = "home_1_v1", page = "home", width = 100, height = 100,
            slots = listOf(
                UiTemplateSlot(
                    code = "A01", controlId = "home.search", page = "home",
                    x = 0, y = 0, width = 100, height = 100,
                    contentWidth = 100, contentHeight = 100
                )
            )
        )
        val imported = UiTemplateImage.importBitmap(app, bmp, sheet)
        bmp.recycle()
        assertTrue(imported.overrides.containsKey("home.tidy"))
        assertTrue(imported.overrides.containsKey("home.search"))
        assertEquals("look", imported.pages.keys.single())
        assertNotNull(imported.overrides["home.search"]?.visual?.normalImage)
        assertTrue(imported.overrides["home.search"]!!.visual.normalImage.endsWith(".png"))
    }

    @Test
    fun v2RecoveryDoesNotDumpRawJson() {
        val truncated = "{\"formatVersion\":2,\"blocks\":[{\"type\":\"text\",\"text\":\"你好\\n世界\""
        val recovered = ArticleRecovery.recoverPlainText("1", "标题", truncated)
        val text = recovered.blocks.values.filterIsInstance<TextBlock>().joinToString("") { it.text }
        assertTrue(text.contains("你好"))
        assertTrue(text.contains("世界"))

        val noText = "{\"formatVersion\":2,\"blocks\":\"broken\"}"
        val fallback = ArticleRecovery.recoverPlainText("1", "标题", noText)
        val fallbackText = fallback.blocks.values.filterIsInstance<TextBlock>().joinToString("") { it.text }
        assertFalse(fallbackText.contains("formatVersion"))
        assertTrue(fallbackText.isNotBlank())
    }
}
