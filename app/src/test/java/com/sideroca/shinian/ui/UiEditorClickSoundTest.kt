package com.sideroca.shinian.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.sideroca.shinian.Settings
import com.sideroca.shinian.core.ui.UiControlOverride
import com.sideroca.shinian.core.ui.UiPack
import com.sideroca.shinian.core.ui.UiVisualSpec
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.io.ByteArrayInputStream
import java.io.File

/** UI 编辑器单控件点击音效：选择（音效文件）与清除（只设过点击音时整条移除，不覆盖默认外观）。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UiEditorClickSoundTest {

    private lateinit var app: Context
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        app = RuntimeEnvironment.getApplication()
        resetSettings(app)
        tempDir = File(app.filesDir, "click_editor_test_tmp").apply {
            deleteRecursively(); mkdirs()
        }
        File(app.filesDir, "clicks").deleteRecursively()
        File(app.filesDir, "ui_packs").deleteRecursively()
        UiControlRuntime.savePack(app, UiPack())
        ClickSoundRuntime.resetForTest()
        UiClickSound.reset()
    }

    @After
    fun tearDown() {
        ClickSoundRuntime.resetForTest()
        UiClickSound.reset()
        UiControlRuntime.savePack(app, UiPack())
        tempDir.deleteRecursively()
        File(app.filesDir, "clicks").deleteRecursively()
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

    private fun launchEditor(controlId: String = "home.search"): UiEditorActivity {
        val intent = Intent(app, UiEditorActivity::class.java).apply {
            putExtra("mode", "edit")
            putExtra("page", "home")
            putExtra("controlId", controlId)
        }
        return Robolectric.buildActivity(UiEditorActivity::class.java, intent).setup().get()
    }

    private fun findText(root: View, text: String): TextView? {
        if (root is TextView && root.text?.toString() == text) return root
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                findText(root.getChildAt(i), text)?.let { return it }
            }
        }
        return null
    }

    private fun findTextContains(root: View, part: String): TextView? {
        if (root is TextView && root.text?.toString()?.contains(part) == true) return root
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                findTextContains(root.getChildAt(i), part)?.let { return it }
            }
        }
        return null
    }

    @Test
    fun clearOnlyClickSoundOverrideRemovesWholeOverrideSoDefaultLookStays() {
        val sound = File(tempDir, "only_click.ogg").apply { writeText("x") }
        UiControlRuntime.savePack(
            app,
            UiPack(
                overrides = mapOf(
                    "home.search" to UiControlOverride("home.search", clickSound = sound.absolutePath)
                )
            )
        )
        val activity = launchEditor()
        val clear = findText(activity.window.decorView, "清除点击音")
        assertNotNull("已有 clickSound 时应显示清除按钮", clear)
        assertNotNull(findText(activity.window.decorView, "更换点击音"))
        clear!!.performClick()
        ShadowLooper.idleMainLooper()

        val loaded = UiControlRuntime.loadPack(activity)
        assertNull("只设过点击音的覆盖清除后应整条移除，避免空覆盖盖掉默认外观", loaded.overrides["home.search"])
        assertEquals("清除后按钮文案应回到默认", "按钮点击音", findText(activity.window.decorView, "按钮点击音")?.text?.toString())
    }

    @Test
    fun clearClickSoundPreservesOtherOverrideFields() {
        val sound = File(tempDir, "with_visual.ogg").apply { writeText("x") }
        UiControlRuntime.savePack(
            app,
            UiPack(
                overrides = mapOf(
                    "home.search" to UiControlOverride(
                        controlId = "home.search",
                        actionId = "custom.action",
                        visual = UiVisualSpec(alpha = 0.5f),
                        clickSound = sound.absolutePath
                    )
                )
            )
        )
        val activity = launchEditor()
        val clear = findText(activity.window.decorView, "清除点击音")
        assertNotNull(clear)
        clear!!.performClick()
        ShadowLooper.idleMainLooper()

        val ov = UiControlRuntime.loadPack(activity).overrides["home.search"]
        assertNotNull("其它覆盖字段存在时应保留整条 override", ov)
        assertEquals("", ov!!.clickSound)
        assertEquals("custom.action", ov.actionId)
        assertEquals(0.5f, ov.visual.alpha, 0.001f)
    }

    @Test
    fun chooseClickSoundPickerCopiesFileAndSavesControlOverride() {
        val activity = launchEditor()
        val choose = findText(activity.window.decorView, "按钮点击音")
        assertNotNull(choose)
        val uri = Uri.parse("content://clicktest/picked.mp3")
        Shadows.shadowOf(app.contentResolver).registerInputStream(uri, ByteArrayInputStream("picked-sound".toByteArray()))
        choose!!.performClick()
        ShadowLooper.idleMainLooper()
        val started = Shadows.shadowOf(activity).nextStartedActivityForResult
        assertNotNull("点击选择按钮应调起系统文件选择器", started)
        assertTrue(started!!.intent.action?.contains("GET_CONTENT") == true || started.intent.type?.startsWith("audio/") == true)
        val delivered = activity.activityResultRegistry.dispatchResult(
            started.requestCode,
            Activity.RESULT_OK,
            Intent().setData(uri)
        )
        assertTrue("ActivityResult 应能回传选中的音效文件", delivered)
        ShadowLooper.idleMainLooper()

        val loaded = UiControlRuntime.loadPack(activity).overrides["home.search"]
        assertNotNull(loaded)
        val path = loaded!!.clickSound
        assertTrue("应保存到应用私有 clicks 目录：$path", path.contains("clicks"))
        val f = File(path)
        assertTrue(f.exists())
        assertEquals("picked-sound", f.readText())
        assertTrue(f.absolutePath.endsWith(".mp3"))
        assertNotNull(
            "界面应显示已选点击音文件名",
            findTextContains(activity.window.decorView, "点击音:${f.name}")
        )
        assertFalse(loaded.actionId?.isNotBlank() == true)
    }
}
