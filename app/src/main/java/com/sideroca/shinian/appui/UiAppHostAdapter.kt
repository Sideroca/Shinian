package com.sideroca.shinian.appui

import android.content.Context
import com.sideroca.shinian.Settings
import com.sideroca.shinian.Themes
import com.sideroca.shinian.UiEdit
import com.sideroca.shinian.core.ui.UiAudioBarSpec
import com.sideroca.shinian.core.ui.UiControlDescriptor
import com.sideroca.shinian.editor.panel.EditorPanelSpecs
import com.sideroca.shinian.editor.ui.SkinStore
import com.sideroca.shinian.ui.UiAppHost
import com.sideroca.shinian.ui.UiClickSoundHostSettings
import com.sideroca.shinian.ui.UiControlRuntime

/**
 * 拾念 app 层 → 通用 UI 引擎的宿主适配器。
 * 所有“拾念专属”的数据/设置/页面映射集中在这里注入，ui/ 与 editor/ 互不反向 import。
 */
object UiAppHostAdapter {
    @Volatile private var installed = false

    @Synchronized
    fun install() {
        if (installed) return
        installed = true
        UiAppHost.extraDescriptors = { page ->
            if (page == UiControlRuntime.NOTE_PAGE) editorToolDescriptors() else emptyList()
        }
        UiAppHost.pageForActivity = { activity ->
            when (activity?.javaClass?.simpleName) {
                "MainActivity", "FolderActivity" -> "home"
                "LookActivity" -> "look"
                "FinalEditActivity" -> "note"
                "FinalSceneActivity" -> "canvas"
                "LabActivity" -> "lab"
                "ThemeMixActivity" -> "theme_mix"
                "UiCustomHomeActivity" -> "custom_home"
                "UiEditorActivity" -> "ui_editor"
                else -> ""
            }
        }
        UiAppHost.isTextInputView = { v ->
            v is com.sideroca.shinian.editor.ShinianEditorView
        }
        UiAppHost.clickSoundSettings = {
            UiClickSoundHostSettings(
                enabled = Settings.clickSoundEnabled(),
                clickPath = Settings.clickSoundPath(),
                blankPath = Settings.blankClickSoundPath(),
                cursorPath = Settings.cursorClickSoundPath()
            )
        }
        UiAppHost.appReset = { ctx -> resetAppUi(ctx) }
    }

    private fun editorToolDescriptors(): List<UiControlDescriptor> =
        try {
            EditorPanelSpecs.defaultTools().mapIndexed { i, spec ->
                UiControlDescriptor(
                    controlId = "editor.tool.${spec.id}",
                    displayName = spec.label,
                    shortCode = "P%02d".format(i + 1),
                    page = UiControlRuntime.NOTE_PAGE,
                    actionId = "editor.tool.${spec.id}"
                )
            }
        } catch (_: Throwable) {
            emptyList()
        }

    /** 原本 UiFullReset 内的应用侧重置；通用引擎只调用本扩展。 */
    private fun resetAppUi(ctx: Context) {
        try { SkinStore.save(ctx, SkinStore.Overrides()) } catch (_: Throwable) {}
        try { Themes.select(ctx, "") } catch (_: Throwable) {}
        try {
            Settings.setEditorFont("sans")
            Settings.setNoteFontSize(15f)
            Settings.setBodyStroke(0)
            Settings.setAudioBarSpec(UiAudioBarSpec.DEFAULT)
            Settings.setBurnSound("default")
            Settings.setCursorPolicy("on")
            Settings.setBurnSoundPolicy("on")
            Settings.setBurnEffectPolicy("on")
            Settings.setClickSoundPath("")
            Settings.setBlankClickSoundPath("")
            Settings.setCursorClickSoundPath("")
            Settings.resetWallpapers(ctx)
            Settings.resetUiLayoutProfiles()
        } catch (_: Throwable) {}
        try { UiEdit.clearAll(ctx) } catch (_: Throwable) {}
    }
}
