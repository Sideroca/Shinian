package com.sideroca.shinian.ui

import android.app.Application
import com.sideroca.shinian.Settings
import com.sideroca.shinian.core.ui.UiControlDescriptor
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UiAppHostDecouplingTest {
    @Test
    fun hostAdapterSuppliesEditorToolsAndClickSoundSettingsWithoutUiImport() {
        val app = RuntimeEnvironment.getApplication() as Application
        Settings.init(app)
        assertNotNull("宿主适配器应注入点击音设置 provider", UiAppHost.clickSoundSettings)
        val ids = UiControlCatalog.noteDescriptors().map { it.controlId }.toSet()
        assertTrue("基础笔记目录仍在", ids.contains("note.appearance"))
        assertTrue("编辑器工具目录应由 app 层注入", ids.contains("editor.tool.bold"))

        val old = UiAppHost.extraDescriptors
        try {
            UiAppHost.extraDescriptors = { page ->
                if (page == UiControlRuntime.NOTE_PAGE) listOf(
                    UiControlDescriptor(controlId = "appui.injected", displayName = "注入", page = page)
                ) else emptyList()
            }
            val custom = UiControlCatalog.noteDescriptors().map { it.controlId }.toSet()
            assertTrue(custom.contains("appui.injected"))
            assertTrue(!custom.contains("editor.tool.bold"))
        } finally {
            UiAppHost.extraDescriptors = old
        }
    }
}
